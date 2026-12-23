package org.dnsbunker.android.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class DotSessionTest {
    private class Peer(private val socket: Socket) {
        private val input = DataInputStream(socket.getInputStream())
        fun read(): ByteArray = ByteArray(input.readUnsignedShort()).also { input.readFully(it) }
        fun answer(query: ByteArray) = socket.getOutputStream().write(DnsWire.framed(DnsWire.servfail(query)))
        fun answerAll() { while (true) answer(read()) }
    }

    private val listener = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val connections = AtomicInteger()
    private var session = DotSession(2_000, ::connect)

    private fun connect() = Socket(listener.inetAddress, listener.localPort).apply { tcpNoDelay = true }

    private fun serve(handler: Peer.(Int) -> Unit) {
        thread(isDaemon = true) {
            while (true) {
                val socket = try { listener.accept() } catch (_: IOException) { return@thread }
                val number = connections.incrementAndGet()
                thread(isDaemon = true) { socket.use { runCatching { Peer(it).handler(number) } } }
            }
        }
    }

    private fun question(name: String) = DnsWire.addressQuery(name, 1).also { it[0] = 0; it[1] = 7 }

    private suspend fun assertAnswered(name: String): QueryTiming {
        val query = question(name)
        val exchange = withTimeout(5_000) { session.exchange(query) }
        assertTrue(name, DnsWire.validResponse(query, exchange.answer))
        return exchange.timing
    }

    @After fun stop() {
        session.close()
        listener.close()
    }

    @Test fun answersInAnyOrderReachTheRightCallers() = runBlocking {
        val ids = CopyOnWriteArrayList<Int>()
        serve {
            val queries = List(3) { read() }
            ids += queries.map { ((it[0].toInt() and 255) shl 8) or (it[1].toInt() and 255) }
            queries.asReversed().forEach(::answer)
            read()
        }
        List(3) { async { assertAnswered("host$it.example") } }.awaitAll()
        assertEquals("open queries need different IDs", 3, ids.toSet().size)
        assertEquals(1, connections.get())
    }

    @Test fun onlyWaitingForTheConnectionCountsAsSetup() = runBlocking {
        serve { answerAll() }
        assertTrue(assertAnswered("first.example").cold)
        assertFalse(assertAnswered("second.example").cold)
        assertEquals(1, connections.get())
    }

    @Test fun openQueriesMoveToOneNewConnection() = runBlocking {
        serve { number -> if (number == 1) repeat(5) { read() } else answerAll() }
        List(5) { async { assertAnswered("host$it.example") } }.awaitAll()
        assertEquals(2, connections.get())
    }

    @Test fun connectionClosedWhileIdleIsReplaced() = runBlocking {
        serve { answer(read()) }
        repeat(3) { assertAnswered("host$it.example") }
        assertEquals(3, connections.get())
    }

    @Test fun cancelledQueryNeitherBlocksNorConfusesOthers() = runBlocking {
        serve {
            val abandoned = read()
            val next = read()
            answer(abandoned)
            answer(next)
            answerAll()
        }
        val started = System.nanoTime()
        assertNull(withTimeoutOrNull(200) { session.exchange(question("abandoned.example")) })
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1_500)
        assertAnswered("next.example")
        assertAnswered("last.example")
        assertEquals(1, connections.get())
    }

    @Test fun unansweredQueryDoesNotCostTheConnection() = runBlocking {
        serve {
            while (true) {
                val query = read()
                if (DnsWire.firstQuestionName(query) != "slow.example") answer(query)
            }
        }
        session = DotSession(500, ::connect)
        val slow = async(Dispatchers.IO) { runCatching { session.exchange(question("slow.example")) } }
        repeat(3) {
            delay(50)
            assertAnswered("host$it.example")
        }
        assertTrue(withTimeout(3_000) { slow.await() }.exceptionOrNull() is IOException)
        assertAnswered("later.example")
        assertEquals(1, connections.get())
    }

    @Test fun silentConnectionIsReplaced() = runBlocking {
        serve { number -> if (number == 1) while (true) read() else answerAll() }
        session = DotSession(300, ::connect)
        assertAnswered("host.example")
        assertEquals(2, connections.get())
    }

    @Test fun wrongAnswerOnlyFailsItsOwnQuery() = runBlocking {
        serve {
            while (true) {
                val query = read()
                if (DnsWire.firstQuestionName(query) != "wrong.example") answer(query)
                else answer(question("other.example").also { it[0] = query[0]; it[1] = query[1] })
            }
        }
        val error = runCatching { session.exchange(question("wrong.example")) }.exceptionOrNull()
        assertEquals("DoT answer", error?.message)
        assertAnswered("fine.example")
        assertEquals(1, connections.get())
    }

    @Test fun failedConnectIsRetriedOnceAndDoesNotStick() = runBlocking {
        serve { answerAll() }
        var attempts = 0
        session = DotSession(2_000) {
            attempts++
            if (attempts <= 2) throw IOException("offline")
            if (attempts == 3) throw IllegalStateException("broken")
            connect()
        }
        assertEquals("offline", runCatching { session.exchange(question("host.example")) }.exceptionOrNull()?.message)
        assertEquals(2, attempts)
        assertTrue(runCatching { session.exchange(question("host.example")) }.exceptionOrNull() is IllegalStateException)
        assertAnswered("host.example")
        assertEquals(4, attempts)
    }

    @Test fun closingReleasesWaitingQueriesWithAnError() = runBlocking {
        val received = CompletableDeferred<Unit>()
        serve {
            read()
            received.complete(Unit)
            read()
        }
        val pending = async(Dispatchers.IO) { runCatching { session.exchange(question("host.example")) } }
        withTimeout(5_000) { received.await() }
        session.close()
        assertTrue(withTimeout(1_000) { pending.await() }.exceptionOrNull() is IOException)
        assertTrue(runCatching { session.exchange(question("host.example")) }.exceptionOrNull() is IOException)
        assertEquals(1, connections.get())
    }

    @Test fun connectionFinishedAfterClosingIsDropped() = runBlocking {
        serve { read() }
        val connecting = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        lateinit var late: Socket
        session = DotSession(2_000) {
            connecting.complete(Unit)
            release.await(5, TimeUnit.SECONDS)
            connect().also { late = it }
        }
        val pending = async(Dispatchers.IO) { runCatching { session.exchange(question("host.example")) } }
        withTimeout(5_000) { connecting.await() }
        session.close()
        release.countDown()
        assertTrue(withTimeout(5_000) { pending.await() }.exceptionOrNull() is IOException)
        assertTrue(late.isClosed)
    }
}
