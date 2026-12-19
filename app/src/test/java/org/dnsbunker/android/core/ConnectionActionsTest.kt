package org.dnsbunker.android.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionActionsTest {
    private val degraded = RuntimeSnapshot(status = ProtectionStatus.DEGRADED, underlayAvailable = true)

    @Test fun retryRequiresAnAvailableNetworkAndNoPendingCheck() {
        assertTrue(degraded.canReconnect)
        assertFalse(degraded.copy(checkingDns = true).canReconnect)
        assertFalse(degraded.copy(captivePortal = true).canReconnect)
        assertFalse(degraded.copy(clockWrong = true).canReconnect)
        assertFalse(degraded.copy(underlayAvailable = false).canReconnect)
        assertFalse(degraded.copy(underlayAvailable = false, fallbackActive = true).usingFallback)
    }

    @Test fun diagnosticsRequireAnActiveTunnelAndDoNotOverlap() {
        for (state in ProtectionStatus.entries) {
            val snapshot = degraded.copy(status = state)
            if (state == ProtectionStatus.ACTIVE || state == ProtectionStatus.DEGRADED) assertTrue(snapshot.canDiagnose)
            else assertFalse(snapshot.canDiagnose)
        }
        assertFalse(degraded.copy(checkingDns = true).canDiagnose)
        assertFalse(degraded.copy(underlayAvailable = false).canDiagnose)
        assertFalse(degraded.copy(captivePortal = true).canDiagnose)
        assertFalse(degraded.copy(diagnosticsRunning = true).canDiagnose)
    }

    @Test fun fallbackOnlyAppearsDuringProtection() {
        for (state in ProtectionStatus.entries) {
            val snapshot = degraded.copy(status = state, fallbackActive = true)
            if (state == ProtectionStatus.ACTIVE || state == ProtectionStatus.DEGRADED) {
                assertTrue(snapshot.usingFallback)
                assertTrue(snapshot.canReconnect)
            } else {
                assertFalse(snapshot.usingFallback)
                assertFalse(snapshot.canReconnect)
            }
        }
        assertFalse(degraded.copy(status = ProtectionStatus.ACTIVE).canReconnect)
    }
}
