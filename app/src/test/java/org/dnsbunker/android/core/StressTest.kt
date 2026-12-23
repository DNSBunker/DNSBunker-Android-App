package org.dnsbunker.android.core

import android.net.VpnService
import java.io.DataInputStream
import java.io.IOException
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlinx.coroutines.*
import org.dnsbunker.android.vpn.DnsTcpPacket
import org.dnsbunker.android.vpn.DnsUdpPacket
import org.dnsbunker.android.vpn.DnsVpnService
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowVpnService

@Implements(VpnService::class)
class LocalDatagramsShadow : ShadowVpnService() {
    @Suppress("UNUSED_PARAMETER") @Implementation protected fun protect(socket: DatagramSocket): Boolean = true
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class StressTest {
    private val factor = System.getenv("STRESS")?.toIntOrNull() ?: 1
    private val controller = Robolectric.buildService(DnsVpnService::class.java).create()

    private class BadNetwork(override val name: String, private val trouble: Double) : DnsTransport {
        val asked = AtomicInteger()
        override suspend fun query(message: ByteArray): ByteArray {
            asked.incrementAndGet()
            delay(Random.nextLong(12))
            val luck = Random.nextDouble()
            if (luck < trouble) throw IOException("lost")
            if (luck < trouble * 1.05) awaitCancellation()
            return reply(message)
        }
    }

    private companion object {
        fun last(name: String) = (name.hashCode() and 0x7fffffff) % 250 + 1
        fun reply(query: ByteArray): ByteArray {
            val name = DnsWire.firstQuestionName(query)
            return if (name.startsWith("ads")) TestAnswers.blocked(query) else TestAnswers.address(query, last(name))
        }
    }

    private fun field(target: Any, name: String): Any = target.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(target)!!

    private fun client(trouble: Double, budget: Long = 2_000) = DnsClient(controller.get(), null, DnsSettings(),
        transportOverride = listOf("DoH/2 · IP", "DoH/2 · SNI", "DoT · IP", "DoT · SNI").map { BadNetwork(it, trouble) }, budgetMillis = budget, attemptMillis = 150)

    private fun idle(client: DnsClient) {
        val children = (field(client, "scope") as CoroutineScope).coroutineContext[Job]!!.children
        val end = System.nanoTime() + 5_000_000_000
        while ((children.any() || (field(client, "underway") as Map<*, *>).isNotEmpty()) && System.nanoTime() < end) Thread.sleep(10)
        assertEquals("nothing keeps running", 0, children.count())
        assertEquals("nobody waits for a question any more", emptyMap<Any, Any>(), field(client, "underway"))
    }

    @Before fun start() {
        DnsCache.clear()
        AppState.resetStatistics()
        BlockedLog.enabled = true
    }

    @After fun stop() {
        controller.destroy()
        BlockedLog.enabled = false
        AppState.resetStatistics()
        DnsCache.clear()
    }

    @Test fun everyAppGetsItsOwnAnswerInABadNetwork() = runBlocking {
        val answered = AtomicInteger()
        val failed = AtomicInteger()
        val cancelled = AtomicInteger()
        val client = client(trouble = 0.3)
        val forgetful = launch(Dispatchers.Default) { while (isActive) { delay(40); DnsCache.clear() } }
        withTimeout(60_000L * factor) {
            List(48) { worker ->
                launch(Dispatchers.Default) {
                    val app = AskingApp("App $worker", "test.app$worker")
                    repeat(120 * factor) {
                        val number = Random.nextInt(1, 400)
                        val name = (if (number % 5 == 0) "ads" else "host") + Random.nextInt(number) + ".example"
                        val query = DnsWire.addressQuery(name, 1)
                        try {
                            val ask: suspend () -> ByteArray = { client.resolve(query) { app } }
                            val answer = if (Random.nextInt(8) == 0) withTimeoutOrNull(Random.nextLong(1, 15)) { ask() } else ask()
                            if (answer == null) cancelled.incrementAndGet() else {
                                answered.incrementAndGet()
                                assertTrue("$name got an answer to another question", DnsWire.validResponse(query, answer))
                                if (name.startsWith("ads")) assertEquals(DnsWire.BlockCategory.PRO, DnsWire.blockCategory(answer))
                                else assertEquals("192.0.2.${last(name)}", DnsWire.answerAddresses(answer).single().hostAddress)
                            }
                        } catch (_: IOException) { failed.incrementAndGet() }
                    }
                }
            }.joinAll()
        }
        forgetful.cancelAndJoin()
        idle(client)
        client.close()
        val state = AppState.snapshot.value
        val counted = state.queries + state.failures
        val finished = answered.get() + failed.get()
        println("bad network: $answered answered, $failed failed, $cancelled cancelled, ${state.cacheHits} from the cache")
        assertTrue("$counted counted, $finished finished, $cancelled cancelled", counted in finished.toLong()..finished.toLong() + cancelled.get())
        assertTrue("only $answered of $finished were answered", answered.get() > finished * 0.97)
        assertTrue(state.blocked in 1..state.queries)
        for (entry in BlockedLog.entries.value) assertEquals(entry.domain, entry.count, entry.apps.values.sum())
    }

    @Config(shadows = [LocalDatagramsShadow::class])
    @Test fun aSilentRouterDoesNotBlockOtherWork() = runBlocking {
        val service = controller.get()
        val network = org.robolectric.shadows.ShadowNetwork.newInstance(80)
        val networks = org.robolectric.Shadows.shadowOf(service.getSystemService(android.net.ConnectivityManager::class.java))
        networks.addNetwork(network, null)
        networks.setLinkProperties(network, android.net.LinkProperties().apply { setDnsServers(listOf(InetAddress.getLoopbackAddress())) })
        val waiting = List(120) { launch(Dispatchers.IO) { runCatching { LocalSplitDns(service, network).resolve(DnsWire.addressQuery("printer$it.lan", 1)) } } }
        delay(300)
        val begun = System.nanoTime()
        withContext(Dispatchers.IO) { }
        val took = (System.nanoTime() - begun) / 1_000_000
        assertTrue("the router really is silent", waiting.count { it.isActive } > 60)
        assertTrue("other work waited $took ms", took < 500)
        waiting.forEach { it.cancel() }
    }

    @Test fun closingReleasesEverybodyAtAnyMoment() = runBlocking {
        repeat(40 * factor) {
            val client = client(trouble = 0.8, budget = 6_000)
            val waiting = List(40) { id -> async(Dispatchers.IO) { runCatching { client.resolve(DnsWire.addressQuery("host${id % 20}.example", 1)) } } }
            delay(Random.nextLong(25))
            client.close()
            for (app in waiting) withTimeout(2_000) { app.await() }.onFailure { assertTrue(it.toString(), it is IOException) }
            assertTrue(runCatching { client.resolve(DnsWire.addressQuery("late.example", 1)) }.exceptionOrNull() is IOException)
            DnsCache.clear()
        }
    }

    @Test fun theCacheKeepsItsLimitAndNeverMixesNames() {
        val size = { (field(DnsCache, "entries") as Map<*, *>).size }
        List(6) { worker ->
            thread {
                repeat(4_000 * factor) { round ->
                    val name = "host${(round * 7 + worker * 13) % 3_000}.example"
                    val query = DnsWire.addressQuery(name, 1)
                    if (round % 3 == 0) DnsCache.store(query, reply(query))
                    DnsCache.lookup(query)?.let { hit ->
                        check(DnsWire.answerAddresses(hit.response).single().hostAddress == "192.0.2.${last(name)}") { "$name got another address" }
                        check(DnsWire.validResponse(query, hit.response)) { "$name got another question" }
                    }
                    if (round % 1_500 == 0) DnsCache.clear()
                }
            }
        }.map { worker -> AtomicInteger().also { failures -> worker.setUncaughtExceptionHandler { _, error -> error.printStackTrace(); failures.incrementAndGet() } } to worker }
            .forEach { (failures, worker) -> worker.join(); assertEquals(0, failures.get()) }
        for (number in 0 until DnsCache.MAX_ENTRIES + 500) DnsWire.addressQuery("full$number.example", 1).let { DnsCache.store(it, reply(it)) }
        assertEquals(DnsCache.MAX_ENTRIES, size())
    }

    @Test fun theListOfBlockedDomainsStaysConsistent() {
        val running = List(8) { worker ->
            thread {
                val random = Random(worker)
                repeat(1_500 * factor) {
                    val app = AskingApp("App ${random.nextInt(40)}")
                    BlockedLog.record("host${random.nextInt(400)}.example", if (it % 9 == 0) DnsWire.BlockCategory.APP else DnsWire.BlockCategory.PRO, app = app)
                }
            }
        }
        while (running.any { it.isAlive }) check(BlockedLog.entries.value)
        check(BlockedLog.entries.value)
        assertEquals(BlockedLog.LIMIT, BlockedLog.entries.value.size)
    }

    private fun check(entries: List<BlockedEntry>) {
        assertTrue(entries.size <= BlockedLog.LIMIT)
        assertEquals("every domain appears once per kind", entries.size, entries.distinctBy { it.domain to it.appBlocked }.size)
        for (entry in entries) assertEquals(entry.count, entry.apps.values.sum())
    }

    @Test fun brokenMessagesAreRejectedQuietly() {
        val seed = Random.nextLong()
        val random = Random(seed)
        val query = DnsWire.addressQuery("news.example.org", 1)
        val request = DnsUdpPacket.parse(udp(query), 28 + query.size)!!
        val samples = listOf(query, DnsWire.pad(query), TestAnswers.address(query), TestAnswers.blocked(query), DnsWire.nxdomain(query),
            udp(query), DnsUdpPacket.response(request, TestAnswers.address(query)))
        var valid = 0
        repeat(60_000 * factor) { round ->
            var data = samples[random.nextInt(samples.size)].copyOf()
            repeat(random.nextInt(5)) { data[random.nextInt(data.size)] = random.nextInt().toByte() }
            if (random.nextInt(4) == 0) data = data.copyOf(random.nextInt(data.size + 1))
            if (random.nextInt(20) == 0) data = random.nextBytes(random.nextInt(600))
            if (random.nextInt(3) == 0 && data.size >= 28) repair(data)
            try {
                DnsUdpPacket.parse(data, data.size)
                DnsUdpPacket.parse(data, random.nextInt(data.size + 40))
                DnsTcpPacket.parse(data, data.size)
                DnsWire.responseCode(data)
                DnsWire.blockCategory(data)
                DnsWire.hasBlockingEde(data)
                DnsWire.answerAddresses(data)
                DnsWire.validResponse(query, data)
                DnsWire.healthyResponse(query, data)
                DnsCache.store(query, data)
                DnsCache.lookup(query)
                if (DnsWire.validQuery(data)) {
                    valid++
                    DnsWire.firstQuestionName(data)
                    DnsWire.servfail(data)
                    DnsCache.store(data, DnsWire.nxdomain(data))
                    DnsCache.lookup(data)
                    DnsWire.udpSafeResponse(data, ByteArray(4_000))
                    try { DnsWire.pad(data) } catch (_: IllegalArgumentException) { }
                }
            } catch (error: Throwable) {
                throw AssertionError("seed $seed, round $round: " + data.joinToString("") { "%02x".format(it) }, error)
            }
        }
        assertTrue("$valid messages were still valid", valid > 1_000)
    }

    private fun udp(message: ByteArray) = byteArrayOf(0x45, 0, 0, (28 + message.size).toByte(), 0, 0, 0, 0, 64, 17, 0, 0, 198.toByte(), 18, 0, 2, 198.toByte(), 18, 0, 1,
        0x30, 0x39, 0, 53, 0, (8 + message.size).toByte(), 0, 0).plus(message).also(::repair)

    private fun repair(packet: ByteArray) {
        packet[10] = 0; packet[11] = 0
        var sum = (0 until 20 step 2).sumOf { ((packet[it].toInt() and 255) shl 8) or (packet[it + 1].toInt() and 255) }
        while (sum > 0xffff) sum = (sum and 0xffff) + (sum ushr 16)
        packet[10] = (sum.inv() ushr 8).toByte(); packet[11] = sum.inv().toByte()
    }

    @Test fun sharedConnectionsSurviveAnUnreliableServer() = runBlocking {
        val listener = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        val connections = ConcurrentHashMap.newKeySet<Socket>()
        thread(isDaemon = true) {
            while (true) {
                val socket = try { listener.accept() } catch (_: IOException) { return@thread }
                connections += socket
                thread(isDaemon = true) { runCatching { unreliable(socket) }; socket.close(); connections -= socket }
            }
        }
        val session = DotSession(400) { Socket(listener.inetAddress, listener.localPort).apply { tcpNoDelay = true } }
        val answered = AtomicInteger()
        val failed = AtomicInteger()
        withTimeout(40_000L * factor) {
            List(32) {
                launch(Dispatchers.Default) {
                    repeat(60 * factor) {
                        val name = "host${Random.nextInt(10_000)}.example"
                        val query = DnsWire.addressQuery(name, 1)
                        try {
                            val answer = withTimeout(3_000) { session.exchange(query) }.answer
                            assertTrue(name, DnsWire.validResponse(query, answer))
                            assertEquals("192.0.2.${last(name)}", DnsWire.answerAddresses(answer).single().hostAddress)
                            answered.incrementAndGet()
                        } catch (_: IOException) { failed.incrementAndGet() }
                    }
                }
            }.joinAll()
        }
        println("unreliable server: $answered answered, $failed failed, ${connections.size} connections open")
        assertTrue("$answered answered, $failed failed", answered.get() > failed.get() * 3)
        assertTrue("${connections.size} connections are open", connections.size <= 3)
        session.close()
        listener.close()
    }

    private fun unreliable(socket: Socket) {
        val input = DataInputStream(socket.getInputStream())
        val output = socket.getOutputStream()
        val waiting = ArrayList<ByteArray>()
        while (true) {
            waiting += ByteArray(input.readUnsignedShort()).also { input.readFully(it) }
            if (input.available() > 0 && waiting.size < 12) continue
            waiting.shuffle()
            for (query in waiting) when (Random.nextInt(200)) {
                0 -> return
                1 -> { output.write(byteArrayOf(0, 3, 1, 2, 3)); return }
                in 2..5 -> Unit
                in 6..9 -> output.write(DnsWire.framed(reply(DnsWire.addressQuery("other.example", 1))))
                in 10..19 -> repeat(2) { output.write(DnsWire.framed(reply(query))) }
                else -> output.write(DnsWire.framed(reply(query)))
            }
            waiting.clear()
            if (Random.nextInt(20) == 0) Thread.sleep(Random.nextLong(20))
        }
    }
}
