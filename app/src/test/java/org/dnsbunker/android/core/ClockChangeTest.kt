package org.dnsbunker.android.core

import org.dnsbunker.android.vpn.PauseAlarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockChangeTest {
    private val hour = 3_600_000L

    @Test fun pauseNeverOutlivesTheLongestChoiceWhenTheClockMovesBack() {
        val now = 100 * hour
        assertEquals(15 * 60_000L, PauseAlarm.remaining(now + 15 * 60_000L, now))
        assertEquals(4 * hour, PauseAlarm.remaining(now + 4 * hour, now))
        assertEquals(0L, PauseAlarm.remaining(now + 15 * 60_000L, now - 24 * hour))
        assertEquals(0L, PauseAlarm.remaining(now, now))
        assertEquals(0L, PauseAlarm.remaining(0, now))
    }

    @Test fun addressRefreshResumesAfterTheClockMovesBack() {
        val now = 100 * hour
        assertFalse(DnsEndpoint.refreshDue(now, now - 11 * hour))
        assertTrue(DnsEndpoint.refreshDue(now, now - 12 * hour))
        assertTrue(DnsEndpoint.refreshDue(now, now + 1))
        assertTrue(DnsEndpoint.refreshDue(now, 0))
    }

    @Test fun questionNamesAreLowercasedAndAmbiguousLabelsRejected() {
        val query = DnsWire.addressQuery("WwW.Example.ORG", 1)
        assertEquals("www.example.org", DnsWire.firstQuestionName(query))
        for (bad in listOf(46, 92, 32, 200)) {
            val broken = query.copyOf().apply { this[14] = bad.toByte() }
            assertTrue(runCatching { DnsWire.firstQuestionName(broken) }.isFailure)
        }
    }
}
