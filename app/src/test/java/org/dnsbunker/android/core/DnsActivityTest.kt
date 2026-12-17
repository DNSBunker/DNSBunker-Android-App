package org.dnsbunker.android.core

import org.junit.Assert.*
import org.junit.Test

class DnsActivityTest {
    @Test fun activityReflectsActualQueryResultsAndClearsWithStatistics() {
        val original = AppState.snapshot.value
        try {
            AppState.recordQuery(20, false)
            assertEquals(DnsActivity.ANSWERED, AppState.snapshot.value.lastActivity)
            AppState.recordQuery(0, false, cached = true)
            assertEquals(DnsActivity.CACHE, AppState.snapshot.value.lastActivity)
            AppState.recordQuery(0, true, cached = true)
            assertEquals(DnsActivity.BLOCKED, AppState.snapshot.value.lastActivity)
            AppState.recordDnsFailure()
            val failed = AppState.snapshot.value
            assertEquals(DnsActivity.FAILED, failed.lastActivity)
            assertTrue(failed.lastActivityMillis > 0)
            assertEquals(original.queries + 3, failed.queries)
            assertEquals(original.failures + 1, failed.failures)
            AppState.resetStatistics()
            assertNull(AppState.snapshot.value.lastActivity)
            assertEquals(0L, AppState.snapshot.value.lastActivityMillis)
        } finally {
            AppState.update { original }
        }
    }
}
