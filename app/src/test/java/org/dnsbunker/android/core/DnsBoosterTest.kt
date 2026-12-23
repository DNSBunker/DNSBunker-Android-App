package org.dnsbunker.android.core

import android.os.SystemClock
import java.io.IOException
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class DnsBoosterTest {
    private val controller = Robolectric.buildService(DnsVpnService::class.java).create()
    private val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var server: suspend (ByteArray) -> ByteArray = { address(it) }
    private val transport = object : DnsTransport {
        override val name = "DoH/2 · IP"
        override suspend fun query(message: ByteArray): ByteArray { asked += DnsWire.firstQuestionName(message); return server(message) }
    }
    private val client = client(DnsSettings())

    private fun client(settings: DnsSettings) = DnsClient(controller.get(), null, settings, transportOverride = listOf(transport))

    private fun query(id: Int = 1, name: String = "example.org") = DnsWire.addressQuery(name, 1).apply { this[0] = 0; this[1] = id.toByte() }

    private fun addressOf(answer: ByteArray) = DnsWire.answerAddresses(answer).single().hostAddress

    private fun storeExpired() = DnsCache.store(query(), address(query(), 1), SystemClock.elapsedRealtime() - 90_000)

    private suspend fun until(condition: () -> Boolean) = withTimeout(3_000) { while (!condition()) delay(5) }

    @Before fun start() {
        DnsCache.clear()
        AppState.resetStatistics()
    }

    @After fun stop() {
        client.close()
        controller.destroy()
        AppState.resetStatistics()
        DnsCache.clear()
    }

    @Test fun theSameQuestionGoesOutOnlyOnce() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        server = { gate.await(); address(it) }
        val answers = List(5) { id -> async(Dispatchers.IO) { client.resolve(query(id)) } }
        until { asked.isNotEmpty() }
        delay(150)
        assertEquals(listOf("example.org"), asked)
        gate.complete(Unit)
        for ((id, answer) in answers.withIndex()) assertTrue("every app gets its own answer", DnsWire.validResponse(query(id), answer.await()))
        assertEquals(1, asked.size)
        val state = AppState.snapshot.value
        assertEquals(listOf(5L, 4L), listOf(state.queries, state.cacheHits))
    }

    @Test fun otherQuestionsDoNotWait() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        server = { if (DnsWire.firstQuestionName(it) == "slow.example") gate.await(); address(it) }
        val slow = async(Dispatchers.IO) { client.resolve(query(name = "slow.example")) }
        until { asked.isNotEmpty() }
        withTimeout(1_000) { client.resolve(query()) }
        assertFalse(slow.isCompleted)
        gate.complete(Unit)
        assertEquals("192.0.2.7", addressOf(slow.await()))
    }

    @Test fun afterAFailureTheWaitingAppAsksItself() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        server = { gate.await(); if (asked.size == 1) throw IOException("lost"); address(it) }
        val first = async(Dispatchers.IO) { runCatching { client.resolve(query(1)) } }
        until { asked.isNotEmpty() }
        val second = async(Dispatchers.IO) { client.resolve(query(2)) }
        delay(100)
        gate.complete(Unit)
        assertTrue(first.await().isFailure)
        assertEquals("192.0.2.7", addressOf(second.await()))
        assertEquals(2, asked.size)
    }

    @Test fun closingReleasesAWaitingApp() = runBlocking {
        server = { awaitCancellation() }
        val pending = List(2) { id -> async(Dispatchers.IO) { runCatching { client.resolve(query(id)) } } }
        until { asked.isNotEmpty() }
        delay(50)
        client.close()
        for (app in pending) assertTrue(withTimeout(1_000) { app.await() }.exceptionOrNull() is IOException)
        assertEquals(1, asked.size)
    }

    @Test fun anExpiredAnswerIsUsedAtOnceAndRenewedOnce() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        server = { gate.await(); address(it) }
        storeExpired()
        for (id in 1..3) assertEquals("192.0.2.1", addressOf(withTimeout(1_000) { client.resolve(query(id)) }))
        until { asked.isNotEmpty() }
        gate.complete(Unit)
        until { DnsCache.lookup(query())?.fresh == true }
        assertEquals("192.0.2.7", addressOf(client.resolve(query())))
        assertEquals(1, asked.size)
        val state = AppState.snapshot.value
        assertEquals(listOf(4L, 4L, 0L), listOf(state.queries, state.cacheHits, state.failures))
    }

    @Test fun aFailedRenewalKeepsTheOldAnswerForNow() = runBlocking {
        server = { throw IOException("offline") }
        storeExpired()
        repeat(2) { round ->
            assertEquals("192.0.2.1", addressOf(client.resolve(query())))
            until { asked.size == round + 1 }
            delay(50)
        }
        assertEquals(0L, AppState.snapshot.value.failures)
    }

    @Test fun withoutTheBoosterANewAnswerComesFirst() = runBlocking {
        storeExpired()
        client(DnsSettings(dnsBooster = false)).use { assertEquals("192.0.2.7", addressOf(it.resolve(query()))) }
    }
}
