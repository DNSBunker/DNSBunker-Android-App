package org.dnsbunker.android.core

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdvancedStatsTest {
    private val initial = AppState.snapshot.value

    @After fun cleanUp() {
        AdvancedStats.setEnabled(false)
        AppState.update { initial }
    }

    @Test fun disabledStatsIgnoreQueriesAndDisablingErasesAggregates() {
        AdvancedStats.setEnabled(false)
        AppState.recordQuery(30, true, transport = "DoT · IP")
        AppState.recordDnsFailure()
        assertEquals(AdvancedStatsSnapshot(), AdvancedStats.snapshot.value)
        AdvancedStats.setEnabled(true)
        AppState.recordQuery(10, false, transport = "DoT · IP")
        AppState.recordDnsFailure()
        AdvancedStats.setEnabled(true)
        assertEquals(1L, AdvancedStats.snapshot.value.successful)
        assertEquals(1L, AdvancedStats.snapshot.value.failures)
        AdvancedStats.setEnabled(false)
        assertEquals(AdvancedStatsSnapshot(), AdvancedStats.snapshot.value)
    }

    @Test fun winningTransportAndLocalSourcesStaySeparateAndNormalResetKeepsConsent() {
        AdvancedStats.setEnabled(true)
        AppState.update { it.copy(transport = "DoT · SNI") }
        AppState.recordQuery(10, true, transport = "DoQ · IP")
        AppState.recordQuery(30, false, transport = "DoQ · IP")
        AppState.recordQuery(80, false, transport = "DoH/2 · SNI")
        AppState.recordQuery(0, true, cached = true)
        AppState.recordQuery(12, false, source = AdvancedStatsSource.FALLBACK)
        AppState.recordQuery(3, false, source = AdvancedStatsSource.ROUTER)
        AppState.recordDnsFailure()
        AppState.recordFailure("unrelated VPN error")
        val data = AdvancedStats.snapshot.value
        assertEquals(6L, data.successful)
        assertEquals(1L, data.failures)
        assertEquals(5, data.rows.size)
        val quic = data.rows.single { it.transport == "DoQ · IP" }
        assertEquals(2L, quic.queries)
        assertEquals(1L, quic.blocked)
        assertEquals(20L, quic.averageMillis)
        assertEquals(30L, quic.maxMillis)
        assertEquals(1L, data.rows.single { it.source == AdvancedStatsSource.CACHE }.blocked)
        assertEquals(12L, data.rows.single { it.source == AdvancedStatsSource.FALLBACK }.averageMillis)
        assertEquals(3L, data.rows.single { it.source == AdvancedStatsSource.ROUTER }.averageMillis)
        AppState.resetStatistics()
        assertEquals(AdvancedStatsSnapshot(enabled = true), AdvancedStats.snapshot.value)
    }

    @Test fun unknownNamesAreNotRetainedOrAllowedToGrowTheTable() {
        AdvancedStats.setEnabled(true)
        repeat(500) {
            AdvancedStats.record(AdvancedStatsSource.UPSTREAM, "server$it.example", 10, false)
            AdvancedStats.record(AdvancedStatsSource.FALLBACK, "DoT · SNI", 20, false)
        }
        val rows = AdvancedStats.snapshot.value.rows
        assertEquals(2, rows.size)
        rows.forEach {
            assertNull(it.transport)
            assertEquals(500L, it.queries)
        }
    }

    @Test fun disablingDuringConcurrentRequestsCannotRepopulateTheTable() {
        AdvancedStats.setEnabled(true)
        val executor = Executors.newFixedThreadPool(4)
        val started = CountDownLatch(4)
        try {
            val tasks = List(4) {
                executor.submit {
                    AdvancedStats.recordFailure()
                    started.countDown()
                    repeat(500) {
                        AdvancedStats.record(AdvancedStatsSource.UPSTREAM, "DoH/3 · SNI", 8, false)
                        AdvancedStats.recordFailure()
                    }
                }
            }
            check(started.await(5, TimeUnit.SECONDS))
            AdvancedStats.setEnabled(false)
            tasks.forEach { it.get(5, TimeUnit.SECONDS) }
            assertEquals(AdvancedStatsSnapshot(), AdvancedStats.snapshot.value)
        } finally {
            executor.shutdownNow()
        }
    }
}
