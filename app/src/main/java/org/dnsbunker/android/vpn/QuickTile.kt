package org.dnsbunker.android.vpn

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.dnsbunker.android.MainActivity
import org.dnsbunker.android.R
import org.dnsbunker.android.core.AppState
import org.dnsbunker.android.core.PrivateDns
import org.dnsbunker.android.core.ProtectionStatus

@RequiresApi(24)
class QuickTile : TileService() {
    private var listening: Job? = null

    override fun onStartListening() {
        listening?.cancel()
        listening = CoroutineScope(Dispatchers.Main.immediate).launch {
            AppState.snapshot.map { it.status }.distinctUntilChanged().collect { show(it) }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
    }

    override fun onDestroy() {
        listening?.cancel()
        super.onDestroy()
    }

    private fun show(status: ProtectionStatus) {
        val tile = qsTile ?: return
        tile.state = if (status == ProtectionStatus.ACTIVE) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = when (status) {
            ProtectionStatus.STARTING -> getString(R.string.status_starting)
            ProtectionStatus.WIFI_EXEMPT -> getString(R.string.status_exempt)
            ProtectionStatus.PORTAL -> getString(R.string.status_portal)
            ProtectionStatus.PAUSED -> getString(R.string.tile_paused)
            ProtectionStatus.DEGRADED -> getString(R.string.status_degraded)
            ProtectionStatus.ERROR -> getString(R.string.status_error)
            else -> null
        }
        tile.updateTile()
    }

    override fun onClick() {
        val status = AppState.snapshot.value.status
        when (status) {
            ProtectionStatus.ACTIVE -> {
                if (isLocked) unlockAndRun { stopProtection() } else stopProtection()
            }
            ProtectionStatus.STARTING, ProtectionStatus.WIFI_EXEMPT, ProtectionStatus.DEGRADED -> openApp()
            else -> {
                if (PrivateDns.active(this)) return openApp()
                if (!runCatching { VpnService.prepare(this) == null }.getOrDefault(false)) return openApp()
                val action = if (status == ProtectionStatus.PAUSED || status == ProtectionStatus.PORTAL)
                    DnsVpnService.ACTION_RESUME else DnsVpnService.ACTION_START
                try {
                    ContextCompat.startForegroundService(this, Intent(this, DnsVpnService::class.java).setAction(action))
                } catch (_: RuntimeException) {
                    openApp()
                }
            }
        }
    }

    private fun stopProtection() {
        if (AppState.snapshot.value.status != ProtectionStatus.ACTIVE) return
        try {
            startService(Intent(this, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_STOP))
        } catch (_: RuntimeException) {
            openApp()
        }
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }
}
