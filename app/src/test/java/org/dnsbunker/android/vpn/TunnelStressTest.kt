package org.dnsbunker.android.vpn

import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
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
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [RefusingVpnShadow::class, PhoneVpnBuilderShadow::class, FullTunnelShadow::class, NativeLibraryShadow::class])
class TunnelStressTest {
    private val factor = System.getenv("STRESS")?.toIntOrNull() ?: 1
    private val controller = Robolectric.buildService(DnsVpnService::class.java).create()
    private val service = controller.get()
    private val manager = service.getSystemService(ConnectivityManager::class.java)
    private val networks = shadowOf(manager)
    private val stuck = AtomicInteger()

    private val transports = listOf("DoH/2 · IP", "DoH/2 · SNI", "DoT · IP", "DoT · SNI").map { label ->
        object : DnsTransport {
            override val name = label
            override suspend fun query(message: ByteArray): ByteArray {
                val name = DnsWire.firstQuestionName(message)
                if (name.startsWith("dead")) try { stuck.incrementAndGet(); awaitCancellation() } finally { stuck.decrementAndGet() }
                delay(Random.nextLong(3, 30))
                return if (name.startsWith("ads")) TestAnswers.blocked(message) else TestAnswers.address(message, last(name))
            }
        }
    }

    private fun last(name: String) = (name.hashCode() and 0x7fffffff) % 250 + 1

