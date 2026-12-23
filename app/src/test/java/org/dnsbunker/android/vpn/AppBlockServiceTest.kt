package org.dnsbunker.android.vpn

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.dnsbunker.android.core.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [SocketOwnersShadow::class])
class AppBlockServiceTest {
    private val controller = Robolectric.buildService(DnsVpnService::class.java).create()
    private val service = controller.get()
    private val upstream = mutableListOf<String>()
    private val guarded = TunnelPlan(guarded = true, blocked = setOf(10_600))
    private val query = DnsWire.addressQuery("news.example", 1)
    private val client = DnsClient(service, null, DnsSettings(), transportOverride = listOf(object : DnsTransport {
        override val name = "DoH/2 · IP"
        override suspend fun query(message: ByteArray): ByteArray { upstream += DnsWire.firstQuestionName(message); return TestAnswers.blocked(message) }
    }))

    private fun field(name: String) = DnsVpnService::class.java.getDeclaredField(name).apply { isAccessible = true }

    private fun install(pkg: String, label: String, uid: Int) {
        val app = ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = label; this.uid = uid }
        shadowOf(service.packageManager).installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = app })
        shadowOf(service.packageManager).setPackagesForUid(uid, pkg)
    }

    private fun ask(udp: Boolean, port: Int, server: String = "198.18.0.1", plan: TunnelPlan = guarded) = runBlocking {
        service.answer(query, Flow(udp, InetSocketAddress("198.18.0.2", port), InetSocketAddress(server, 53)), plan)
    }

    @Before fun start() {
        DnsCache.clear()
        AppState.resetStatistics()
        BlockedLog.enabled = true
        install("test.game", "Game", 10_600)
        install("test.mail", "Mail", 10_601)
        field("resolverProfile").set(service, DnsSettings())
        @Suppress("UNCHECKED_CAST")
        (field("resolverRef").get(service) as AtomicReference<DnsClient?>).set(client)
    }

    @After fun stop() {
        controller.destroy()
        BlockedLog.enabled = false
        AppState.resetStatistics()
        DnsCache.clear()
    }

    @Test fun aBlockedAppGetsNoAnswerOverUdpAndTcp() {
        for (udp in listOf(true, false)) {
            val answer = ask(udp, 600)
            assertEquals(3, DnsWire.responseCode(answer))
            assertTrue(DnsWire.validResponse(query, answer))
        }
        assertEquals("its own DNS server makes no difference", 3, DnsWire.responseCode(ask(true, 600, "9.9.9.9")))
        assertEquals("nobody learns what the app asked for", emptyList<String>(), upstream)
        val entry = BlockedLog.entries.value.single()
        assertEquals(BlockedEntry("news.example", DnsWire.BlockCategory.APP, 3, entry.lastSeen, mapOf(AskingApp("Game", "test.game") to 3)), entry)
        val state = AppState.snapshot.value
        assertEquals(listOf(3L, 3L, 3L), listOf(state.queries, state.blocked, state.blockedOther))
    }

    @Test fun otherAppsAreAnsweredAndNamed() {
        val pro = DnsWire.BlockCategory.PRO
        assertEquals(pro, DnsWire.blockCategory(ask(true, 601)))
        assertEquals("the block ends with the network", pro, DnsWire.blockCategory(ask(true, 600, plan = TunnelPlan(guarded = true))))
        val entry = BlockedLog.entries.value.single()
        assertEquals(BlockedEntry("news.example", pro, 3, entry.lastSeen,
            mapOf(AskingApp("Game", "test.game") to 1, AskingApp("Mail", "test.mail") to 1)), entry.copy(count = 3))
        assertEquals("the later answer came from the cache", listOf("news.example"), upstream)
    }

    @Test fun nobodyAnswersAnAppThatCannotBeNamed() {
        for (udp in listOf(true, false)) assertEquals("it could be the blocked one", 2, DnsWire.responseCode(ask(udp, SocketOwnersShadow.GONE)))
        assertEquals(emptyList<String>(), upstream)
        assertEquals(emptyList<BlockedEntry>(), BlockedLog.entries.value)
        assertEquals("without a block it does not matter", DnsWire.BlockCategory.PRO,
            DnsWire.blockCategory(ask(true, SocketOwnersShadow.GONE, plan = TunnelPlan(guarded = true))))
        for (port in listOf(600, 601, SocketOwnersShadow.GONE))
            assertEquals("only blocked apps are in this tunnel", 3, DnsWire.responseCode(ask(true, port, plan = TunnelPlan(only = setOf("test.game"), blocked = setOf(10_600)))))
        assertEquals(listOf("news.example"), upstream)
    }
}
