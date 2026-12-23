package org.dnsbunker.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.Lock
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import org.dnsbunker.android.core.ANDROID_AUTO
import org.dnsbunker.android.core.AppProxy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.dnsbunker.android.R
import org.dnsbunker.android.core.BlockedEntry
import org.dnsbunker.android.core.BlockedLog
import org.dnsbunker.android.core.DnsEndpoint
import org.dnsbunker.android.core.DnsWire
import org.dnsbunker.android.core.FallbackMode
import org.dnsbunker.android.core.FallbackPreset
import org.dnsbunker.android.core.FallbackServer
import org.dnsbunker.android.core.ProtectionStatus
import org.dnsbunker.android.core.ProxyCheck
import org.dnsbunker.android.core.RuntimeSnapshot
import org.dnsbunker.android.core.ServerStatus
import org.dnsbunker.android.vpn.QueryOwners

@Composable
internal fun fallbackSummary(settings: org.dnsbunker.android.core.DnsSettings): String = when (settings.effectiveFallbackMode) {
    FallbackMode.KILLSWITCH -> stringResource(R.string.fallback_mode_killswitch)
    FallbackMode.SYSTEM -> stringResource(R.string.fallback_mode_system)
    FallbackMode.CUSTOM -> stringResource(R.string.fallback_mode_custom_count, settings.usableFallbackServers.size)
}