    private fun <T> field(name: String): T {
        @Suppress("UNCHECKED_CAST")
        return DnsVpnService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service) as T
    }

    private fun connect(id: Int, transport: Int = NetworkCapabilities.TRANSPORT_WIFI): Network {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).run {
            addTransportType(transport)
            addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        return ShadowNetwork.newInstance(id).also {
            networks.addNetwork(it, null)
            networks.setNetworkCapabilities(it, capabilities)
        }
    }

    private fun open() = TestPhone.opened.count { !it.closed }
    private fun status() = AppState.snapshot.value.status

    private fun await(what: String, millis: Long = 5_000, condition: () -> Boolean) {
        val end = System.nanoTime() + millis * 1_000_000
        while (!condition()) {
            if (System.nanoTime() > end) fail("$what: ${open()} open, ${FullTunnelShadow.running.size} relayed, ${status()}, ${field<TunnelPlan>("plan")}")
            Thread.sleep(5)
        }
    }

    private fun phone(): TestPhone {
        UserSettings(service).update { it.copy(watchdogEnabled = false) }
        connect(70)
        service.onStartCommand(Intent().setAction(DnsVpnService.ACTION_START), 0, 1)
        val resolver = field<AtomicReference<DnsClient?>>("resolverRef")
        await("the service starts") { resolver.get() != null }
        resolver.getAndSet(DnsClient(service, null, DnsSettings(), transportOverride = transports))?.close()
        return TestPhone.opened.last()
    }

    @Before fun start() {
        TestPhone.opened.clear()
        FullTunnelShadow.running.clear()
        DnsCache.clear()
        AppState.resetStatistics()
    }

    @After fun stop() {
        PhoneVpnBuilderShadow.opening = {}
        val job = field<Job>("job")
        controller.destroy()
        runBlocking { withTimeout(5_000) { job.join() } }
        TestPhone.opened.forEach(TestPhone::close)
        TestPhone.opened.clear()
        DnsCache.clear()
        AppState.resetStatistics()
    }

    private class Results {
        val answered = AtomicInteger()
        val lost = AtomicInteger()
        @Volatile var slowest = 0L
        override fun toString() = "$answered answered, $lost lost, slowest $slowest ms"
    }

    private suspend fun CoroutineScope.apps(phone: TestPhone, results: Results, apps: Int, questions: Int, millis: Long = 4_000) = List(apps) { app ->
        launch(Dispatchers.Default) {
            repeat(questions) { round ->
                val number = if (Random.nextBoolean()) Random.nextInt(40) else Random.nextInt(1_000_000)
                val name = (if (number % 6 == 0) "ads" else "host") + number + ".example"
                val query = DnsWire.addressQuery(name, 1)
                val version = if (round % 2 == 0) 4 else 6
                val begun = System.nanoTime()
                val answer = if ((app + round) % 5 != 0) phone.ask(query, version, millis) else phone.Connection(version).use {
                    if (!it.open(millis)) null else it.ask(query, millis).also { _ -> if (Random.nextInt(3) > 0) it.finish() }
                }
                val took = (System.nanoTime() - begun) / 1_000_000
                synchronized(results) { if (took > results.slowest) results.slowest = took }
                if (answer == null) { results.lost.incrementAndGet(); return@repeat }
                assertTrue("$name got an answer to another question", DnsWire.validResponse(query, answer))
                if (name.startsWith("ads")) assertEquals(name, DnsWire.BlockCategory.PRO, DnsWire.blockCategory(answer))
                else assertEquals(name, "192.0.2.${last(name)}", DnsWire.answerAddresses(answer).singleOrNull()?.hostAddress)
                results.answered.incrementAndGet()
            }
        }
    }

    @Test fun manyAppsAtOnce() = runBlocking {
        val phone = phone()
        val results = Results()
        withTimeout(60_000L * factor) { apps(phone, results, apps = 40, questions = 60 * factor).joinAll() }
        println("many apps: $results")
        assertEquals(results.toString(), 0, results.lost.get())
    }

    @Test fun oneAppWithUnanswerableQuestionsDoesNotBlockTheOthers() = runBlocking {
        val phone = phone()
        val results = Results()
        withTimeout(60_000L * factor) {
            val flood = launch(Dispatchers.Default) {
                while (isActive) {
                    repeat(8) { phone.send(phone.datagram(4, DnsWire.addressQuery("dead${Random.nextInt()}.example", 1))) }
                    delay(100)
                }
            }
            await("the flood fills all places") { stuck.get() >= 100 }
            delay(1_100)
            apps(phone, results, apps = 10, questions = 20 * factor).joinAll()
            flood.cancelAndJoin()
        }
        println("unanswerable questions: $results")
        assertEquals(results.toString(), 0, results.lost.get())
        assertTrue(results.toString(), results.slowest < 2_000)
    }

    @Test fun aChecksumOfZeroDoesNotLoseAQuestion() = runBlocking {
        val phone = phone()
        for (version in listOf(4, 6)) {
            val port = phone.port()
            val field = if (version == 4) 26 else 46
            val query = DnsWire.addressQuery("host1.example", 1)
            val id = (0..0xffff).first { id ->
                query[0] = (id ushr 8).toByte(); query[1] = id.toByte()
                phone.datagram(version, query, port).let { it[field].toInt() == -1 && it[field + 1].toInt() == -1 }
            }
            val answer = phone.ask(query, version, 3_000, port)
            assertTrue("IPv$version, question $id", answer != null && DnsWire.validResponse(query, answer))
        }
    }

    @Test fun idleConnectionsDoNotBlockOtherApps() = runBlocking {
        val phone = phone()
        val idle = List(80) { phone.Connection(4).apply { open(300) } }
        phone.Connection(6).use { app ->
            assertTrue("another app gets a connection", app.open(1_000))
            val query = DnsWire.addressQuery("host1.example", 1)
            assertTrue(DnsWire.validResponse(query, app.ask(query, 1_000)!!))
        }
        idle.forEach { it.close() }
    }

    @Test fun randomCommandsAndNetworkChangesEndInOrder() = runBlocking {
        val settings = UserSettings(service)
        val seed = Random.nextLong()
        val random = Random(seed)
        val connected = ArrayList<Network>()
        val command: (String) -> Unit = { service.onStartCommand(Intent().setAction(it).putExtra(DnsVpnService.EXTRA_MINUTES, random.nextInt(1, 90)), 0, 1) }
        val events = CoroutineScope(Dispatchers.IO)
        PhoneVpnBuilderShadow.opening = { Thread.sleep(Random.nextLong(60)) }
        val change = field<Mutex>("reconcileMutex")
        repeat(150 * factor) {
            when (random.nextInt(15)) {
                0 -> {
                    command(DnsVpnService.ACTION_STOP)
                    if (random.nextBoolean()) command(DnsVpnService.ACTION_START) else {
                        await("seed $seed, step $it: the last change ends") { !change.isLocked && FullTunnelShadow.running.isEmpty() }
                        assertEquals("seed $seed, step $it: off means off", "0 open, OFF", "${open()} open, ${status()}")
                    }
                }
                14 -> {
                    delay(100)
                    await("seed $seed, step $it") {
                        FullTunnelShadow.running.size == (if (field<TunnelPlan>("plan").full) 1 else 0) && when {
                            !settings.protectionWanted() -> open() == 0 && status() == ProtectionStatus.OFF
                            settings.pausedUntil() > System.currentTimeMillis() -> open() == 0 && status() == ProtectionStatus.PAUSED
                            else -> open() == 1 && status() in setOf(ProtectionStatus.ACTIVE, ProtectionStatus.DEGRADED)
                        }
                    }
                }
                1, 2 -> command(DnsVpnService.ACTION_START)
                3 -> command(DnsVpnService.ACTION_PAUSE)
                4 -> command(DnsVpnService.ACTION_RESUME)
                5 -> command(DnsVpnService.ACTION_RECONNECT)
                6 -> command(DnsVpnService.ACTION_DIAGNOSTICS)
                7, 8 -> connected += connect(100 + it, if (random.nextBoolean()) NetworkCapabilities.TRANSPORT_WIFI else NetworkCapabilities.TRANSPORT_CELLULAR).also { network ->
                    events.launch { for (callback in networks.networkCallbacks.toList()) { callback.onAvailable(network)
                        manager.getNetworkCapabilities(network)?.let { caps -> callback.onCapabilitiesChanged(network, caps) } } }
                }
                9 -> connected.removeLastOrNull()?.let { network ->
                    networks.removeNetwork(network)
                    events.launch { for (callback in networks.networkCallbacks.toList()) callback.onLost(network) }
                }
                10 -> settings.update { old -> old.copy(excludedApps = if (random.nextBoolean()) setOf("test.app") else emptySet(), allowBypass = random.nextBoolean()) }
                11 -> settings.update { old -> old.copy(interceptPublicDns = random.nextInt(4) == 0, watchdogEnabled = random.nextBoolean()) }
                12 -> settings.update { old -> old.copy(dnsBooster = random.nextBoolean(), ednsPaddingEnabled = random.nextBoolean()) }
                else -> command(DnsVpnService.ACTION_REFRESH)
            }
            delay(random.nextLong(40))
        }
        settings.update { it.copy(interceptPublicDns = false, watchdogEnabled = false) }
        connect(99)
        command(DnsVpnService.ACTION_START)
        command(DnsVpnService.ACTION_RESUME)
        val resolver = field<AtomicReference<DnsClient?>>("resolverRef")
        await("seed $seed: the tunnel stands again") {
            open() == 1 && resolver.get() != null && status() in setOf(ProtectionStatus.ACTIVE, ProtectionStatus.DEGRADED)
        }
        delay(2_000)
        assertEquals("seed $seed", 1, open())
        resolver.getAndSet(DnsClient(service, null, DnsSettings(), transportOverride = transports))?.close()
        val query = DnsWire.addressQuery("host1.example", 1)
        val answer = TestPhone.opened.single { !it.closed }.ask(query, 4, 3_000)
        assertTrue("seed $seed: the last tunnel answers", answer != null && DnsWire.validResponse(query, answer))
        command(DnsVpnService.ACTION_STOP)
        await("seed $seed: everything is closed") { open() == 0 && resolver.get() == null }
        assertEquals(ProtectionStatus.OFF, status())
        println("random commands: ${TestPhone.opened.size} tunnels, seed $seed")
        events.cancel()
    }
}