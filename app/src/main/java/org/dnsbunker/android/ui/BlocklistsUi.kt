package org.dnsbunker.android.ui

import android.content.ActivityNotFoundException
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.NumberFormat
import org.dnsbunker.android.R
import org.dnsbunker.android.core.Blocklist
import org.dnsbunker.android.core.BlocklistOptions
import org.dnsbunker.android.core.BlocklistProblem
import org.dnsbunker.android.core.BlocklistState
import org.dnsbunker.android.core.Blocklists
import org.dnsbunker.android.core.DnsSettings
import org.dnsbunker.android.core.DomainRules

private fun count(number: Int): String = NumberFormat.getIntegerInstance().format(number)

@Composable
internal fun blocklistsSummary(state: BlocklistState): String =
    if (state.lists.isEmpty()) stringResource(R.string.blocklists_none)
    else stringResource(R.string.blocklists_summary, state.lists.size, count(state.rules))

@Composable
private fun explain(problem: BlocklistProblem): String = when (problem) {
    BlocklistProblem.ADDRESS -> stringResource(R.string.blocklist_problem_address)
    BlocklistProblem.DUPLICATE -> stringResource(R.string.blocklist_problem_duplicate)
    BlocklistProblem.TOO_MANY_LISTS -> stringResource(R.string.blocklist_problem_lists, Blocklists.MAX_LISTS)
    BlocklistProblem.UNREACHABLE -> stringResource(R.string.blocklist_problem_unreachable)
    BlocklistProblem.UNREADABLE -> stringResource(R.string.blocklist_problem_unreadable)
    BlocklistProblem.NO_RULES -> stringResource(R.string.blocklist_problem_format)
    BlocklistProblem.TOO_MANY_RULES -> stringResource(R.string.blocklist_problem_rules, count(Blocklists.MAX_RULES))
    BlocklistProblem.TOO_LARGE -> stringResource(R.string.blocklist_problem_size, Blocklists.MAX_MEGABYTES)
    BlocklistProblem.NO_MEMORY -> stringResource(R.string.blocklist_problem_memory)
    BlocklistProblem.STORAGE -> stringResource(R.string.blocklist_problem_storage)
}

@Composable
private fun interval(hours: Int): String = when {
    hours == Blocklists.NEVER -> stringResource(R.string.blocklists_never)
    hours <= 24 -> pluralStringResource(R.plurals.blocklists_hours, hours, hours)
    else -> pluralStringResource(R.plurals.blocklists_days, hours / 24, hours / 24)
}