@Composable
internal fun FallbackDialog(proxied: Boolean, mode: FallbackMode, servers: List<String>, status: RuntimeSnapshot, test: (List<String>) -> Unit,
    onSave: (FallbackMode, List<String>) -> Unit, onDismiss: () -> Unit) {
    var chosen by rememberSaveable(proxied, mode) { mutableStateOf(if (proxied && mode == FallbackMode.SYSTEM) FallbackMode.KILLSWITCH else mode) }
    var list by rememberSaveable { mutableStateOf(servers) }
    ResetServerTests(proxied, status)
    var input by rememberSaveable { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    val usable = remember(list, proxied) {
        list.filter { spec -> FallbackServer.parse(spec)?.let { !proxied || it.kind.supportsProxy } == true }
    }
    val canSave = chosen != FallbackMode.CUSTOM || usable.isNotEmpty() || input.isNotBlank()
    fun addPending(): Boolean {
        if (input.isBlank()) return true
        val parsed = FallbackServer.parse(input) ?: run { invalid = true; return false }
        if (proxied && !parsed.kind.supportsProxy) {
            invalid = true
            return false
        }
        if (parsed.spec !in list && list.size < FallbackServer.LIMIT) list = list + parsed.spec
        input = ""
        return true
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.fallback_title)) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    Triple(FallbackMode.KILLSWITCH, R.string.fallback_mode_killswitch, if (proxied) R.string.proxy_killswitch_body else R.string.fallback_mode_killswitch_body),
                    Triple(FallbackMode.SYSTEM, R.string.fallback_mode_system, R.string.fallback_mode_system_body),
                    Triple(FallbackMode.CUSTOM, R.string.fallback_mode_custom, R.string.fallback_mode_custom_body),
                ).filterNot { proxied && it.first == FallbackMode.SYSTEM }.forEach { (value, title, body) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = chosen == value, role = Role.RadioButton) { chosen = value }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RadioButton(selected = chosen == value, onClick = null)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(title), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(stringResource(body), fontSize = 12.sp, lineHeight = 16.sp,
                                color = if (value == FallbackMode.SYSTEM) warning() else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (chosen != FallbackMode.KILLSWITCH) {
                    Hint(stringResource(R.string.fallback_responsibility), warning())
                }
                if (chosen == FallbackMode.CUSTOM) {
                    Text(stringResource(R.string.fallback_presets), fontWeight = FontWeight.SemiBold)
                    for (preset in FallbackPreset.entries) {
                        val checked = preset.spec in list
                        val enabled = checked || list.size < FallbackServer.LIMIT && (input.isBlank() || list.size + 1 < FallbackServer.LIMIT)
                        Row(
                            Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Checkbox) {
                                list = preset.toggle(list)
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked, onCheckedChange = null, enabled = enabled)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(preset.provider, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                Text(preset.host, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (list.isNotEmpty()) Text(stringResource(R.string.fallback_order), fontWeight = FontWeight.SemiBold)
                    for (server in list) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                if (server !in usable)
                                    Hint(stringResource(R.string.proxy_fallback_skipped), warning())
                                Text(breakable(server), fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                                    style = LocalTextStyle.current.copy(hyphens = androidx.compose.ui.text.style.Hyphens.None,
                                        lineBreak = androidx.compose.ui.text.style.LineBreak.Simple))
                                if (server in usable) ServerTestResult(server, status)
                            }
                            androidx.compose.material3.IconButton(onClick = { list = list - server }) {
                                Icon(androidx.compose.material.icons.Icons.Default.Delete, contentDescription = stringResource(R.string.remove),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (usable.isNotEmpty()) ServerTestButton(status) { test(usable) }
                    if (list.size < FallbackServer.LIMIT) {
                        OutlinedTextField(value = input, onValueChange = { input = it.trim(); invalid = false }, singleLine = true,
                            isError = invalid, label = { Text(stringResource(R.string.fallback_add_label)) },
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { addPending() }),
                            placeholder = { Text("tls://dns.example", fontFamily = FontFamily.Monospace) }, modifier = Modifier.fillMaxWidth())
                        if (invalid) Hint(stringResource(if (proxied) R.string.proxy_fallback_formats else R.string.fallback_invalid), MaterialTheme.colorScheme.error)
                        TextButton(enabled = input.isNotBlank(), onClick = { addPending() }) { Text(stringResource(R.string.fallback_add)) }
                    }
                    if (proxied) {
                        if (!invalid) Hint(stringResource(R.string.proxy_fallback_formats))
                    } else {
                        Hint(stringResource(R.string.fallback_formats))
                        Hint(stringResource(R.string.fallback_bootstrap_hint))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (chosen != FallbackMode.CUSTOM) onSave(chosen, list)
                else if (addPending() && list.isNotEmpty()) onSave(chosen, list)
            }, enabled = canSave) { Text(stringResource(R.string.fallback_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun ResetServerTests(proxied: Boolean, status: RuntimeSnapshot) =
    androidx.compose.runtime.LaunchedEffect(proxied, status.captivePortal, status.underlayAvailable) {
        org.dnsbunker.android.core.AppState.update { if (it.fallbackTesting) it else it.copy(fallbackTests = emptyMap()) }
    }

@Composable
internal fun ServerTestResult(server: String, status: RuntimeSnapshot) {
    if (!status.underlayAvailable || status.captivePortal || !status.fallbackTests.containsKey(server)) return
    val result = status.fallbackTests[server]
    Text(if (result != null) stringResource(R.string.fallback_test_ok, result.first, result.second) else stringResource(R.string.fallback_test_failed),
        fontSize = 12.sp, color = if (result != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
}

@Composable
internal fun ServerTestButton(status: RuntimeSnapshot, test: () -> Unit) {
    val running = status.underlayAvailable && !status.captivePortal &&
        (status.status == ProtectionStatus.ACTIVE || status.status == ProtectionStatus.DEGRADED)
    OutlinedButton(onClick = test, enabled = running && status.canDiagnose && !status.fallbackTesting) {
        Text(stringResource(if (status.fallbackTesting) R.string.fallback_test_running else R.string.fallback_test))
    }
    if (!running) Hint(stringResource(if (status.captivePortal) R.string.captive_title else R.string.fallback_test_needs_protection))
}

internal fun breakable(address: String): String =
    address.replace(Regex("(?<=[^/:])/"), "\u200B/").replace("://", "://\u200B")

const val LISTSEEK_URL = "https://hagezi-mirror.dnsbunker.org/listseek.php?q="

internal fun copyText(context: Context, text: String, confirmation: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("DNSBunker", text))
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, confirmation, Toast.LENGTH_SHORT).show()
}

internal fun RuntimeSnapshot.usesOurPrivateDns() = privateDnsStrict && privateDnsHost?.trimEnd('.') == DnsEndpoint.HOST

@Composable
internal fun ExplainerCard() {
    BunkerCard {
        Text(stringResource(R.string.about_title), fontWeight = FontWeight.Bold, fontSize = 16.sp)
        BenefitRow(Icons.Default.Block, R.string.about_ads_title, R.string.about_ads_body)
        BenefitRow(Icons.Default.GppGood, R.string.about_threats_title, R.string.about_threats_body)
        BenefitRow(Icons.Default.Lock, R.string.about_privacy_title, R.string.about_privacy_body)
        Hint(stringResource(R.string.about_how))
    }
}

@Composable
private fun BenefitRow(icon: ImageVector, title: Int, body: Int) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(stringResource(body), fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun aboutText(): String = listOf(
    stringResource(R.string.about_ads_title) + ": " + stringResource(R.string.about_ads_body),
    stringResource(R.string.about_threats_title) + ": " + stringResource(R.string.about_threats_body),
    stringResource(R.string.about_privacy_title) + ": " + stringResource(R.string.about_privacy_body),
    stringResource(R.string.about_how),
).joinToString("\n\n")

@Composable
internal fun PauseDialog(blocksApps: Boolean, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pause_title)) },
        text = {
            DialogBody(8.dp) {
                Text(stringResource(R.string.pause_body), fontSize = 14.sp, lineHeight = 20.sp)
                if (blocksApps) Hint(stringResource(R.string.app_blocks_resting))
                Spacer(Modifier.size(4.dp))
                listOf(5 to R.string.pause_5, 15 to R.string.pause_15, 60 to R.string.pause_60).forEach { (minutes, label) ->
                    OutlinedButton(onClick = { onPick(minutes) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(label)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun ServerStatusCard(status: RuntimeSnapshot) {
    if (status.status != ProtectionStatus.DEGRADED || status.captivePortal || status.checkingDns) return
    val (title, body) = when (status.serverStatus) {
        ServerStatus.NO_INTERNET -> R.string.server_no_internet_title to R.string.server_no_internet_body
        ServerStatus.UNREACHABLE -> R.string.server_unreachable_title to R.string.server_unreachable_body
        ServerStatus.DNS_FAILING -> R.string.server_dns_title to R.string.server_dns_body
        else -> return
    }
    BunkerCard {
        Text(stringResource(title), fontWeight = FontWeight.Bold, color = warning())
        Text(stringResource(body), fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        status.serverMessage?.let { message ->
            Text(stringResource(R.string.server_message_label), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(message, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
internal fun PrivateDnsOursCard(running: Boolean) {
    BunkerCard {
        Text(stringResource(R.string.private_dns_ours_title), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(if (running) R.string.private_dns_ours_on else R.string.private_dns_ours_off),
            fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PrivateDnsHelperDialog(openSettings: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val copied = stringResource(R.string.pdns_copied)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pdns_title)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.pdns_body), fontSize = 14.sp, lineHeight = 20.sp)
                Text(stringResource(R.string.pdns_steps), fontSize = 14.sp, lineHeight = 20.sp)
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                        .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(DnsEndpoint.HOST, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { copyText(context, DnsEndpoint.HOST, copied) }) { Text(stringResource(R.string.copy)) }
                }
                Text(stringResource(R.string.pdns_tradeoff), fontSize = 12.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onDismiss(); openSettings() }) { Text(stringResource(R.string.pdns_open)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
internal fun BlockedDomainsCard(settings: org.dnsbunker.android.core.DnsSettings, status: RuntimeSnapshot, actions: ScreenActions) {
    val enabled = settings.rememberBlocked
    val entries by BlockedLog.entries.collectAsStateWithLifecycle()
    var selected by remember(enabled, entries.isEmpty()) { mutableStateOf<BlockedEntry?>(null) }
    var allowing by rememberSaveable { mutableStateOf<String?>(null) }
    var blocking by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val timeFormat = remember(context) { android.text.format.DateFormat.getTimeFormat(context) }
    BunkerCard {
        Text(stringResource(R.string.blocked_list_title), fontWeight = FontWeight.Bold, fontSize = 16.sp)
        SwitchRow(stringResource(R.string.blocked_list_switch), stringResource(R.string.blocked_list_body), enabled, actions.setRememberBlocked)
        if (enabled && entries.isEmpty()) Hint(stringResource(R.string.blocked_list_empty))
        if (enabled && entries.isNotEmpty()) {
            var query by rememberSaveable { mutableStateOf("") }
            var category by rememberSaveable { mutableStateOf<DnsWire.BlockCategory?>(null) }
            val matches = remember(entries, query, category) { filterBlocked(entries, query, category) }
            val apps = remember(entries) { blockedApps(entries) }
            if (apps.isNotEmpty()) {
                Text(stringResource(R.string.blocked_by_app), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                BlockedAppsList(apps, openDomain = { selected = it }, blockApp = { pkg: String -> blocking = pkg }.takeIf { QueryOwners.supported })
                Text(stringResource(R.string.blocked_by_domain), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = category == null, onClick = { category = null }, label = { Text(stringResource(R.string.filter_all)) })
                for (item in DnsWire.BlockCategory.entries) {
                    if (item == DnsWire.BlockCategory.NONE || item != category && entries.none { it.category == item }) continue
                    FilterChip(selected = category == item, onClick = { category = if (category == item) null else item },
                        label = { Text(categoryLabel(item)) })
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.blocked_search)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (matches.isEmpty()) Hint(stringResource(R.string.blocked_no_matches))
            ShortList(matches, 20, query, category) { entry ->
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { selected = entry }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(entry.domain, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (entry.apps.isNotEmpty()) Text(entry.apps.keys.joinToString { it.name }, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(categoryLabel(entry.category), stringResource(R.string.blocked_count, entry.count),
                                timeFormat.format(java.util.Date(entry.lastSeen))).joinToString(" · "),
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    entries.firstOrNull { it.domain == selected?.domain && it.appBlocked == selected?.appBlocked }?.let { entry ->
        BlockedDomainDialog(entry, settings, actions.setDomainRules, editRules = { allowing = entry.domain; selected = null },
            editApps = { blocking = it; selected = null }) { selected = null }
    }
    allowing?.let { domain ->
        DomainRulesDialog(settings, status, actions.testExceptionServer, onSave = { actions.setDomainRules(it); allowing = null },
            onDismiss = { allowing = null }, allow = domain.takeIf { settings.domainRules.find(it)?.allows != true })
    }
    blocking?.let { pkg ->
        AppBlocksDialog(settings, onSave = { actions.setAppBlocks(it); blocking = null }, onDismiss = { blocking = null }, search = pkg)
    }
}

@Composable
private fun categoryLabel(category: DnsWire.BlockCategory): String = when (category) {
    DnsWire.BlockCategory.PRO -> "HaGeZi Pro"
    DnsWire.BlockCategory.TIF -> "HaGeZi TIF"
    DnsWire.BlockCategory.OWN -> stringResource(R.string.category_own)
    DnsWire.BlockCategory.APP -> stringResource(R.string.category_app)
    DnsWire.BlockCategory.LIST -> stringResource(R.string.category_list)
    else -> stringResource(R.string.category_short_other)
}

internal fun filterBlocked(entries: List<BlockedEntry>, query: String, category: DnsWire.BlockCategory?): List<BlockedEntry> {
    val term = query.trim().trimEnd('.')
    if (category == null && term.isEmpty()) return entries
    return entries.filter { entry ->
        (category == null || entry.category == category) &&
            (entry.domain.contains(term, ignoreCase = true) || entry.apps.keys.any { it.name.contains(term, ignoreCase = true) })
    }
}

internal data class AppItem(val pkg: String, val label: String, val system: Boolean) {
    @Composable
    fun described(text: String) = if (system) stringResource(R.string.apps_system_tag) + " · " + text else text
}

internal fun filterApps(apps: List<AppItem>, query: String, marked: Set<String>, onlyMarked: Boolean): List<AppItem> {
    val term = query.trim()
    return apps.filter { app ->
        (!onlyMarked || app.pkg in marked) &&
            (term.isEmpty() || app.label.contains(term, true) || app.pkg.contains(term, true))
    }
}

@Suppress("DEPRECATION")
private fun loadApps(context: Context, selected: Set<String>, system: Boolean): List<AppItem> {
    val pm = context.packageManager
    fun isSystem(pkg: String) = runCatching { pm.getApplicationInfo(pkg, 0).flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0 }.getOrDefault(false)
    val launchable = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).mapNotNull { info ->
        val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
        if (pkg == context.packageName) null else AppItem(pkg, info.loadLabel(pm).toString(), isSystem(pkg))
    }.distinctBy { it.pkg }
    val launchableIds = launchable.mapTo(HashSet()) { it.pkg }
    val hidden = pm.getInstalledPackages(android.content.pm.PackageManager.GET_PERMISSIONS)
        .filter { info ->
            info.packageName != context.packageName && info.packageName !in launchableIds &&
                info.requestedPermissions?.contains(android.Manifest.permission.INTERNET) == true && (system || !isSystem(info.packageName))
        }
        .map { info -> AppItem(info.packageName, info.applicationInfo?.loadLabel(pm)?.toString() ?: info.packageName, isSystem(info.packageName)) }
    val found = launchable + hidden
    val known = found.mapTo(HashSet()) { it.pkg }
    val others = (if (installed(context, ANDROID_AUTO)) selected + ANDROID_AUTO else selected).filter { pkg -> pkg !in known }.map { pkg ->
        AppItem(pkg, runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg), isSystem(pkg))
    }
    return found + others
}

internal fun installed(context: Context, pkg: String) = runCatching { context.packageManager.getApplicationInfo(pkg, 0); true }.getOrDefault(false)

internal val packagesSaver = androidx.compose.runtime.saveable.listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() })

@Composable
internal fun AppPickerDialog(selected: Set<String>, lockdown: Boolean, orbot: Boolean, onDone: (Set<String>) -> Unit, onDismiss: () -> Unit) {
    var chosen by rememberSaveable(stateSaver = packagesSaver) { mutableStateOf(selected) }
    val automatic = if (orbot) setOf(AppProxy.ORBOT_PACKAGE) else emptySet()
    AppListDialog(
        title = R.string.apps_title, filter = R.string.filter_excluded, saved = selected, marked = chosen - automatic,
        onDone = { onDone(chosen) }, onDismiss = onDismiss, offer = { it.pkg !in automatic },
        hints = {
            Hint(stringResource(R.string.apps_explainer))
            if (lockdown) Hint(stringResource(R.string.apps_lockdown), warning())
            if (orbot) Hint(stringResource(R.string.orbot_help))
        },
    ) { app -> AppRow(app, app.pkg in chosen) { on -> chosen = if (on) chosen + app.pkg else chosen - app.pkg } }
}

@Composable
internal fun AppListDialog(title: Int, filter: Int, saved: Set<String>, marked: Set<String>, onDone: () -> Unit, onDismiss: () -> Unit,
    search: String = "", offer: (AppItem) -> Boolean, hints: @Composable () -> Unit, row: @Composable (AppItem) -> Unit) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf(search) }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var onlyMarked by rememberSaveable { mutableStateOf(false) }
    val apps by produceState<List<AppItem>?>(null, showSystem) {
        val included = marked + saved + listOf(search).filter { it.isNotEmpty() }
        value = null
        value = withContext(Dispatchers.IO) {
            loadApps(context, included, showSystem).filter(offer).sortedWith(compareBy<AppItem>({ it.pkg !in saved }, { it.label.lowercase() }))
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).align(Alignment.CenterVertically))
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    Button(onClick = onDone) { Text(stringResource(R.string.apps_done)) }
                }
                val list = apps
                val filtered = remember(list, query, marked, onlyMarked) { list?.let { filterApps(it, query, marked, onlyMarked) } }
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            hints()
                            Row(
                                Modifier.fillMaxWidth().toggleable(value = showSystem, role = Role.Switch, onValueChange = { showSystem = it }),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(stringResource(R.string.apps_show_system), fontSize = 14.sp, modifier = Modifier.weight(1f))
                                androidx.compose.material3.Switch(checked = showSystem, onCheckedChange = null)
                            }
                            OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                                label = { Text(stringResource(R.string.apps_search)) }, modifier = Modifier.fillMaxWidth())
                            FilterChip(selected = onlyMarked, onClick = { onlyMarked = !onlyMarked }, label = { Text(stringResource(filter, marked.size)) })
                            if (filtered == null) Hint(stringResource(R.string.apps_loading))
                            else if (filtered.isEmpty()) Hint(stringResource(R.string.apps_none_found))
                        }
                    }
                    items(filtered.orEmpty(), key = { it.pkg }) { row(it) }
                }
            }
        }
    }
}

@Composable
internal fun AppIcon(pkg: String?) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, pkg) {
        value = pkg?.let {
            withContext(Dispatchers.IO) { runCatching { context.packageManager.getApplicationIcon(it).toBitmap(96, 96).asImageBitmap() }.getOrNull() }
        }
    }
    Box(Modifier.size(36.dp)) {
        icon?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
        if (pkg == null) Icon(Icons.Default.Android, null, Modifier.fillMaxSize(), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AppRow(app: AppItem, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app.pkg)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(app.label, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(app.described(app.pkg), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Checkbox(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun ProxyTestButton(proxy: AppProxy) {
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ProxyCheck.Result?>(null) }
    OutlinedButton(enabled = !running, onClick = {
        if (!running) {
            running = true
            result = null
            scope.launch {
                try {
                    result = ProxyCheck.run(proxy)
                } finally {
                    running = false
                }
            }
        }
    }) {
        Text(stringResource(if (running) R.string.proxy_test_running else R.string.proxy_test))
    }
    result?.let { outcome ->
        val message = when (outcome) {
            ProxyCheck.Result.VERIFIED -> R.string.proxy_test_ok
            ProxyCheck.Result.UNREACHABLE -> R.string.proxy_test_unreachable
            ProxyCheck.Result.TUNNEL -> R.string.proxy_test_tunnel
            ProxyCheck.Result.TIMEOUT -> R.string.proxy_test_timeout
            ProxyCheck.Result.TLS -> R.string.proxy_test_tls
            ProxyCheck.Result.DNS -> R.string.proxy_test_dns
        }
        Hint(stringResource(message), if (outcome == ProxyCheck.Result.VERIFIED) MaterialTheme.colorScheme.primary else warning())
    }
}

@Composable
internal fun ProxyDialog(current: AppProxy?, busy: Boolean, compatible: Boolean, openOrbot: () -> Unit, save: (AppProxy?) -> Unit, dismiss: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf(current?.kind) }
    var socksHost by rememberSaveable { mutableStateOf(current?.takeIf { it.kind == AppProxy.Kind.SOCKS5 }?.host ?: "127.0.0.1") }
    var httpHost by rememberSaveable { mutableStateOf(current?.takeIf { it.kind == AppProxy.Kind.HTTP }?.host ?: "127.0.0.1") }
    var socksPort by rememberSaveable { mutableStateOf(current?.takeIf { it.kind == AppProxy.Kind.SOCKS5 }?.port?.toString() ?: "1080") }
    var httpPort by rememberSaveable { mutableStateOf(current?.takeIf { it.kind == AppProxy.Kind.HTTP }?.port?.toString() ?: "8080") }
    var orbotPort by rememberSaveable { mutableStateOf(current?.takeIf { it.kind == AppProxy.Kind.ORBOT }?.port?.toString() ?: "9050") }
    val address = when (kind) {
        AppProxy.Kind.ORBOT -> "127.0.0.1"
        AppProxy.Kind.HTTP -> httpHost
        else -> socksHost
    }
    val port = when (kind) {
        AppProxy.Kind.ORBOT -> orbotPort
        AppProxy.Kind.HTTP -> httpPort
        else -> socksPort
    }
    val candidate = kind?.let { selected ->
        port.toIntOrNull()?.takeIf { AppProxy.valid(address, it) }?.let { AppProxy(selected, address, it) }
    }
    val context = LocalContext.current
    val orbotInstalled = remember(context) { installed(context, AppProxy.ORBOT_PACKAGE) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.proxy_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(null, AppProxy.Kind.ORBOT, AppProxy.Kind.SOCKS5, AppProxy.Kind.HTTP).forEach { option ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(kind == option, role = Role.RadioButton) {
                        kind = option
                    }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = kind == option, onClick = null)
                        Spacer(Modifier.width(10.dp))
                        Text(when (option) {
                            null -> stringResource(R.string.proxy_off)
                            AppProxy.Kind.ORBOT -> "Orbot · Tor"
                            AppProxy.Kind.SOCKS5 -> "SOCKS5"
                            AppProxy.Kind.HTTP -> "HTTP CONNECT"
                        })
                    }
                }
                if (kind != null) {
                    if (kind == AppProxy.Kind.ORBOT) {
                        Hint(stringResource(R.string.orbot_help))
                        TextButton(onClick = openOrbot) {
                            Text(stringResource(if (orbotInstalled) R.string.orbot_open else R.string.orbot_get))
                        }
                    }
                    if (kind != AppProxy.Kind.ORBOT) {
                        OutlinedTextField(value = address, onValueChange = {
                            if (kind == AppProxy.Kind.HTTP) httpHost = it.trim() else socksHost = it.trim()
                        }, label = { Text("IPv4") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next))
                    }
                    OutlinedTextField(value = port, onValueChange = {
                        when (kind) {
                            AppProxy.Kind.ORBOT -> orbotPort = it.trim()
                            AppProxy.Kind.HTTP -> httpPort = it.trim()
                            else -> socksPort = it.trim()
                        }
                    }, label = { Text(stringResource(R.string.proxy_port)) }, singleLine = true,
                        prefix = if (kind == AppProxy.Kind.ORBOT) ({ Text("127.0.0.1:") }) else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done))
                    if (!compatible) Hint(stringResource(R.string.transport_picker_proxy_blocked), warning())
                    if (candidate == null) Hint(stringResource(R.string.proxy_invalid), warning())
                    else if (compatible) key(candidate, port) {
                        ProxyTestButton(candidate)
                    }
                    Hint(stringResource(R.string.proxy_scope), warning())
                }
                if (busy) Hint(stringResource(R.string.proxy_busy))
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && (kind == null || candidate != null && compatible), onClick = {
                save(candidate)
                dismiss()
            }) { Text(stringResource(R.string.fallback_save)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
internal fun CompatibilityMode(active: Set<String>, lockdown: Boolean, save: (Set<String>) -> Unit) {
    var preview by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val enabled = active.isNotEmpty()
    val title = stringResource(R.string.compatibility_title)
    SwitchRow(title, stringResource(R.string.compatibility_body), enabled) {
        if (it) preview = true else save(emptySet())
    }
    if (!preview && !enabled) return
    val labels by produceState<Map<String, String>?>(null, active, preview) {
        value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            org.dnsbunker.android.core.companionPackages.mapNotNull { pkg ->
                runCatching {
                    val info = pm.getApplicationInfo(pkg, 0)
                    if (!info.enabled || pm.getPackagesForUid(info.uid)?.singleOrNull() != pkg) return@runCatching null
                    pkg to pm.getApplicationLabel(info).toString()
                }.getOrNull()
            }.toMap()
        }
    }
    if (enabled) {
        Hint(active.sorted().joinToString(" · ") { labels?.get(it) ?: it }, warning())
    }
    if (preview) AlertDialog(
        onDismissRequest = { preview = false },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val apps = labels
                when {
                    apps == null -> Hint(stringResource(R.string.apps_loading))
                    apps.isEmpty() -> Hint(stringResource(R.string.compatibility_empty))
                    else -> {
                        Hint(stringResource(R.string.compatibility_consent), warning())
                        if (lockdown) Hint(stringResource(R.string.apps_lockdown), warning())
                        for ((pkg, label) in apps) {
                            Text(label, fontWeight = FontWeight.SemiBold)
                            Hint(pkg)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !labels.isNullOrEmpty() && !lockdown, onClick = {
                save(labels.orEmpty().keys.toSet())
                preview = false
            }) { Text(stringResource(R.string.apps_done)) }
        },
        dismissButton = { TextButton(onClick = { preview = false }) { Text(stringResource(R.string.cancel)) } }
    )
}
