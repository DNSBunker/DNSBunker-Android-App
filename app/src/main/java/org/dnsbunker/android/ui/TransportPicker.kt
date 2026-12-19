package org.dnsbunker.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.dnsbunker.android.R
import org.dnsbunker.android.core.NativeQuic
import org.dnsbunker.android.core.TransportSelection

@Composable
internal fun TransportPicker(selection: TransportSelection, proxied: Boolean, save: (TransportSelection) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val quic = NativeQuic.available
    val defaults = TransportSelection()
    val available = TransportSelection.ALL_PROTOCOLS.filter { protocol ->
        defaults.copy(protocols = setOf(protocol)).compatible(proxied, quic)
    }
    val compatible = selection.compatible(proxied, quic)
    val title = stringResource(R.string.transport_picker_title)
    val automatic = stringResource(R.string.transport_picker_auto)
    val summary = when {
        !compatible -> stringResource(R.string.transport_picker_required)
        selection == defaults -> automatic
        else -> available.filter { it in selection.protocols }.joinToString(", ") + " · " +
            (selection.identities.singleOrNull() ?: automatic)
    }
    LinkRow(title, summary, highlight = !compatible) { open = true }
    if (!open) return

    var protocols by rememberSaveable(selection) { mutableStateOf(ArrayList(selection.protocols)) }
    var identity by rememberSaveable(selection) { mutableStateOf(selection.identities.singleOrNull()) }
    val valid = protocols.any { it in available }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Hint(stringResource(R.string.transport_picker_scope))
                TextButton(enabled = protocols.toSet() != defaults.protocols || identity != null, onClick = {
                    protocols = ArrayList(defaults.protocols)
                    identity = null
                }) {
                    Text(stringResource(R.string.transport_picker_reset))
                }
                Text(stringResource(R.string.transport_picker_protocols), fontWeight = FontWeight.SemiBold)
                if (proxied || !quic) {
                    Hint(stringResource(if (proxied) R.string.transport_picker_proxy else R.string.transport_picker_native))
                }
                for (protocol in TransportSelection.ALL_PROTOCOLS) {
                    val enabled = protocol in available
                    val checked = protocol in protocols
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox) {
                                protocols = ArrayList(if (it) protocols + protocol else protocols - protocol)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Checkbox(checked = checked, enabled = enabled, onCheckedChange = null)
                        Text(protocol, color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f))
                    }
                }
                if (!valid) Hint(stringResource(R.string.transport_picker_required), warning())
                Text(stringResource(R.string.transport_picker_identity), Modifier.padding(top = 8.dp), fontWeight = FontWeight.SemiBold)
                Hint(stringResource(R.string.transport_picker_certificate))
                Column(Modifier.selectableGroup()) {
                    for (option in listOf(null) + TransportSelection.ALL_IDENTITIES) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .selectable(selected = identity == option, role = Role.RadioButton) { identity = option },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = identity == option, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(when (option) {
                                "SNI" -> stringResource(R.string.transport_picker_sni)
                                "IP" -> stringResource(R.string.transport_picker_ip)
                                else -> automatic
                            })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                save(TransportSelection(protocols.toSet(), identity?.let { setOf(it) } ?: defaults.identities))
                open = false
            }) { Text(stringResource(R.string.fallback_save)) }
        },
        dismissButton = {
            TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) }
        },
    )
}