@Composable
internal fun BlocklistsDialog(settings: DnsSettings, setOptions: (BlocklistOptions) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state by Blocklists.state.collectAsStateWithLifecycle()
    val options = settings.blocklists
    var address by rememberSaveable { mutableStateOf("") }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var replacing by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmExpert by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        val list = replacing
        if (file != null) { if (list == null) Blocklists.add(context, file) else Blocklists.replace(context, list, file) }
    }
    val idle = state.loading == null
    LaunchedEffect(state.lists.size) {
        val typed = Blocklists.address(address)
        if (state.lists.any { it.address != null && it.address == typed }) address = ""
    }
    fun add() { if (address.isNotBlank() && idle) Blocklists.add(context, address) }
    fun pick(list: String?) {
        replacing = list
        try { picker.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) { Blocklists.report(BlocklistProblem.UNREADABLE) }
    }
    fun close() {
        if (idle) Blocklists.report(null)
        onDismiss()
    }

    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.blocklists_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Button(onClick = ::close) { Text(stringResource(R.string.apps_done)) }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Hint(stringResource(R.string.blocklists_body))
                    if (state.lists.isNotEmpty()) BunkerCard {
                        Text(stringResource(R.string.blocklists_yours), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        for (list in state.lists) ListRow(list, state, refresh = { if (list.fromFile) pick(list.id) else Blocklists.refresh(context, list.id) },
                            remove = { removing = list.id })
                        if (!options.expert) {
                            LinearProgressIndicator(progress = { (state.rules.toFloat() / Blocklists.MAX_RULES).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(),
                                drawStopIndicator = {})
                            Hint(stringResource(R.string.blocklists_usage, count(state.rules), count(Blocklists.MAX_RULES)))
                        }
                    }
                    BunkerCard {
                        Text(stringResource(R.string.blocklists_add), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        OutlinedTextField(value = address, onValueChange = { address = it; if (state.problem != null) Blocklists.report(null) }, singleLine = true,
                            isError = state.problem != null, label = { Text(stringResource(R.string.blocklists_address)) },
                            placeholder = { Text("https://example.org/list.txt", fontFamily = FontFamily.Monospace, fontSize = 13.sp) },
                            keyboardOptions = addressKeyboard, keyboardActions = KeyboardActions(onDone = { add() }), modifier = Modifier.fillMaxWidth())
                        state.problem?.let { Hint(explain(it), MaterialTheme.colorScheme.error) }
                        if (state.loading == BlocklistState.NEW_LIST) Loading(state.rulesSoFar)
                        else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = address.isNotBlank() && idle, onClick = ::add) { Text(stringResource(R.string.fallback_add)) }
                            OutlinedButton(enabled = idle, onClick = { pick(null) }) { Text(stringResource(R.string.blocklists_file)) }
                        }
                        Hint(stringResource(R.string.blocklists_format))
                    }
                    if (state.lists.any { !it.fromFile }) BunkerCard {
                        Text(stringResource(R.string.blocklists_auto), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (hours in Blocklists.INTERVALS) FilterChip(selected = options.updateHours == hours, onClick = { setOptions(options.copy(updateHours = hours)) },
                                label = { Text(interval(hours)) })
                        }
                        Hint(stringResource(R.string.blocklists_auto_body))
                        if (options.updateHours != Blocklists.NEVER) SwitchRow(stringResource(R.string.blocklists_unmetered), stringResource(R.string.blocklists_unmetered_body),
                            options.unmeteredOnly) { setOptions(options.copy(unmeteredOnly = it)) }
                    }
                    BunkerCard {
                        val needed = options.expert && !(state.withinLimits && settings.domainRules.withinLimits)
                        SwitchRow(stringResource(R.string.expert_title), stringResource(R.string.expert_body, count(Blocklists.MAX_RULES), Blocklists.MAX_LISTS,
                            Blocklists.MAX_MEGABYTES, DomainRules.LIMIT), options.expert) {
                            if (it) confirmExpert = true else if (!needed) setOptions(options.copy(expert = false))
                        }
                        if (needed) Hint(stringResource(R.string.expert_locked), warning())
                    }
                }
            }
        }
    }
    state.lists.firstOrNull { it.id == removing }?.let { list ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(list.name) },
            text = { DialogBody { Text(stringResource(R.string.blocklists_remove_body)) } },
            confirmButton = { TextButton(onClick = { removing = null; Blocklists.remove(list.id) }) { Text(stringResource(R.string.remove)) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmExpert) ExpertDialog(R.string.expert_question, R.string.expert_warning, R.string.expert_confirm, seconds = 10,
        onConfirm = { confirmExpert = false; setOptions(options.copy(expert = true)) }, onDismiss = { confirmExpert = false })
}

@Composable
private fun Loading(rules: Int) {
    LinearProgressIndicator(Modifier.fillMaxWidth())
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.blocklists_loading, count(rules)), Modifier.weight(1f), fontSize = 12.sp)
        TextButton(onClick = Blocklists::cancel) { Text(stringResource(R.string.cancel)) }
    }
}

@Composable
private fun ListRow(list: Blocklist, state: BlocklistState, refresh: () -> Unit, remove: () -> Unit) {
    val context = LocalContext.current
    val loading = state.loading == list.id
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(list.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Hint(list.address?.let(::breakable) ?: stringResource(R.string.blocklists_from_file))
            if (list.rules > 0) Text(stringResource(R.string.blocklists_rules, count(list.rules), DateUtils.formatDateTime(context, list.checked,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_NUMERIC_DATE)), fontSize = 13.sp, lineHeight = 18.sp)
            if (list.skipped > 0) Hint(stringResource(R.string.blocklists_skipped, count(list.skipped)))
            list.problem?.let { Hint(if (list.rules > 0) explain(it) + " " + stringResource(R.string.blocklist_kept) else explain(it), warning()) }
            if (loading) Loading(state.rulesSoFar)
        }
        if (!loading) {
            val idle = state.loading == null
            IconButton(onClick = refresh, enabled = idle) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(if (list.fromFile) R.string.blocklists_replace else R.string.blocklists_refresh) + ": " + list.name)
            }
            IconButton(onClick = remove, enabled = idle) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.remove) + ": " + list.name) }
        }
    }
}
