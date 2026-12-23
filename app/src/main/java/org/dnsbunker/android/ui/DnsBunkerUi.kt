package org.dnsbunker.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Warning
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import org.dnsbunker.android.core.ANDROID_AUTO
import org.dnsbunker.android.core.AppBlocks
import org.dnsbunker.android.core.AppProxy
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.dnsbunker.android.BuildConfig
import org.dnsbunker.android.R
import org.dnsbunker.android.core.AppState
import org.dnsbunker.android.core.BlocklistOptions
import org.dnsbunker.android.core.Blocklists
import org.dnsbunker.android.core.DnsActivity
import org.dnsbunker.android.core.DnsSettings
import org.dnsbunker.android.core.ProtectionStatus
import org.dnsbunker.android.core.RuntimeSnapshot
import org.dnsbunker.android.core.UpdateState
import org.dnsbunker.android.vpn.QueryOwners
import java.text.NumberFormat

private val Navy = Color(0xFF061730)
private val Accent = Color(0xFF1BD7F0)
private val Blue = Color(0xFF075BDC)
private val Amber = Color(0xFFFFC266)
private val AmberDark = Color(0xFF9A5B00)
private val Green = Color(0xFF36D6A0)
private val Muted = Color(0xFFB4C9DF)

const val SOURCE_URL = "https://github.com/DNSBunker/DNSBunker-Android-App"
private const val LICENSE_ID = "GPL-3.0-or-later"

@Composable
fun DnsBunkerTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Accent, onPrimary = Navy, secondary = Accent, onSecondary = Navy, background = Navy, onBackground = Color(0xFFF5F9FF),
        surface = Color(0xFF102749), onSurface = Color(0xFFF5F9FF), surfaceVariant = Color(0xFF193557),
        onSurfaceVariant = Color(0xFFADC3DA), secondaryContainer = Color(0xFF153D62), onSecondaryContainer = Accent,
        surfaceContainerLowest = Color(0xFF081C38), surfaceContainerLow = Color(0xFF0D2242), surfaceContainer = Color(0xFF102749),
        surfaceContainerHigh = Color(0xFF15304F), surfaceContainerHighest = Color(0xFF1C3A5C), outline = Color(0xFF5B7899),
        error = Color(0xFFFF6B6B),
    ) else lightColorScheme(
        primary = Blue, onPrimary = Color.White, secondary = Blue, onSecondary = Color.White, background = Color(0xFFE2EDF7),
        onBackground = Navy, surface = Color(0xFFF3F8FF), onSurface = Navy, surfaceVariant = Color(0xFFE2F0FC),
        onSurfaceVariant = Color(0xFF4B5F74), secondaryContainer = Color(0xFFE2F0FC), onSecondaryContainer = Blue,
        surfaceContainerLowest = Color(0xFFF3F8FF), surfaceContainerLow = Color(0xFFF7FAFE), surfaceContainer = Color(0xFFF0F5FB),
        surfaceContainerHigh = Color(0xFFEAF1F9), surfaceContainerHighest = Color(0xFFDCE7F3), outline = Color(0xFF8397AC),
    )
    val wrap = TextStyle(lineBreak = LineBreak.Paragraph, hyphens = Hyphens.None)
    val base = Typography()
    val typography = Typography(
        displayLarge = base.displayLarge.merge(wrap), displayMedium = base.displayMedium.merge(wrap), displaySmall = base.displaySmall.merge(wrap),
        headlineLarge = base.headlineLarge.merge(wrap), headlineMedium = base.headlineMedium.merge(wrap), headlineSmall = base.headlineSmall.merge(wrap),
        titleLarge = base.titleLarge.merge(wrap), titleMedium = base.titleMedium.merge(wrap), titleSmall = base.titleSmall.merge(wrap),
        bodyLarge = base.bodyLarge.merge(wrap), bodyMedium = base.bodyMedium.merge(wrap), bodySmall = base.bodySmall.merge(wrap),
        labelLarge = base.labelLarge.merge(wrap), labelMedium = base.labelMedium.merge(wrap), labelSmall = base.labelSmall.merge(wrap),
    )
    MaterialTheme(colorScheme = scheme, typography = typography) {
        ProvideTextStyle(LocalTextStyle.current.merge(wrap), content)
    }
}

data class ScreenActions(
    val toggleProtection: () -> Unit,
    val reconnect: () -> Unit,
    val setPadding: (Boolean) -> Unit,
    val setWatchdog: (Boolean) -> Unit,
    val setSplitDns: (Boolean) -> Unit,
    val setRouterDns: (Boolean) -> Unit,
    val setInterception: (Boolean) -> Unit,
    val addExemptWifi: () -> Unit,
    val removeExemptWifi: (String) -> Unit,
    val addTrustedWifi: () -> Unit,
    val removeTrustedWifi: (String) -> Unit,
    val openBatterySettings: () -> Unit,
    val openPrivateDnsSettings: () -> Unit,
    val openCaptivePortal: () -> Unit,
    val openVpnSettings: () -> Unit,
    val openLockdownSettings: () -> Unit,
    val openDateSettings: () -> Unit,
    val openLocationSettings: () -> Unit,
    val allowBackgroundLocation: () -> Unit,
    val setAutoUpdate: (Boolean) -> Unit,
    val checkUpdates: () -> Unit,
    val installUpdate: () -> Unit,
    val runDiagnostics: () -> Unit,
    val pause: (Int) -> Unit,
    val resume: () -> Unit,
    val setCompatibilityApps: (Set<String>) -> Unit,
    val setAdvancedStats: (Boolean) -> Unit,
    val setTransportSelection: (org.dnsbunker.android.core.TransportSelection) -> Unit,
    val setExcludedApps: (Set<String>) -> Unit,
    val setRememberBlocked: (Boolean) -> Unit,
    val setCaptiveAuto: (Boolean) -> Unit,
    val setAndroidAuto: (Boolean) -> Unit,
    val setProxy: (AppProxy?) -> Unit,
    val openOrbot: () -> Unit,
    val setAllowBypass: (Boolean) -> Unit,
    val setFallback: (org.dnsbunker.android.core.FallbackMode, List<String>) -> Unit,
    val testFallback: (List<String>) -> Unit,
    val setDomainRules: (org.dnsbunker.android.core.DomainRules) -> Unit,
    val testExceptionServer: (String) -> Unit,
    val setAppBlocks: (AppBlocks) -> Unit,
    val setDnsBooster: (Boolean) -> Unit,
    val setBlocklistOptions: (BlocklistOptions) -> Unit,
)

