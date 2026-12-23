package org.dnsbunker.android.core

import android.net.ConnectivityManager
import android.net.LinkProperties
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import kotlinx.coroutines.*
import org.dnsbunker.android.core.TestAnswers.address
import org.dnsbunker.android.vpn.DnsVpnService
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class DnsClientRulesTest {
    private val controller = Robolectric.buildService(DnsVpnService::class.java).create()
    private val upstream = Upstream()
    private val exceptions = java.util.Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var rules = DomainRules(allowed = setOf("shop.example"), blocked = setOf("ads.example"))
    @Volatile private var exceptionServer: suspend (ByteArray) -> ByteArray = { address(it) }
    @Volatile private var listed: (String) -> Boolean = { false }
    private val client = client(DnsSettings())
    private val shop = DnsWire.addressQuery("shop.example", 1)
    private val browser = AskingApp("Browser", "test.browser")

    private inner class Upstream : DnsTransport {
        val names = java.util.Collections.synchronizedList(mutableListOf<String>())
        override val name = "DoH/2 · IP"
        override suspend fun query(message: ByteArray): ByteArray { names += DnsWire.firstQuestionName(message); return TestAnswers.blocked(message) }
    }

    private fun client(settings: DnsSettings) = DnsClient(controller.get(), null, settings, transportOverride = listOf(upstream), domainRules = { rules }, blocklists = { listed(it) },
        exceptionOverride = { exceptions += DnsWire.firstQuestionName(it); exceptionServer(it) }, exceptionMillis = 400)

    private fun category(query: ByteArray) = DnsCache.lookup(query)?.category

    private fun assertUnknownHost(error: Throwable?) = assertTrue("$error", generateSequence(error) { it.cause }.any { it is UnknownHostException })

    @Before fun start() {
        DnsCache.clear()
        AppState.resetStatistics()
        BlockedLog.enabled = true
    }

    @After fun stop() {
        client.close()
        controller.destroy()
        BlockedLog.enabled = false
        AppState.resetStatistics()
        DnsCache.clear()
    }

    @Test fun anOwnBlockAnswersWithoutAskingAnyone() = runBlocking {
        val query = DnsWire.addressQuery("www.ads.example", 28)
        val answer = client.resolve(query) { browser }
        assertEquals(3, DnsWire.responseCode(answer))
        assertTrue(DnsWire.validResponse(query, answer))
        assertEquals(emptyList<String>(), upstream.names + exceptions)
        assertNull("a removed rule must take effect at once", category(query))
        val state = AppState.snapshot.value
        assertEquals(listOf(1L, 1L, 1L, 0L, 0L), listOf(state.queries, state.blocked, state.blockedOther, state.cacheHits, state.warmSamples))
        val entry = BlockedLog.entries.value.single()
        assertEquals(BlockedEntry("www.ads.example", DnsWire.BlockCategory.OWN, 1, entry.lastSeen, mapOf(browser to 1)), entry)
    }

    @Test fun aListBlocksWithoutAskingAnyone() = runBlocking {
        val query = DnsWire.addressQuery("www.listed.example", 1)
        DnsCache.store(query, address(query), android.os.SystemClock.elapsedRealtime())
        assertEquals(1, DnsWire.answerAddresses(client.resolve(query)).size)
        AppState.resetStatistics()
        listed = { it == "www.listed.example" }
        for (type in listOf(1, 28, 65)) {
            val question = DnsWire.addressQuery("www.listed.example", type)
            val answer = client.resolve(question) { browser }
            assertEquals("an answer from before the list does not count", 3, DnsWire.responseCode(answer))
            assertTrue(DnsWire.validResponse(question, answer))
        }
        assertEquals(emptyList<String>(), upstream.names + exceptions)
        val state = AppState.snapshot.value
        assertEquals(listOf(3L, 3L, 3L, 0L, 0L), listOf(state.queries, state.blocked, state.blockedOther, state.cacheHits, state.warmSamples))
        val entry = BlockedLog.entries.value.single()
        assertEquals(BlockedEntry("www.listed.example", DnsWire.BlockCategory.LIST, 3, entry.lastSeen, mapOf(browser to 3)), entry)
        listed = { false }
        assertEquals("a removed list takes effect at once", 1, DnsWire.answerAddresses(client.resolve(query)).size)
    }

    @Test fun ownRulesWinOverLists() = runBlocking {
        listed = { true }
        assertEquals(1, DnsWire.answerAddresses(client.resolve(shop)).size)
        DnsCache.clear()
        exceptionServer = { throw IOException("offline") }
        assertEquals("without another server DNSBunker decides", DnsWire.BlockCategory.PRO, DnsWire.blockCategory(client.resolve(shop)))
        client.resolve(DnsWire.addressQuery("ads.example", 1))
        assertEquals(listOf(DnsWire.BlockCategory.OWN, DnsWire.BlockCategory.PRO), BlockedLog.entries.value.map { it.category }.sortedBy { it.name })
        client.resolve(DnsWire.addressQuery("example.com", 1), false)
        assertEquals("the app checks its own connection", listOf("shop.example", "example.com"), upstream.names)
    }

    @Test fun listsNeverBlockTheLocalNetwork() = runBlocking {
        listed = { true }
        client(DnsSettings(splitDnsSuffixes = "corp.example")).use { local ->
            assertEquals("Local DNS not permitted", runCatching { local.resolve(DnsWire.addressQuery("nas.corp.example", 1)) }.exceptionOrNull()?.message)
        }
    }

    @Test fun anOwnBlockAlsoAppliesToNamesOfTheLocalNetwork() = runBlocking {
        rules = DomainRules(blocked = setOf("ads.corp.example"))
        client(DnsSettings(splitDnsSuffixes = "corp.example")).use { local ->
            assertEquals(3, DnsWire.responseCode(local.resolve(DnsWire.addressQuery("ads.corp.example", 1))))
            assertEquals("Local DNS not permitted", runCatching { local.resolve(DnsWire.addressQuery("nas.corp.example", 1)) }.exceptionOrNull()?.message)
        }
    }

    @Test fun anAllowedDomainComesFromTheExceptionServerAndIsCached() = runBlocking {
        repeat(2) { assertEquals(listOf("192.0.2.7"), DnsWire.answerAddresses(client.resolve(shop)).map { it.hostAddress }) }
        assertEquals(listOf("shop.example"), exceptions)
        assertEquals(emptyList<String>(), upstream.names)
        val state = AppState.snapshot.value
        assertEquals(listOf(2L, 0L, 1L), listOf(state.queries, state.blocked, state.cacheHits))
        assertEquals(emptyList<BlockedEntry>(), BlockedLog.entries.value)
    }

    @Test fun otherDomainsStayWithDnsBunker() = runBlocking {
        client.resolve(DnsWire.addressQuery("news.example", 1))
        assertEquals(listOf("news.example"), upstream.names)
        assertEquals(emptyList<String>(), exceptions)
    }

    @Test fun withoutAnAnswerDnsBunkerDecidesOnlyOnce() = runBlocking {
        for (failure in listOf<suspend (ByteArray) -> ByteArray>({ throw IOException("offline") }, { DnsWire.servfail(it) })) {
            DnsCache.clear()
            exceptionServer = failure
            assertEquals(DnsWire.BlockCategory.PRO, DnsWire.blockCategory(client.resolve(shop) { browser }))
            assertEquals(DnsWire.BlockCategory.PRO, category(shop))
            exceptionServer = { address(it) }
            assertEquals("the cached block must not win", 1, DnsWire.answerAddresses(client.resolve(shop)).size)
        }
        assertEquals(2, upstream.names.size)
        assertEquals(mapOf(browser to 2), BlockedLog.entries.value.single().apps)
    }

    @Test fun aSlowExceptionServerDelaysNothingAndHelpsTheNextQuery() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        exceptionServer = { gate.await(); address(it) }
        assertEquals(DnsWire.BlockCategory.PRO, DnsWire.blockCategory(withTimeout(3_000) { client.resolve(shop) }))
        gate.complete(Unit)
        withTimeout(3_000) { while (category(shop) != DnsWire.BlockCategory.NONE) delay(10) }
        assertEquals(1, DnsWire.answerAddresses(client.resolve(shop)).size)
        assertEquals(1, exceptions.size)
    }

    @Test fun anExpiredAnswerIsUsedAtOnceAndRenewed() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        exceptionServer = { gate.await(); address(it) }
        DnsCache.store(shop, address(shop), android.os.SystemClock.elapsedRealtime() - 90_000)
        assertEquals(1, DnsWire.answerAddresses(withTimeout(300) { client.resolve(shop) }).size)
        gate.complete(Unit)
        withTimeout(3_000) { while (DnsCache.lookup(shop)?.fresh != true) delay(10) }
        assertEquals(listOf("shop.example"), exceptions)
        assertEquals(emptyList<String>(), upstream.names)
    }

    @Test @Config(shadows = [RefusingVpnShadow::class]) fun theDnsOfTheNetworkIsAskedOnlyForAllowedDomains() = runBlocking {
        val network = ShadowNetwork.newInstance(55)
        val manager = controller.get().getSystemService(ConnectivityManager::class.java)
        shadowOf(manager).setLinkProperties(network, LinkProperties().apply { setDnsServers(listOf(InetAddress.getLoopbackAddress())) })
        val settings = DnsSettings(domainRules = DomainRules(server = DomainRules.NETWORK))
        RefusingVpnShadow.sockets.set(0)
        DnsClient(controller.get(), network, settings, transportOverride = listOf(upstream), domainRules = { rules }).use { client ->
            client.resolve(DnsWire.addressQuery("news.example", 1))
            assertEquals(0, RefusingVpnShadow.sockets.get())
            client.resolve(shop)
            assertEquals(1, RefusingVpnShadow.sockets.get())
        }
        assertEquals("nobody answered, so DNSBunker decides", listOf("news.example", "shop.example"), upstream.names)
    }

    @Test fun aLateAnswerDoesNotOutliveItsRule() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        exceptionServer = { gate.await(); address(it) }
        client.resolve(shop)
        rules = DomainRules()
        gate.complete(Unit)
        delay(200)
        assertEquals(DnsWire.BlockCategory.PRO, category(shop))
    }

    @Test fun theAppsOwnQueriesIgnoreTheRules() = runBlocking {
        for (name in listOf("ads.example", "shop.example")) client.resolve(DnsWire.addressQuery(name, 1), false)
        assertEquals(listOf("ads.example", "shop.example"), upstream.names)
        assertEquals(emptyList<String>(), exceptions)
        assertEquals(0L, AppState.snapshot.value.queries)
    }

    @Test fun theExceptionServerIsLookedUpThroughDnsBunkerOnly() = runBlocking {
        val network = ShadowNetwork.newInstance(54)
        val server = requireNotNull(FallbackServer.parse("https://dns.example/dns-query"))
        DnsClient(controller.get(), network, DnsSettings(), transportOverride = listOf(upstream)).use { client ->
            assertUnknownHost(runCatching { client.testFallback(server, null, exception = true) }.exceptionOrNull())
        }
        assertEquals(listOf("dns.example", "dns.example"), upstream.names)
        val asked = mutableListOf<String>()
        FallbackResolver(controller.get(), network, listOf(server)) { asked += it; listOf(InetAddress.getLoopbackAddress()) }.use { resolver ->
            assertUnknownHost(runCatching { resolver.resolve(shop) }.exceptionOrNull())
        }
        assertEquals(listOf("dns.example"), asked)
    }
}
