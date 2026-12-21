package org.dnsbunker.android.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtectionIndicatorTest {
    @Test fun onlyConfirmedPrimaryConnectionsShowVerified() {
        val active = RuntimeSnapshot(status = ProtectionStatus.ACTIVE, underlayAvailable = true)
        assertTrue(active.primaryVerified)
        ProtectionStatus.entries.filterNot { it == ProtectionStatus.ACTIVE }.forEach {
            assertFalse(active.copy(status = it).primaryVerified)
        }
        assertFalse(active.copy(checkingDns = true).primaryVerified)
        assertFalse(active.copy(privateDnsStrict = true).primaryVerified)
        assertFalse(active.copy(underlayAvailable = false).primaryVerified)
        assertFalse(active.copy(fallbackActive = true).primaryVerified)
    }
}
