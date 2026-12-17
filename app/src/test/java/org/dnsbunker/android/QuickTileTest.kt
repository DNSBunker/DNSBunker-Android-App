package org.dnsbunker.android

import android.os.Looper
import android.service.quicksettings.Tile
import org.dnsbunker.android.core.AppState
import org.dnsbunker.android.core.ProtectionStatus
import org.dnsbunker.android.vpn.QuickTile
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class QuickTileTest {
    @Test fun onlyConfirmedProtectionLightsUpTheTile() {
        val original = AppState.snapshot.value
        val controller = Robolectric.buildService(QuickTile::class.java).create()
        val service = controller.get()
        try {
            service.onStartListening()
            for (status in ProtectionStatus.entries) {
                AppState.update { it.copy(status = status) }
                shadowOf(Looper.getMainLooper()).idle()
                val expected = if (status == ProtectionStatus.ACTIVE) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                assertEquals(status.name, expected, service.qsTile!!.state)
            }
            service.onStopListening()
            AppState.update { it.copy(status = ProtectionStatus.ACTIVE) }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(Tile.STATE_INACTIVE, service.qsTile!!.state)
        } finally {
            service.onStopListening()
            AppState.update { original }
        }
    }
}
