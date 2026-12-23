package org.dnsbunker.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.dnsbunker.android.R
import org.dnsbunker.android.core.BlockedEntry
import org.dnsbunker.android.core.Blocklists
import org.dnsbunker.android.core.DnsSettings
import org.dnsbunker.android.core.DnsWire
import org.dnsbunker.android.core.DomainRules
import org.dnsbunker.android.core.FallbackServer
import org.dnsbunker.android.core.OpenServer
import org.dnsbunker.android.core.RuntimeSnapshot
import java.net.URLEncoder

internal val addressKeyboard = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done)

@Composable
internal fun domainRulesSummary(rules: DomainRules): String =
    if (rules.allowed.isEmpty() && rules.blocks == 0) stringResource(R.string.rules_none)
    else stringResource(R.string.rules_summary, rules.blocks, rules.allowed.size)

@Composable
internal fun BlockedDomainDialog(entry: BlockedEntry, settings: DnsSettings, save: (DomainRules) -> Unit, editRules: () -> Unit,
    editApps: (String) -> Unit, dismiss: () -> Unit) {
    val context = LocalContext.current
    val open = rememberLinkOpener()
    val copied = stringResource(R.string.blocked_copied)
    val rules = settings.domainRules
    val rule = if (entry.appBlocked) null else rules.find(entry.domain)
    val listed = !entry.appBlocked && entry.category == DnsWire.BlockCategory.LIST
    val filtered = !entry.appBlocked && !listed && entry.category != DnsWire.BlockCategory.OWN
    val lists = remember(entry.domain, listed) { if (listed) Blocklists.blockedBy(entry.domain) else emptyList() }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(entry.domain, maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (entry.apps.isNotEmpty())
                    Text(stringResource(R.string.blocked_apps, entry.apps.keys.joinToString(limit = 10, truncated = "…") { it.name }), fontSize = 14.sp, lineHeight = 20.sp)
                if (entry.appBlocked) {
                    Text(stringResource(R.string.blocked_by_app_rule), fontSize = 14.sp, lineHeight = 20.sp)
                    OutlinedButton(onClick = { editApps(entry.apps.keys.singleOrNull()?.pkg.orEmpty()) }) { Text(stringResource(R.string.app_blocks_title)) }
                }
                if (listed) Text(stringResource(R.string.blocked_by_list, lists.joinToString { it.name }.ifEmpty { stringResource(R.string.category_list) }),
                    fontSize = 14.sp, lineHeight = 20.sp)
                if (filtered) Text(stringResource(R.string.blocked_report_body, entry.domain), fontSize = 14.sp, lineHeight = 20.sp)
                if (rule != null) {
                    Text(stringResource(if (rule.allows) R.string.rule_allowed else R.string.rule_blocked, rule.domain), fontSize = 14.sp, lineHeight = 20.sp)
                    if (rule.allows && filtered && !settings.answersExceptions) {
                        Hint(stringResource(R.string.rules_server_missing), warning())
                        OutlinedButton(onClick = editRules) { Text(stringResource(R.string.rules_title)) }
                    }
                    OutlinedButton(onClick = { save(rules.remove(rule.domain)); if (!filtered && !listed) dismiss() }) { Text(stringResource(R.string.rule_remove)) }
                } else if (filtered || listed) OutlinedButton(onClick = {
                    if (filtered && !settings.answersExceptions || rules.allowed.size >= settings.ruleLimit) editRules() else save(rules.allow(entry.domain))
                }) { Text(stringResource(R.string.rules_allow)) }
            }
        },
        confirmButton = {
            if (filtered) TextButton(onClick = { dismiss(); open(LISTSEEK_URL + URLEncoder.encode(entry.domain, "UTF-8")) }) {
                Text(stringResource(R.string.blocked_report))
            }
        },
        dismissButton = { TextButton(onClick = { copyText(context, entry.domain, copied); dismiss() }) { Text(stringResource(R.string.copy)) } },
    )
}

