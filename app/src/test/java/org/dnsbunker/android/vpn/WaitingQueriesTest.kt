package org.dnsbunker.android.vpn

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WaitingQueriesTest {
    private var now = 0L
    private val waiting = WaitingQueries(1_000) { now }

    @Test fun theOldestQueryMakesRoom() = runTest {
        val stuck = List(WaitingQueries.LIMIT) { backgroundScope.async { waiting.ask<String> { awaitCancellation() } } }
        runCurrent()
        now = 999
        assertNull("nobody has waited long enough", waiting.ask { "answer" })
        now = 1_000
        assertEquals("answer", waiting.ask { "answer" })
        runCurrent()
        assertTrue(stuck.first().isCompleted)
        assertNull(stuck.first().await())
        assertTrue(stuck.drop(1).all { it.isActive })
    }

    @Test fun anAnswerFreesItsPlace() = runTest {
        val gate = CompletableDeferred<String>()
        val first = List(WaitingQueries.LIMIT) { backgroundScope.async { waiting.ask { gate.await() } } }
        runCurrent()
        assertNull(waiting.ask { "too early" })
        gate.complete("answer")
        for (query in first) assertEquals("answer", query.await())
        repeat(3 * WaitingQueries.LIMIT) { assertEquals("next", waiting.ask { "next" }) }
    }

    @Test fun whoStopsAskingFreesThePlaceToo() = runTest {
        val gone = List(WaitingQueries.LIMIT) { backgroundScope.async { waiting.ask<String> { awaitCancellation() } } }
        runCurrent()
        gone.forEach { it.cancel() }
        runCurrent()
        assertTrue(gone.all { it.isCancelled })
        assertEquals("answer", waiting.ask { "answer" })
    }

    @Test fun errorsReachTheAsker() = runTest {
        assertTrue(runCatching { waiting.ask<String> { throw java.io.IOException("lost") } }.exceptionOrNull() is java.io.IOException)
    }
}