private fun RuntimeSnapshot.isOff() = status == ProtectionStatus.OFF || status == ProtectionStatus.ERROR

@Composable
fun DnsBunkerScreen(status: RuntimeSnapshot, preferences: DnsSettings, actions: ScreenActions) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val pagesState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val scrolls = listOf(rememberScrollState(), rememberScrollState(), rememberScrollState())
    val pageScroll = scrolls[tab]
    BackHandler(enabled = tab != 0) { tab = 0 }
    var showVpnDisclosure by rememberSaveable { mutableStateOf(false) }

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) { AppState.advanceActivity(); delay(5000) }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                val pages = listOf(
                    stringResource(R.string.nav_protection) to Icons.Default.Dns,
                    stringResource(R.string.nav_statistics) to Icons.Default.BarChart,
                    stringResource(R.string.nav_settings) to Icons.Default.Settings,
                )
                pages.forEachIndexed { index, (title, icon) ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(title, fontSize = 12.sp) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.secondaryContainer),
                    )
                }
            }
        },
    ) { inset ->
        Column(
            Modifier.fillMaxSize().padding(inset).verticalScroll(pageScroll).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (tab == 0) Wordmark()
            pagesState.SaveableStateProvider(tab) {
                when (tab) {
                0 -> ProtectionPage(status, preferences, actions, onStatistics = { tab = 1 }, onConnect = {
                    when {
                        status.isOff() && status.privateDnsStrict -> actions.openPrivateDnsSettings()
                        status.isOff() -> showVpnDisclosure = true
                        else -> actions.toggleProtection()
                    }
                })
                1 -> StatisticsPage(status, preferences, actions)
                else -> SettingsPage(status, preferences, actions)
                }
            }
        }
    }

    if (showVpnDisclosure) AlertDialog(
        onDismissRequest = { showVpnDisclosure = false },
        title = { Text(stringResource(R.string.vpn_title)) },
        text = { DialogBody { Text(stringResource(R.string.vpn_body)); Spacer(Modifier.height(8.dp)); LegalLinks() } },
        confirmButton = { TextButton(onClick = { showVpnDisclosure = false; actions.toggleProtection() }) { Text(stringResource(R.string.activate_confirm)) } },
        dismissButton = { TextButton(onClick = { showVpnDisclosure = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Wordmark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("DNS", fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, color = MaterialTheme.colorScheme.onBackground)
        Text("Bunker", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp)
    }
}

@Composable
private fun PageTitle(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun BunkerCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(20.dp),
    ) { Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp), content = content) }
}

@Composable
private fun SectionCard(title: String, icon: ImageVector, summary: String, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }
            .padding(horizontal = 15.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                if (!open) Hint(summary)
            }
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
        }
        androidx.compose.animation.AnimatedVisibility(visible = open) {
            Column(Modifier.padding(start = 15.dp, end = 15.dp, bottom = 8.dp)) {
                RowDivider()
                content()
            }
        }
    }
}

@Composable
private fun RowDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.16f))

