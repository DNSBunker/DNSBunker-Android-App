package org.dnsbunker.android.core

import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ResolverGateTest {
    private var client: String? = null
    private fun TestScope.gate() = ResolverGate { currentTime }

    @Test fun queriesOnlyWaitWhileANewClientIsExpected() = runTest {
        val gate = gate()
        assertNull(gate.ask({ client }) { it })
        assertEquals(0, currentTime)
        gate.expect()
        val waiting = async { gate.ask({ client }) { "answer from $it" } }
        delay(400)
        client = "mobile"
        gate.changed()
        assertEquals("answer from mobile", waiting.await())
        assertEquals(400, currentTime)
    }

    @Test fun waitingEndsWithTheDeadline() = runTest {
        val gate = gate()
        gate.expect()
        delay(1_000)
        gate.changed()
        assertNull(gate.ask({ client }) { it })
        assertEquals(ResolverGate.WAIT_MS, currentTime)
        assertNull(gate.ask({ client }) { it })
        assertEquals(ResolverGate.WAIT_MS, currentTime)
    }

    @Test fun queriesOnALostNetworkMoveToTheNextClient() = runTest {
        val gate = gate()
        val asked = mutableListOf<String>()
        client = "wifi"
        val answer = async {
            gate.ask({ client }) {
                asked += it
                if (it == "wifi") { delay(100); throw IOException("Network changed") }
                it
            }
        }
        delay(50)
        gate.expect()
        client = null
        gate.changed()
        delay(250)
        client = "mobile"
        gate.changed()
        assertEquals("mobile", answer.await())
        assertEquals(listOf("wifi", "mobile"), asked)
        assertEquals(300, currentTime)
    }

    @Test fun answersOfAReplacedClientAreDiscarded() = runTest {
        val gate = gate()
        client = "old"
        val answer = gate.ask({ client }) { it.also { client = "new" } }
        assertEquals("new", answer)
    }

    @Test fun failuresOfTheCurrentClientAreNotRepeated() = runTest {
        val gate = gate()
        var calls = 0
        client = "wifi"
        gate.expect()
        assertNull(gate.ask<String, String>({ client }) { calls++; throw IOException("offline") })
        assertEquals(1, calls)
        assertEquals(0, currentTime)
    }

    @Test fun repeatedReplacementsCannotKeepAQueryForever() = runTest {
        val gate = gate()
        var calls = 0
        client = "0"
        assertNull(gate.ask<String, String>({ client }) { delay(1_000); client = "${++calls}"; throw IOException("Network changed") })
        assertEquals(3, calls)
    }

    @Test fun cancelledQueriesStayCancelled() = runTest {
        val gate = gate()
        client = "wifi"
        var finished = false
        val query = launch { gate.ask<String, String>({ client }) { awaitCancellation() }; finished = true }
        runCurrent()
        query.cancelAndJoin()
        assertFalse(finished)
    }
}
