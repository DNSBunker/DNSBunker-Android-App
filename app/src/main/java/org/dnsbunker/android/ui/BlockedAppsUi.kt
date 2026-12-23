package org.dnsbunker.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.dnsbunker.android.R
import org.dnsbunker.android.core.AskingApp
import org.dnsbunker.android.core.BlockedEntry

internal data class BlockedApp(val app: AskingApp, val domains: Map<BlockedEntry, Int>) {
    val count = domains.values.sum()
}

internal fun blockedApps(entries: List<BlockedEntry>): List<BlockedApp> =
    entries.flatMap { entry -> entry.apps.map { (app, count) -> app to (entry to count) } }
        .groupBy({ it.first }, { it.second })
        .map { (app, domains) -> BlockedApp(app, domains.sortedByDescending { it.second }.toMap()) }
        .sortedWith(compareByDescending<BlockedApp> { it.count }.thenBy { it.app.name.lowercase() })

@Composable
internal fun <T> ShortList(items: List<T>, limit: Int, vararg keys: Any?, row: @Composable (T) -> Unit) {
    var expanded by remember(*keys) { mutableStateOf(false) }
    for (item in if (expanded) items else items.take(limit)) row(item)
    if (items.size > limit) TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) stringResource(R.string.show_less) else stringResource(R.string.show_all, items.size))
    }
}

@Composable
internal fun BlockedAppsList(apps: List<BlockedApp>, openDomain: (BlockedEntry) -> Unit, blockApp: ((String) -> Unit)?) {
    var open by remember { mutableStateOf<AskingApp?>(null) }
    ShortList(apps, 5) { item ->
        val expanded = open == item.app
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { open = if (expanded) null else item.app }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(item.app.pkg)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.app.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.blocked_count, item.count) + " · " + stringResource(R.string.blocked_app_domains, item.domains.size),
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (expanded) Column(Modifier.padding(start = 48.dp)) {
            ShortList(item.domains.toList(), 10) { (entry, count) ->
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { openDomain(entry) }.padding(vertical = 8.dp)) {
                    Text(entry.domain, Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.blocked_count, count), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val pkg = item.app.pkg
            if (pkg != null && blockApp != null) OutlinedButton(onClick = { blockApp(pkg) }) { Text(stringResource(R.string.app_blocks_title)) }
        }
    }
}