@Composable
internal fun DomainRulesDialog(settings: DnsSettings, status: RuntimeSnapshot, test: (String) -> Unit, onSave: (DomainRules) -> Unit,
    onDismiss: () -> Unit, allow: String? = null) {
    val stored = settings.domainRules
    val proxied = settings.proxy != null
    val initial = if (allow == null) stored else stored.allow(allow)
    var allowed by rememberSaveable { mutableStateOf(initial.allowed.sorted()) }
    var blocked by rememberSaveable { mutableStateOf(initial.blocked.sorted()) }
    var alone by rememberSaveable { mutableStateOf(initial.blockedAlone.sorted()) }
    var domain by rememberSaveable { mutableStateOf("") }
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    val storedServer = stored.server?.takeIf { it != DomainRules.NETWORK }.orEmpty()
    var server by rememberSaveable { mutableStateOf(storedServer) }
    var own by rememberSaveable { mutableStateOf(storedServer.isNotEmpty() && OpenServer.entries.none { it.spec == storedServer }) }
    var network by rememberSaveable { mutableStateOf(stored.server == DomainRules.NETWORK) }
    var domainError by remember { mutableStateOf<Int?>(null) }
    var serverInvalid by remember { mutableStateOf(false) }
    val parsed = remember(server) { FallbackServer.parse(server) }
    val usable = parsed?.takeIf { !proxied || it.kind.supportsProxy }
    ResetServerTests(proxied, status)

    fun typed(): String? = DomainRules.normalize(domain).also { if (it == null) domainError = R.string.rules_domain_invalid }

    fun add(change: DomainRules.() -> DomainRules) {
        val next = DomainRules(allowed.toSet(), blocked.toSet(), blockedAlone = alone.toSet()).change()
        if (maxOf(next.allowed.size, next.blocks) > settings.ruleLimit) { domainError = R.string.rules_full; return }
        allowed = next.allowed.sorted()
        blocked = next.blocked.sorted()
        alone = next.blockedAlone.sorted()
        domain = ""
        domainError = null
    }

    fun choose(address: String = "", typed: Boolean = false, asksNetwork: Boolean = false) {
        server = address
        own = typed
        network = asksNetwork
        serverInvalid = false
    }

    fun save() {
        val unchanged = server == storedServer && network == (stored.server == DomainRules.NETWORK)
        val asksNetwork = network && !proxied
        when {
            domain.isNotBlank() -> domainError = R.string.rules_choose
            maxOf(allowed.size, blocked.size + alone.size) > settings.ruleLimit -> domainError = R.string.rules_full
            !asksNetwork && server.isNotBlank() && usable == null && !unchanged -> serverInvalid = true
            else -> onSave(DomainRules(allowed.toSet(), blocked.toSet(),
                if (unchanged) stored.server else if (asksNetwork) DomainRules.NETWORK else usable?.spec, alone.toSet()))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rules_title)) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Hint(stringResource(R.string.rules_body))
                OutlinedTextField(value = domain, onValueChange = { domain = it; domainError = null }, singleLine = true, isError = domainError != null,
                    label = { Text(stringResource(R.string.rules_domain)) }, placeholder = { Text("example.org") },
                    keyboardOptions = addressKeyboard, modifier = Modifier.fillMaxWidth())
                domainError?.let { Hint(stringResource(it, DomainRules.LIMIT), MaterialTheme.colorScheme.error) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = domain.isNotBlank(), onClick = { asking = typed() }) { Text(stringResource(R.string.rules_block)) }
                    OutlinedButton(enabled = domain.isNotBlank(), onClick = { typed()?.let { name -> add { allow(name) } } }) { Text(stringResource(R.string.rules_allow)) }
                }
                RuleList(R.string.rules_blocked, (blocked + alone).sorted(), alone) { blocked = blocked - it; alone = alone - it }
                RuleList(R.string.rules_allowed, allowed) { allowed = allowed - it }
                Text(stringResource(R.string.rules_server), fontWeight = FontWeight.SemiBold)
                Hint(stringResource(R.string.rules_server_body))
                for (option in OpenServer.entries) {
                    val chosen = !network && !own && server == option.spec
                    ServerOption(chosen, option.provider, option.host) { choose(if (chosen) "" else option.spec) }
                }
                ServerOption(own, stringResource(R.string.rules_server_own), stringResource(R.string.rules_server_own_body)) { choose(typed = !own) }
                if (own) OutlinedTextField(value = server, onValueChange = { server = it.trim(); serverInvalid = false }, singleLine = true, isError = serverInvalid,
                    label = { Text(stringResource(R.string.fallback_add_label)) },
                    placeholder = { Text("https://dns.example/dns-query", fontFamily = FontFamily.Monospace, fontSize = 13.sp) },
                    keyboardOptions = addressKeyboard, modifier = Modifier.fillMaxWidth())
                if (!proxied) ServerOption(network, stringResource(R.string.fallback_mode_system), stringResource(R.string.rules_server_network_body), warning()) {
                    choose(asksNetwork = !network)
                }
                when {
                    serverInvalid -> Hint(stringResource(if (proxied) R.string.proxy_fallback_formats else R.string.fallback_invalid), MaterialTheme.colorScheme.error)
                    parsed != null && usable == null -> Hint(stringResource(R.string.proxy_fallback_skipped), warning())
                    server.isBlank() && (!network || proxied) && allowed.isNotEmpty() -> Hint(stringResource(R.string.rules_server_missing), warning())
                }
                Hint(stringResource(R.string.rules_server_operator))
                if (usable != null) {
                    ServerTestResult(usable.spec, status)
                    ServerTestButton(status) { test(usable.spec) }
                }
            }
        },
        confirmButton = { TextButton(onClick = ::save) { Text(stringResource(R.string.fallback_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
    asking?.let { name ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(stringResource(R.string.rules_subdomains)) },
            text = { DialogBody { Text(stringResource(R.string.rules_subdomains_body, name)) } },
            confirmButton = { TextButton(onClick = { asking = null; add { block(name) } }) { Text(stringResource(R.string.rules_subdomains_yes)) } },
            dismissButton = { TextButton(onClick = { asking = null; add { block(name, subdomains = false) } }) { Text(stringResource(R.string.rules_subdomains_no)) } },
        )
    }
}

@Composable
private fun ServerOption(chosen: Boolean, name: String, detail: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().selectable(selected = chosen, role = Role.RadioButton, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = chosen, onClick = null)
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(name, fontWeight = FontWeight.Medium, fontSize = 14.sp)
            Hint(detail, color)
        }
    }

@Composable
private fun RuleList(title: Int, domains: List<String>, alone: List<String> = emptyList(), remove: (String) -> Unit) {
    if (domains.isEmpty()) return
    Text(stringResource(title), fontWeight = FontWeight.SemiBold)
    for (domain in domains) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(domain, fontSize = 14.sp)
            if (domain in alone) Hint(stringResource(R.string.rules_alone))
        }
        IconButton(onClick = { remove(domain) }) {
            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.rule_remove) + ": " + domain, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
