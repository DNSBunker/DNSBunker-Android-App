package org.dnsbunker.android.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HealthWatchTest {
    private suspend fun TestScope.pause(active: Boolean, interactive: Boolean, hintAfter: Long?, settling: Boolean = false): Pair<Boolean, Long> {
        val watch = HealthWatch()
        val started = currentTime
        val result = async { watch.pause(active, settling, interactive) }
        if (hintAfter != null) { delay(hintAfter); watch.hint() }
        return result.await() to currentTime - started
    }

    @Test fun checksFollowTheStateOfConnectionAndScreen() {
        assertEquals(60_000L, HealthWatch.interval(active = true, settling = false, interactive = true))
        assertEquals(300_000L, HealthWatch.interval(active = true, settling = true, interactive = false))
        assertEquals(3_000L, HealthWatch.interval(active = false, settling = true, interactive = false))
        assertEquals(10_000L, HealthWatch.interval(active = false, settling = false, interactive = true))
        assertEquals(60_000L, HealthWatch.interval(active = false, settling = false, interactive = false))
    }

    @Test fun aSleepingDeviceIsOnlyCheckedWhenThereIsAReason() {
        assertFalse(HealthWatch.needed(steady = true, interactive = false, answered = false))
        assertTrue(HealthWatch.needed(steady = true, interactive = true, answered = false))
        assertTrue(HealthWatch.needed(steady = true, interactive = false, answered = true))
        assertTrue(HealthWatch.needed(steady = false, interactive = false, answered = false))
    }

    @Test fun quietConnectionsUseTheFullInterval() = runTest {
        assertEquals(false to 60_000L, pause(active = true, interactive = true, hintAfter = null))
        assertEquals(false to 300_000L, pause(active = true, interactive = false, hintAfter = null))
        assertEquals(false to 3_000L, pause(active = false, interactive = false, hintAfter = null, settling = true))
    }

    @Test fun queryResultsBringTheNextCheckForward() = runTest {
        assertEquals(true to 100_000L, pause(active = true, interactive = false, hintAfter = 100_000))
        assertEquals(true to 20_000L, pause(active = false, interactive = false, hintAfter = 20_000))
    }

    @Test fun manyFailingQueriesCannotCauseAProbeStorm() = runTest {
        assertEquals(true to 15_000L, pause(active = true, interactive = true, hintAfter = 100))
        assertEquals(true to 10_000L, pause(active = false, interactive = false, hintAfter = 100))
        assertEquals(false to 10_000L, pause(active = false, interactive = true, hintAfter = 100))
    }

    @Test fun hintsFromBeforeThePauseAreIgnored() = runTest {
        val watch = HealthWatch()
        watch.hint()
        watch.hint()
        assertEquals(false, watch.pause(active = true, settling = false, interactive = true))
        assertEquals(60_000L, currentTime)
    }
}
