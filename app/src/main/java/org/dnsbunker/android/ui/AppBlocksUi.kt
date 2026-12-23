package org.dnsbunker.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.SignalCellularOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.dnsbunker.android.R
import org.dnsbunker.android.core.AppBlocks
import org.dnsbunker.android.core.DnsSettings
import org.dnsbunker.android.vpn.QueryOwners

@Composable
internal fun appBlocksSummary(blocks: AppBlocks): String =
    if (blocks.all.isEmpty()) stringResource(R.string.app_blocks_none)
    else stringResource(R.string.app_blocks_summary, blocks.wifi.size, blocks.mobile.size)

internal fun blocksApps(settings: DnsSettings) = QueryOwners.supported && settings.activeAppBlocks.all.isNotEmpty()

@Composable
internal fun AppBlocksDialog(settings: DnsSettings, onSave: (AppBlocks) -> Unit, onDismiss: () -> Unit, search: String = "") {
    val manager = LocalContext.current.packageManager
    val excluded = settings.tunnelExclusions
    var wifi by rememberSaveable(stateSaver = packagesSaver) { mutableStateOf(settings.appBlocks.wifi) }
    var mobile by rememberSaveable(stateSaver = packagesSaver) { mutableStateOf(settings.appBlocks.mobile) }
    val blocks = settings.appBlocks.copy(wifi = wifi, mobile = mobile)
    var risky by rememberSaveable { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    fun change(pkg: String, onWifi: Boolean, blocked: Boolean) {
        val next = if (onWifi) blocks.withWifi(pkg, blocked) else blocks.withMobile(pkg, blocked)
        wifi = next.wifi
        mobile = next.mobile
    }
    fun tap(app: AppItem, onWifi: Boolean, blocked: Boolean) {
        if (blocked && app.system && app.pkg !in blocks.all) risky = Triple(app.pkg, app.label, onWifi) else change(app.pkg, onWifi, blocked)
    }
    AppListDialog(
        title = R.string.app_blocks_title, filter = R.string.filter_blocked, saved = settings.appBlocks.all, marked = blocks.all,
        onDone = { onSave(blocks) }, onDismiss = onDismiss, search = search,
        offer = { app -> runCatching { !QueryOwners.isCore(manager.getApplicationInfo(app.pkg, 0).uid) }.getOrDefault(true) },
        hints = {
            Hint(stringResource(R.string.app_blocks_body))
            Hint(stringResource(R.string.app_blocks_resting))
        },
    ) { app ->
        AppBlockRow(app, app.pkg in excluded, app.pkg in wifi, app.pkg in mobile, onWifi = { tap(app, true, it) }, onMobile = { tap(app, false, it) })
    }
    risky?.let { (pkg, label, onWifi) ->
        ExpertDialog(R.string.app_block_system_title, R.string.app_block_system_body, R.string.app_block_system_confirm, seconds = 5,
            onConfirm = { change(pkg, onWifi, true); risky = null }, onDismiss = { risky = null }, label)
    }
}

@Composable
private fun AppBlockRow(app: AppItem, excluded: Boolean, wifi: Boolean, mobile: Boolean, onWifi: (Boolean) -> Unit, onMobile: (Boolean) -> Unit) {
    val note = when {
        excluded -> R.string.app_excluded
        wifi && mobile -> R.string.app_blocked
        wifi -> R.string.app_blocked_wifi
        mobile -> R.string.app_blocked_mobile
        else -> null
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(app.pkg)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(app.label, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(app.described(note?.let { stringResource(it) } ?: app.pkg), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (note != null && !excluded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        BlockToggle(Icons.Default.Wifi, Icons.Default.WifiOff, stringResource(R.string.app_block_wifi, app.label), wifi, !excluded, onWifi)
        BlockToggle(Icons.Default.SignalCellularAlt, Icons.Default.SignalCellularOff, stringResource(R.string.app_block_mobile, app.label), mobile, !excluded, onMobile)
    }
}

@Composable
private fun BlockToggle(open: ImageVector, closed: ImageVector, action: String, blocked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) =
    IconToggleButton(checked = blocked, onCheckedChange = onChange, enabled = enabled) {
        Icon(if (blocked) closed else open, contentDescription = action, tint = when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
            blocked -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.primary
        })
    }