@Composable
private fun ProtectionPage(status: RuntimeSnapshot, settings: DnsSettings, actions: ScreenActions, onStatistics: () -> Unit, onConnect: () -> Unit) {
    val proxy = settings.proxy
    var showPause by rememberSaveable { mutableStateOf(false) }
    StatusHero(status, onConnect, actions.reconnect, onPause = { showPause = true }, onResume = actions.resume, onPortal = actions.openCaptivePortal)
    if (status.lockdown) BunkerCard {
        Hint(stringResource(R.string.lockdown_warning), warning())
        OutlinedButton(onClick = actions.openLockdownSettings) { Text(stringResource(R.string.pdns_open)) }
    }
    if (proxy != null) BunkerCard {
        Text(stringResource(R.string.proxy_title) + " · " + proxy.label)
        if (proxy.kind == AppProxy.Kind.ORBOT) TextButton(onClick = actions.openOrbot) { Text(stringResource(R.string.orbot_open)) }
    }
    if (showPause) PauseDialog(blocksApps(settings), onPick = { showPause = false; actions.pause(it) }, onDismiss = { showPause = false })

    ServerStatusCard(status)
    if (status.clockWrong) BunkerCard {
        Text(stringResource(R.string.clock_title), fontWeight = FontWeight.Bold, color = warning())
        Text(stringResource(R.string.clock_body), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = actions.openDateSettings) { Text(stringResource(R.string.clock_action)) }
    }
    UpdateCard(status, actions.installUpdate)
    if (status.privateDnsStrict) PrivateDnsWarning(actions.openPrivateDnsSettings)
    if (status.captivePortal && status.status != ProtectionStatus.PORTAL) BunkerCard {
        Text(stringResource(R.string.captive_title), fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.captive_body), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = actions.openCaptivePortal) { Text(stringResource(R.string.open_captive)) }
    }
    if (status.isOff()) {
        if (!status.privateDnsStrict) ExplainerCard()
        return
    }
    val number = NumberFormat.getIntegerInstance()
    Metrics(
        stringResource(R.string.blocked_short) to number.format(status.blocked),
        stringResource(R.string.answered) to number.format(status.queries),
        stringResource(R.string.average_latency) to
            if (status.warmSamples > 0) stringResource(R.string.latency_value, status.warmTotalMillis / status.warmSamples) else "—",
    )
    ActivityChart(status, onStatistics)
    BunkerCard {
        Text(stringResource(R.string.connection_title), fontWeight = FontWeight.Bold, fontSize = 16.sp)
        InfoLine(stringResource(R.string.cache_hits), number.format(status.cacheHits))
        InfoLine(stringResource(R.string.android_internet), stringResource(if (status.androidValidated) R.string.verified else R.string.pending))
        InfoLine(stringResource(R.string.system_dns), stringResource(if (status.primaryVerified) R.string.verified else R.string.pending))
        if (status.interceptPublicDns) Text(stringResource(R.string.strict_active), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun StatusHero(status: RuntimeSnapshot, onConnect: () -> Unit, onReconnect: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onPortal: () -> Unit) {
    val active = status.primaryVerified
    val target = when {
        active -> Green
        status.status == ProtectionStatus.ERROR -> Color(0xFFFF928B)
        status.status == ProtectionStatus.OFF -> Muted
        status.checkingDns || status.status == ProtectionStatus.STARTING -> Accent
        else -> Amber
    }
    val color by animateColorAsState(target, label = "status")
    val fallback = status.usingFallback
    val title = protectionTitle(status)
    val detail = when {
        status.status == ProtectionStatus.ACTIVE && !status.underlayAvailable -> stringResource(R.string.offline_detail)
        status.privateDnsStrict && status.isOff() -> stringResource(R.string.private_dns_title)
        active && status.transport.isNotBlank() && status.transport != "—" -> "dnsbunker.org  ·  ${status.transport}"
        fallback -> status.fallbackServer?.let { stringResource(R.string.fallback_custom_detail, it) }
            ?: stringResource(R.string.fallback_detail)
        status.status == ProtectionStatus.OFF || status.detail.isBlank() -> stringResource(R.string.off_detail)
        else -> status.detail
    }
    val symbol = when {
        active -> Icons.Default.Check
        fallback || status.status == ProtectionStatus.ERROR -> Icons.Default.Warning
        status.status == ProtectionStatus.PAUSED -> Icons.Default.Pause
        status.status == ProtectionStatus.WIFI_EXEMPT || status.status == ProtectionStatus.PORTAL -> Icons.Default.Wifi
        status.status == ProtectionStatus.OFF -> Icons.Default.LockOpen
        status.checkingDns || status.status == ProtectionStatus.STARTING -> Icons.Default.Sync
        else -> Icons.Default.Warning
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF102E46), Color(0xFF0A1B30))))
            .padding(16.dp).animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(46.dp).background(color.copy(alpha = .12f), RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                Icon(symbol, contentDescription = null, tint = color, modifier = Modifier.size(26.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = color, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Text(detail, color = Color(0xFFD2E2F4), fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        if (active || fallback) {
            ActivitySignal(status, color)
            LastDnsActivity(status)
        }
        if (status.status == ProtectionStatus.STARTING || status.checkingDns && (status.status == ProtectionStatus.ACTIVE || status.status == ProtectionStatus.DEGRADED)) {
            androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else if (status.canReconnect) {
            Button(onClick = onReconnect, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(R.string.reconnect_now))
            }
        }
        if (status.isOff()) {
            Button(onClick = onConnect, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Navy), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Icon(Icons.Default.PowerSettingsNew, null, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Text(stringResource(if (status.privateDnsStrict) R.string.private_dns_action else R.string.start), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        } else if (status.status == ProtectionStatus.PORTAL) {
            Button(onClick = onPortal, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Icon(Icons.Default.Wifi, null, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.open_captive), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            TextButton(onClick = onResume, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(stringResource(R.string.portal_end)) }
        } else if (status.status == ProtectionStatus.PAUSED) {
            Button(onClick = onResume, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.resume), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            TextButton(onClick = onConnect, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(stringResource(R.string.stop)) }
        } else {
            val canPause = !status.lockdown && status.status != ProtectionStatus.WIFI_EXEMPT
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stacked = maxWidth < (285 * LocalDensity.current.fontScale).dp
                val stop: @Composable (Modifier) -> Unit = { modifier ->
                    OutlinedButton(onClick = onConnect, modifier = modifier.heightIn(min = 48.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = .36f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                        Icon(Icons.Default.PowerSettingsNew, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.stop), textAlign = TextAlign.Center)
                    }
                }
                val pause: @Composable (Modifier) -> Unit = { modifier ->
                    Button(onClick = onPause, modifier = modifier.heightIn(min = 48.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = .12f), contentColor = Color.White)) {
                        Icon(Icons.Default.Pause, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.pause_action), textAlign = TextAlign.Center)
                    }
                }
                if (!canPause) stop(Modifier.fillMaxWidth())
                else if (stacked) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    pause(Modifier.fillMaxWidth())
                    stop(Modifier.fillMaxWidth())
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pause(Modifier.weight(1f))
                    stop(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun LastDnsActivity(status: RuntimeSnapshot) {
    val context = LocalContext.current
    val time = remember(context) { android.text.format.DateFormat.getTimeFormat(context) }
    val text = when (status.lastActivity) {
        DnsActivity.BLOCKED -> R.string.live_blocked
        DnsActivity.ANSWERED -> R.string.live_answered
        DnsActivity.CACHE -> R.string.live_cache
        DnsActivity.FAILED -> R.string.live_failed
        null -> R.string.live_ready
    }
    val label = if (status.lastActivity == null) stringResource(text)
        else stringResource(text, remember(status.lastActivityMillis / 60000, time) {
            time.format(java.util.Date(status.lastActivityMillis))
        })
    Text(label, color = if (status.lastActivity == DnsActivity.FAILED) Amber else Color(0xFFD2E2F4),
        fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
}

@Composable
private fun ActivitySignal(status: RuntimeSnapshot, color: Color) {
    val progress = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    var lastCount by remember { mutableStateOf(status.queries + status.failures) }
    val count = status.queries + status.failures
    LaunchedEffect(count) {
        val increased = count > lastCount
        lastCount = count
        if (increased && status.lastActivity != null && !progress.isRunning) {
            scope.launch {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(740))
            }
        }
    }
    val tone = when (status.lastActivity) {
        DnsActivity.FAILED -> Amber
        DnsActivity.BLOCKED -> Accent
        else -> color
    }
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        val y = center.y
        val x = progress.value * size.width
        drawLine(Muted.copy(alpha = .25f), Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
        if (progress.value < 1f) {
            val head = Offset(x, y)
            val tail = Offset(x - size.width * .32f, y)
            val ink = tone.copy(alpha = (1f - progress.value).coerceIn(0f, .25f) * 4f)
            drawLine(Brush.linearGradient(listOf(Color.Transparent, ink), tail, head), tail, head, 2.dp.toPx())
            drawCircle(ink, 3.dp.toPx(), head)
        }
    }
}

@Composable
private fun Metrics(vararg items: Pair<String, String>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (maxWidth < (items.size * 110 * scale).dp || items.any { it.second.length > 7 }) {
            BunkerCard {
                items.forEach { (title, value) -> InfoLine(title, value) }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                items.forEach { (title, value) ->
                    Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(18.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(4.dp))
                            Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 15.sp, minLines = 2)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(name: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), fontSize = 13.sp)
        Text(value, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
    }
}

@Composable
private fun CategoryLine(name: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), fontSize = 13.sp)
        Spacer(Modifier.width(12.dp))
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun warning() = if (isSystemInDarkTheme()) Amber else AmberDark

@Composable
internal fun DialogBody(spacing: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(spacing), content = content)

@Composable
internal fun Hint(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, fontSize = 12.sp, lineHeight = 16.sp, color = color)

@Composable
private fun StatisticsPage(status: RuntimeSnapshot, settings: DnsSettings, actions: ScreenActions) {
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    var reset by rememberSaveable { mutableStateOf(false) }
    val number = NumberFormat.getIntegerInstance()
    PageTitle(stringResource(R.string.statistics_title), stringResource(R.string.session_only))
    Impact(status)
    BlockedDomainsCard(settings, status, actions)
    AdvancedStatsCard(settings.advancedStats, actions.setAdvancedStats)
    Metrics(
        stringResource(R.string.failure_count) to number.format(status.failures),
        stringResource(R.string.watchdog) to number.format(status.reconnects),
    )
    BunkerCard {
        Text(stringResource(R.string.connection_title), fontWeight = FontWeight.Bold, fontSize = 16.sp)
        InfoLine(stringResource(R.string.protocol), if (status.primaryVerified) status.transport else "—")
        InfoLine(stringResource(R.string.connect_latency), status.lastSetupMillis?.let { stringResource(R.string.latency_value, it) } ?: "—")
        InfoLine(stringResource(R.string.wall_latency), status.lastLatencyMillis?.let { stringResource(R.string.latency_value, it) } ?: "—")
        InfoLine(stringResource(R.string.cache_hits), number.format(status.cacheHits))
        Hint(stringResource(R.string.latency_explainer))
        if (status.canDiagnose || status.diagnosticsRunning) {
            OutlinedButton(onClick = {
                showDiagnostics = true
                actions.runDiagnostics()
            }, enabled = status.canDiagnose, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (status.diagnosticsRunning) R.string.fallback_test_running else R.string.run_diagnostics))
            }
            if (status.diagnosticsRunning) {
                androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (status.protocolHealth.isNotEmpty()) {
                val paths = status.protocolHealth
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { showDiagnostics = !showDiagnostics }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.diagnostics_summary, paths.count { it.ready }, paths.size),
                        modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Icon(if (showDiagnostics) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                }
                if (showDiagnostics) {
                    Hint(stringResource(R.string.diagnostics_help))
                    Text(stringResource(R.string.warm_latency), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    paths.sortedWith(compareByDescending<org.dnsbunker.android.core.ProtocolHealth> { it.ready }.thenBy { it.name }).forEach { path ->
                        InfoLine(path.name, when {
                            !path.ready -> stringResource(R.string.protocol_failed)
                            path.latencyMillis != null -> stringResource(R.string.latency_value, path.latencyMillis)
                            else -> stringResource(R.string.protocol_ready)
                        })
                    }
                    if (settings.proxy == null) Hint(stringResource(R.string.resilience_info))
                }
            }
        }
    }
    BunkerCard {
        Hint(stringResource(R.string.statistics_body))
        Hint(stringResource(R.string.category_explainer))
    }
    OutlinedButton(onClick = { reset = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.reset_statistics)) }
    if (reset) AlertDialog(
        onDismissRequest = { reset = false },
        title = { Text(stringResource(R.string.reset_title)) },
        text = { DialogBody { Text(stringResource(R.string.reset_body)) } },
        confirmButton = { TextButton(onClick = { AppState.resetStatistics(); reset = false }) { Text(stringResource(R.string.reset_statistics)) } },
        dismissButton = { TextButton(onClick = { reset = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Impact(status: RuntimeSnapshot) {
    val fraction = if (status.queries > 0) (status.blocked.toFloat() / status.queries).coerceIn(0f, 1f) else 0f
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val number = NumberFormat.getIntegerInstance()
    BunkerCard {
        Text(stringResource(R.string.impact_title), fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(78.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    drawArc(track, -90f, 360f, false, style = Stroke(8.dp.toPx(), cap = StrokeCap.Round))
                    if (fraction > 0) drawArc(primary, -90f, 360 * fraction, false, style = Stroke(8.dp.toPx(), cap = StrokeCap.Round))
                }
                Text(NumberFormat.getPercentInstance().format(fraction), fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            }
            Column(Modifier.weight(1f)) {
                Text(number.format(status.blocked), fontSize = 34.sp, lineHeight = 37.sp, fontWeight = FontWeight.ExtraBold, color = primary)
                Text(stringResource(R.string.impact_caption), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (status.blocked > 0) {
            CategoryLine(stringResource(R.string.category_pro), number.format(status.blockedPro))
            CategoryLine(stringResource(R.string.category_tif), number.format(status.blockedTif))
            if (status.blockedOther > 0) CategoryLine(stringResource(R.string.category_other), number.format(status.blockedOther))
        }
        Hint(stringResource(if (status.blocked == 0L) R.string.impact_empty else R.string.impact_explainer))
    }
}

@Composable
private fun ActivityChart(status: RuntimeSnapshot, onStatistics: () -> Unit) {
    val primary = if (isSystemInDarkTheme()) Accent else Blue
    val blocked = warning()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .19f)
    val data = status.recentActivity
    val filtered = status.recentBlocked
    val peak = (data.maxOrNull() ?: 0L).coerceAtLeast(1)
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(480)) }
    val heights = data.map { androidx.compose.animation.core.animateFloatAsState(it.toFloat() / peak, tween(330), label = "queries") }
    val portions = filtered.map { androidx.compose.animation.core.animateFloatAsState(it.toFloat() / peak, tween(330), label = "blocked") }
    val number = NumberFormat.getIntegerInstance()
    BunkerCard(Modifier.clip(RoundedCornerShape(20.dp)).clickable(
        role = Role.Button, onClickLabel = stringResource(R.string.statistics_title), onClick = onStatistics)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.activity_title), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Hint(stringResource(R.string.activity_subtitle))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (data.all { it == 0L }) {
            Hint(stringResource(R.string.activity_empty))
        } else {
            Canvas(Modifier.fillMaxWidth().height(80.dp)) {
                val step = size.width / data.size
                for (line in 0..3) {
                    val y = size.height * line / 3
                    drawLine(muted, Offset(0f, y), Offset(size.width, y), 1f)
                }
                for (index in data.indices) {
                    val scale = size.height * reveal.value
                    val height = (heights[index].value * scale).coerceAtLeast(2.dp.toPx())
                    val segment = (portions[index].value * scale).coerceIn(0f, height)
                    val x = step * (index + .17f)
                    val radius = CornerRadius(2.dp.toPx())
                    drawRoundRect(if (data[index] == 0L) muted else primary, Offset(x, size.height - height),
                        Size(step * .66f, height), radius)
                    if (segment > 0) drawRoundRect(blocked, Offset(x, size.height - segment), Size(step * .66f, segment), radius)
                }
            }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ChartKey(primary, stringResource(R.string.answered), number.format(data.sum()))
                ChartKey(blocked, stringResource(R.string.blocked_short), number.format(filtered.sum()))
            }
        }
    }
}

@Composable
private fun ChartKey(color: Color, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).background(color, RoundedCornerShape(3.dp)))
        Hint("$label · $value")
    }
}

@Composable
private fun protectionTitle(snapshot: RuntimeSnapshot): String {
    if (snapshot.checkingDns && (snapshot.status == ProtectionStatus.ACTIVE || snapshot.status == ProtectionStatus.DEGRADED) && !snapshot.usingFallback) return stringResource(R.string.live_checking)
    if (snapshot.usingFallback) return stringResource(if (snapshot.fallbackServer == null) R.string.fallback_mode_system else R.string.fallback_mode_custom)
    return stringResource(when (snapshot.status) {
        ProtectionStatus.ACTIVE -> if (snapshot.primaryVerified) R.string.status_active else R.string.status_degraded
        ProtectionStatus.OFF -> R.string.status_off
        ProtectionStatus.STARTING -> R.string.status_starting
        ProtectionStatus.WIFI_EXEMPT -> R.string.status_exempt
        ProtectionStatus.PAUSED -> R.string.status_paused
        ProtectionStatus.PORTAL -> R.string.status_portal
        ProtectionStatus.DEGRADED -> R.string.status_degraded
        ProtectionStatus.ERROR -> R.string.status_error
    })
}

@Composable
private fun SettingsPage(status: RuntimeSnapshot, settings: DnsSettings, actions: ScreenActions) {
    var confirmInterception by rememberSaveable { mutableStateOf(false) }
    var confirmWifi by rememberSaveable { mutableStateOf(false) }
    val direct = settings.proxy == null
    val wifiAvailable = direct && !status.lockdown && !status.captivePortal
    val routerAvailable = direct && !status.captivePortal
    val hasWifiRules = (wifiAvailable && settings.exemptSsids.isNotEmpty()) ||
        (routerAvailable && settings.splitDnsEnabled && settings.allowLocalPlaintext && settings.trustedLocalDnsSsids.isNotEmpty())
    val offerBackgroundLocation = hasWifiRules && status.wifiLocationReady && !status.backgroundLocation
    var confirmRouter by rememberSaveable { mutableStateOf(false) }
    var showLocationOffer by rememberSaveable { mutableStateOf(false) }
    var waitingForRule by remember { mutableStateOf(false) }
    LaunchedEffect(hasWifiRules, direct) {
        if (waitingForRule && offerBackgroundLocation) showLocationOffer = true
        waitingForRule = false
        if (!direct) showLocationOffer = false
    }
    var confirmBattery by rememberSaveable { mutableStateOf(false) }
    var showLicenses by rememberSaveable { mutableStateOf(false) }
    var showProxy by rememberSaveable { mutableStateOf(false) }
    var showApps by rememberSaveable { mutableStateOf(false) }
    var showPrivateDns by rememberSaveable { mutableStateOf(false) }
    var showFallback by rememberSaveable { mutableStateOf(false) }
    var showRules by rememberSaveable { mutableStateOf(false) }
    var showBlocks by rememberSaveable { mutableStateOf(false) }
    var showLists by rememberSaveable { mutableStateOf(false) }

    val blocksApps = blocksApps(settings)
    val blocklists by Blocklists.state.collectAsStateWithLifecycle()

    PageTitle(stringResource(R.string.nav_settings))

    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(horizontal = 15.dp)) {
            TransportPicker(settings.transportSelection, settings.proxy != null, actions.setTransportSelection)
            RowDivider()
            ExpandableRow(stringResource(R.string.encrypted_only_title), stringResource(R.string.encrypted_only_body))
            RowDivider()
            LinkRow(stringResource(R.string.proxy_title), settings.proxy?.label ?: stringResource(R.string.proxy_off)) { showProxy = true }
            if (!direct) Hint(stringResource(R.string.proxy_rules_paused), warning())
            RowDivider()
            LinkRow(stringResource(R.string.fallback_title), fallbackSummary(settings), highlight = settings.effectiveFallbackMode == org.dnsbunker.android.core.FallbackMode.SYSTEM) {
                showFallback = true
            }
            RowDivider()
            LinkRow(stringResource(R.string.rules_title), domainRulesSummary(settings.domainRules), highlight = settings.domainRules.allowed.isNotEmpty() &&
                (settings.exceptionsUseNetwork || !settings.answersExceptions && blocklists.lists.isEmpty())) { showRules = true }
            RowDivider()
            LinkRow(stringResource(R.string.blocklists_title), blocklistsSummary(blocklists), highlight = blocklists.lists.any { it.problem != null }) { showLists = true }
        }
    }

    SectionCard(stringResource(R.string.section_protection), Icons.Default.Tune,
        stringResource(R.string.watchdog) + " · " + stringResource(R.string.always_on_title)) {
        if (!status.lockdown) SwitchRow(stringResource(R.string.strict_title), stringResource(R.string.strict_body), settings.interceptPublicDns) {
            if (it) confirmInterception = true else actions.setInterception(false)
        }
        RowDivider()
        SwitchRow(stringResource(R.string.watchdog), stringResource(R.string.watchdog_body), settings.watchdogEnabled, actions.setWatchdog)
        if (android.os.Build.VERSION.SDK_INT >= 23 && !status.lockdown) {
            RowDivider()
            SwitchRow(stringResource(R.string.captive_auto_title), stringResource(R.string.captive_auto_body), settings.captiveAuto, actions.setCaptiveAuto)
        }
        RowDivider()
        if (wifiAvailable) SwitchRow(stringResource(R.string.bypass_title),
            stringResource(R.string.bypass_body) + if (blocksApps) " " + stringResource(R.string.bypass_suspended) else "", settings.allowBypass, actions.setAllowBypass)
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            RowDivider()
            Hint(stringResource(R.string.lockdown_warning), warning())
            LinkRow(stringResource(R.string.always_on_title), stringResource(R.string.always_on_body), onClick = actions.openVpnSettings)
        }
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            RowDivider()
            if (status.batteryExempt) TextRow(stringResource(R.string.battery_title), stringResource(R.string.battery_exempt))
            else LinkRow(stringResource(R.string.battery_title), stringResource(R.string.battery_action)) { confirmBattery = true }
        }
    }

    if (direct) SectionCard(stringResource(R.string.section_wifi), Icons.Default.Wifi,
        when {
            status.lockdown -> stringResource(R.string.wifi_lockdown_paused)
            status.captivePortal -> stringResource(R.string.captive_title)
            settings.exemptSsids.isEmpty() -> stringResource(R.string.no_exceptions)
            else -> stringResource(R.string.wifi_exceptions) + " · " + settings.exemptSsids.size
        }) {
        TextRow(stringResource(R.string.wifi_exceptions), stringResource(R.string.wifi_exceptions_body))
        status.currentWifi?.let { name ->
            val state = protectionTitle(status)
            Hint(stringResource(R.string.current_wifi, name) + " · " + state, MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(6.dp))
        }
        if (wifiAvailable && !status.wifiLocationReady) {
            Hint(stringResource(R.string.wifi_needs_location), warning())
            TextButton(onClick = actions.openLocationSettings) { Text(stringResource(R.string.pdns_open)) }
        }
        if (status.lockdown) { Hint(stringResource(R.string.wifi_lockdown_paused), warning()); Spacer(Modifier.height(6.dp)) }
        if (offerBackgroundLocation) {
            Hint(stringResource(R.string.bg_location_hint))
            TextButton(onClick = actions.allowBackgroundLocation) { Text(stringResource(R.string.bg_location_action)) }
        }
        if (settings.exemptSsids.isEmpty()) Hint(stringResource(R.string.no_exceptions))
        NetworkList(settings.exemptSsids, actions.removeExemptWifi)
        if (wifiAvailable) OutlinedButton(onClick = { confirmWifi = true }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Icon(Icons.Default.Wifi, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.add_exception))
        }
        Hint(stringResource(R.string.wifi_warning), warning())
        Spacer(Modifier.height(8.dp))
    }

    val count = settings.tunnelExclusions.size
    val excluded = if (count == 0) stringResource(R.string.apps_none) else pluralStringResource(R.plurals.apps_excluded, count, count)
    SectionCard(stringResource(R.string.section_apps), Icons.Default.Apps,
        if (blocksApps) excluded + " · " + appBlocksSummary(settings.appBlocks) else excluded) {
        val context = LocalContext.current
        CompatibilityMode(settings.compatibilityApps, status.lockdown, actions.setCompatibilityApps)
        RowDivider()
        if (remember(context) { installed(context, ANDROID_AUTO) } || ANDROID_AUTO in settings.appExclusions) {
            SwitchRow(stringResource(R.string.apps_auto_action), stringResource(R.string.apps_auto_hint),
                ANDROID_AUTO in settings.appExclusions, actions.setAndroidAuto)
            RowDivider()
        }
        LinkRow(stringResource(R.string.apps_title), excluded) { showApps = true }
        if (status.lockdown && count > 0) { Hint(stringResource(R.string.apps_lockdown), warning()); Spacer(Modifier.height(8.dp)) }
        if (QueryOwners.supported) {
            RowDivider()
            LinkRow(stringResource(R.string.app_blocks_title), appBlocksSummary(settings.appBlocks)) { showBlocks = true }
        }
        if (blocksApps) {
            RowDivider()
            SwitchRow(stringResource(R.string.app_blocks_local), stringResource(R.string.app_blocks_local_body), settings.appBlocks.local) {
                actions.setAppBlocks(settings.appBlocks.copy(local = it))
            }
        }
    }

    if (direct) SectionCard(stringResource(R.string.section_local), Icons.Default.Router,
        stringResource(if (status.captivePortal) R.string.captive_title else R.string.local_devices)) {
        TextRow(stringResource(R.string.local_devices), stringResource(R.string.local_devices_body))
        RowDivider()
        if (!routerAvailable) Hint(stringResource(R.string.captive_title), warning())
        else {
            SwitchRow(stringResource(R.string.split_dns), stringResource(R.string.split_dns_body), settings.splitDnsEnabled, actions.setSplitDns)
            if (settings.splitDnsEnabled) {
                Hint(stringResource(R.string.local_suffixes, settings.splitDnsSuffixes))
                if (status.networkDomains.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Hint(stringResource(R.string.network_domains, status.networkDomains.joinToString(", ")), MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(6.dp))
                RowDivider()
                SwitchRow(stringResource(R.string.allow_router_dns), stringResource(R.string.router_dns_body), settings.allowLocalPlaintext) {
                    if (it) confirmRouter = true else actions.setRouterDns(false)
                }
                if (settings.allowLocalPlaintext) {
                    NetworkList(settings.trustedLocalDnsSsids, actions.removeTrustedWifi)
                    OutlinedButton(onClick = { waitingForRule = true; actions.addTrustedWifi() }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Icon(Icons.Default.Wifi, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.trust_wifi))
                    }
                }
            }
        }
        Hint(stringResource(R.string.local_dns_notice), warning())
        Spacer(Modifier.height(8.dp))
    }

    SectionCard(stringResource(R.string.section_advanced), Icons.Default.Settings,
        stringResource(R.string.booster_title) + " · " + stringResource(R.string.padding_title)) {
        SwitchRow(stringResource(R.string.booster_title), stringResource(R.string.booster_body), settings.dnsBooster, actions.setDnsBooster)
        RowDivider()
        SwitchRow(stringResource(R.string.padding_title), stringResource(R.string.padding_body), settings.ednsPaddingEnabled, actions.setPadding)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            RowDivider()
            val ours = status.usesOurPrivateDns()
            LinkRow(stringResource(R.string.private_dns_setting),
                stringResource(when { ours -> R.string.private_dns_ours_title; status.privateDnsStrict -> R.string.private_dns_title; else -> R.string.private_dns_ok }),
                highlight = status.privateDnsStrict) {
                    if (status.privateDnsStrict) actions.openPrivateDnsSettings() else showPrivateDns = true
                }
        }
    }

    SectionCard(stringResource(R.string.update_channel), Icons.Default.Refresh,
        updateText(status) ?: "DNSBunker " + BuildConfig.VERSION_NAME) {
        SwitchRow(stringResource(R.string.update_auto_title), stringResource(R.string.update_auto_body), settings.updateCheck, actions.setAutoUpdate)
        RowDivider()
        LinkRow(stringResource(R.string.update_check_now), updateText(status), onClick = actions.checkUpdates)
    }
    SectionCard(stringResource(R.string.section_about), Icons.Default.Info, "DNSBunker " + BuildConfig.VERSION_NAME) {
        ExpandableRow(stringResource(R.string.about_title), aboutText())
        RowDivider()
        ExpandableRow(stringResource(R.string.protection_scope), stringResource(R.string.scope_notice))
        RowDivider()
        ExpandableRow(stringResource(R.string.tether_title), stringResource(R.string.tether_body))
        RowDivider()
        ExpandableRow(stringResource(R.string.privacy_title), stringResource(R.string.privacy_body))
        RowDivider()
        ExpandableRow(stringResource(R.string.app_privacy_title), stringResource(R.string.app_privacy_body) + "\n\n" + stringResource(R.string.strict_privacy))
        RowDivider()
        val uri = rememberLinkOpener()
        LinkRow(stringResource(R.string.privacy_policy), null) { uri("https://dnsbunker.org/privacy.html") }
        RowDivider()
        LinkRow(stringResource(R.string.terms), null) { uri("https://dnsbunker.org/tos.html") }
        RowDivider()
        LinkRow(stringResource(R.string.source_code), SOURCE_URL.removePrefix("https://")) { uri(SOURCE_URL) }
        RowDivider()
        LinkRow(stringResource(R.string.third_party), null) { showLicenses = true }
        RowDivider()
        TextRow(stringResource(R.string.version_line, BuildConfig.VERSION_NAME, LICENSE_ID), stringResource(R.string.footer))
    }

    UpdateCard(status, actions.installUpdate)

    if (confirmInterception) AlertDialog(
        onDismissRequest = { confirmInterception = false },
        title = { Text(stringResource(R.string.strict_confirm)) },
        text = { DialogBody { Text(stringResource(R.string.strict_body) + "\n\n" + stringResource(R.string.strict_privacy)) } },
        confirmButton = { TextButton(onClick = { confirmInterception = false; actions.setInterception(true) }) { Text(stringResource(R.string.activate_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmInterception = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (showLocationOffer && offerBackgroundLocation) AlertDialog(
        onDismissRequest = { showLocationOffer = false },
        title = { Text(stringResource(R.string.bg_location_title)) },
        text = { DialogBody { Text(stringResource(R.string.bg_location_hint)) } },
        confirmButton = {
            TextButton(onClick = {
                showLocationOffer = false
                actions.allowBackgroundLocation()
            }) { Text(stringResource(R.string.bg_location_action)) }
        },
        dismissButton = {
            TextButton(onClick = { showLocationOffer = false }) { Text(stringResource(R.string.bg_location_later)) }
        },
    )
    if (confirmWifi && wifiAvailable) AlertDialog(
        onDismissRequest = { confirmWifi = false },
        title = { Text(stringResource(R.string.wifi_confirm_title)) },
        text = { DialogBody {
            Text(stringResource(R.string.wifi_confirm_body))
            if (blocksApps) Hint(stringResource(R.string.app_blocks_resting))
        } },
        confirmButton = { TextButton(onClick = { confirmWifi = false; waitingForRule = true; actions.addExemptWifi() }) { Text(stringResource(R.string.confirm_exception)) } },
        dismissButton = { TextButton(onClick = { confirmWifi = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (confirmRouter && routerAvailable && settings.splitDnsEnabled) AlertDialog(
        onDismissRequest = { confirmRouter = false },
        title = { Text(stringResource(R.string.local_confirm_title)) },
        text = { DialogBody { Text(stringResource(R.string.local_confirm_body)) } },
        confirmButton = { TextButton(onClick = { confirmRouter = false; actions.setRouterDns(true) }) { Text(stringResource(R.string.confirm_local)) } },
        dismissButton = { TextButton(onClick = { confirmRouter = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (confirmBattery) AlertDialog(
        onDismissRequest = { confirmBattery = false },
        title = { Text(stringResource(R.string.battery_confirm)) },
        text = { DialogBody { Text(stringResource(R.string.battery_body)) } },
        confirmButton = { TextButton(onClick = { confirmBattery = false; actions.openBatterySettings() }) { Text(stringResource(R.string.activate_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmBattery = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (showLicenses) LicensesDialog { showLicenses = false }
    if (showApps) AppPickerDialog(settings.appExclusions, status.lockdown, settings.proxy?.kind == AppProxy.Kind.ORBOT,
        onDone = { actions.setExcludedApps(it); showApps = false }, onDismiss = { showApps = false })
    if (showBlocks) AppBlocksDialog(settings, onSave = { actions.setAppBlocks(it); showBlocks = false }, onDismiss = { showBlocks = false })
    if (showPrivateDns) PrivateDnsHelperDialog(actions.openPrivateDnsSettings) { showPrivateDns = false }
    if (showProxy) ProxyDialog(settings.proxy, status.updateState.busy, settings.transportSelection.compatible(true, org.dnsbunker.android.core.NativeQuic.available), actions.openOrbot, actions.setProxy) { showProxy = false }
    if (showFallback) FallbackDialog(settings.proxy != null, settings.fallbackMode, settings.fallbackServers, status, actions.testFallback,
        onSave = { mode, servers -> actions.setFallback(mode, servers); showFallback = false }, onDismiss = { showFallback = false })
    if (showRules) DomainRulesDialog(settings, status, actions.testExceptionServer,
        onSave = { actions.setDomainRules(it); showRules = false }, onDismiss = { showRules = false })
    if (showLists) BlocklistsDialog(settings, actions.setBlocklistOptions) { showLists = false }
}

@Composable
private fun updateText(status: RuntimeSnapshot): String? = when (status.updateState) {
    UpdateState.IDLE -> null
    UpdateState.CHECKING -> stringResource(R.string.update_checking)
    UpdateState.LATEST -> stringResource(R.string.update_latest)
    UpdateState.AVAILABLE -> status.updateVersion?.let { stringResource(R.string.update_available, it) }
    UpdateState.DOWNLOADING -> stringResource(R.string.update_downloading)
    UpdateState.INSTALLING -> stringResource(R.string.update_installing)
    UpdateState.NEEDS_PERMISSION -> stringResource(R.string.update_permission)
    UpdateState.FAILED -> stringResource(R.string.update_failed)
}

@Composable
private fun UpdateCard(status: RuntimeSnapshot, install: () -> Unit) {
    val version = status.updateVersion ?: return
    if (status.updateState == UpdateState.LATEST || status.updateState == UpdateState.IDLE) return
    var showNotes by remember(version, status.updateState) { mutableStateOf(false) }
    BunkerCard {
        Text(stringResource(R.string.update_available, version), fontWeight = FontWeight.Bold)
        val busy = status.updateState.busy
        updateText(status)?.takeIf { status.updateState != UpdateState.AVAILABLE }?.let { Hint(it) }
        Button(onClick = { showNotes = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.update_install)) }
    }
    if (showNotes) AlertDialog(
        onDismissRequest = { showNotes = false },
        title = { Text(stringResource(R.string.update_whats_new, version)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(status.updateNotes?.takeIf { it.isNotBlank() } ?: stringResource(R.string.update_no_notes), fontSize = 14.sp, lineHeight = 20.sp)
            }
        },
        confirmButton = { TextButton(onClick = { showNotes = false; install() }) { Text(stringResource(R.string.update_confirm_install)) } },
        dismissButton = { TextButton(onClick = { showNotes = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun SwitchRow(title: String, description: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = value, role = Role.Switch, onValueChange = onChange).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = value, onCheckedChange = null)
    }
}

@Composable
private fun TextRow(title: String, description: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

@Composable
internal fun LinkRow(title: String, description: String?, highlight: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            if (description != null) Text(description, fontSize = 12.sp, lineHeight = 16.sp,
                color = if (highlight) warning() else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ExpandableRow(title: String, body: String) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.padding(vertical = 12.dp).animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) {
            Spacer(Modifier.height(6.dp))
            Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun NetworkList(names: Set<String>, remove: (String) -> Unit) {
    names.sorted().forEach { name ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Wifi, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(name, modifier = Modifier.weight(1f), fontSize = 14.sp)
            TextButton(onClick = { remove(name) }) { Text(stringResource(R.string.remove)) }
        }
    }
}

@Composable
private fun PrivateDnsWarning(open: () -> Unit) {
    BunkerCard {
        Text(stringResource(R.string.private_dns_title), fontWeight = FontWeight.Bold, color = warning())
        Text(stringResource(R.string.private_dns_body), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = open) { Text(stringResource(R.string.private_dns_action)) }
    }
}

@Composable
internal fun rememberLinkOpener(): (String) -> Unit {
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    val missing = stringResource(R.string.browser_missing)
    return remember(uri, context, missing) {
        { url: String ->
            try { uri.openUri(url) } catch (_: Exception) {
                android.widget.Toast.makeText(context, missing, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}

@Composable
private fun LegalLinks() {
    val open = rememberLinkOpener()
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        TextButton(onClick = { open("https://dnsbunker.org/privacy.html") }) { Text(stringResource(R.string.privacy_policy), fontSize = 12.sp) }
        TextButton(onClick = { open("https://dnsbunker.org/tos.html") }) { Text(stringResource(R.string.terms), fontSize = 12.sp) }
    }
}

@Composable
private fun LicensesDialog(close: () -> Unit) {
    val context = LocalContext.current
    val text = remember {
        runCatching { context.assets.open("NOTICE.md").bufferedReader().use { it.readText() } }.getOrDefault("")
            .lines().filterNot { it.startsWith("# ") }.joinToString("\n").trim()
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.third_party)) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("DNSBunker · $LICENSE_ID", fontWeight = FontWeight.SemiBold)
                Text(text, fontSize = 13.sp, lineHeight = 18.sp)
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.close)) } },
    )
}
