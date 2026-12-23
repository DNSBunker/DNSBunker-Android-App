package org.dnsbunker.android.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

const val ANDROID_AUTO = "com.google.android.projection.gearhead"

private val settingsLock = Any()

internal val companionPackages = setOf(
    ANDROID_AUTO,
    "com.google.android.apps.wear.companion",
    "com.google.android.wearable.app",
    "com.samsung.android.app.watchmanager",
    "com.garmin.android.apps.connectmobile",
    "com.samsung.android.smartmirroring",
    "com.google.android.apps.chromecast.app"
)

data class DnsSettings(
    val proxy: AppProxy? = null,
    val exemptSsids: Set<String> = emptySet(),
    val trustedLocalDnsSsids: Set<String> = emptySet(),
    val splitDnsEnabled: Boolean = true,
    val splitDnsSuffixes: String = "home.arpa",
    val watchdogEnabled: Boolean = true,
    val ednsPaddingEnabled: Boolean = true,
    val allowLocalPlaintext: Boolean = false,
    val interceptPublicDns: Boolean = false,
    val updateCheck: Boolean = true,
    val excludedApps: Set<String> = emptySet(),
    val compatibilityApps: Set<String> = emptySet(),
    val advancedStats: Boolean = false,
    val transportSelection: TransportSelection = TransportSelection(),
    val rememberBlocked: Boolean = false,
    val captiveAuto: Boolean = true,
    val allowBypass: Boolean = true,
    val fallbackMode: FallbackMode = FallbackMode.KILLSWITCH,
    val fallbackServers: List<String> = emptyList(),
    val domainRules: DomainRules = DomainRules(),
    val appBlocks: AppBlocks = AppBlocks(),
    val dnsBooster: Boolean = true,
    val blocklists: BlocklistOptions = BlocklistOptions(),
) {
    val ruleLimit: Int get() = if (blocklists.expert) Int.MAX_VALUE else DomainRules.LIMIT

    val exceptionServer: FallbackServer? get() = domainRules.server?.let(FallbackServer::parse)
        ?.takeIf { proxy == null || it.kind.supportsProxy }

    val exceptionsUseNetwork: Boolean get() = domainRules.server == DomainRules.NETWORK && proxy == null

    val answersExceptions: Boolean get() = exceptionsUseNetwork || exceptionServer != null

    val activeAppBlocks: AppBlocks get() = appBlocks - tunnelExclusions

    val usableFallbackServers: List<FallbackServer> get() = fallbackServers.mapNotNull(FallbackServer::parse)
        .filter { proxy == null || it.kind.supportsProxy }.distinct()

    val effectiveFallbackMode: FallbackMode get() = when {
        fallbackMode == FallbackMode.SYSTEM && proxy != null -> FallbackMode.KILLSWITCH
        fallbackMode == FallbackMode.CUSTOM && usableFallbackServers.isEmpty() -> FallbackMode.KILLSWITCH
        else -> fallbackMode
    }

    internal val proxySpec = proxy?.let { "${it.kind.name}|${it.host}|${it.port}" }

    internal fun forTunnel(): DnsSettings = if (proxy == null) this else copy(
        exemptSsids = emptySet(),
        trustedLocalDnsSsids = emptySet(),
        splitDnsEnabled = false,
        allowLocalPlaintext = false,
        allowBypass = false,
        fallbackMode = effectiveFallbackMode
    )

    val appExclusions: Set<String> get() = excludedApps + compatibilityApps.intersect(companionPackages)
    val tunnelExclusions: Set<String> get() = if (proxy?.kind == AppProxy.Kind.ORBOT) appExclusions + AppProxy.ORBOT_PACKAGE else appExclusions

    fun withExclusions(apps: Set<String>) = copy(
        excludedApps = (apps - compatibilityApps) + excludedApps.intersect(apps),
        compatibilityApps = compatibilityApps.intersect(apps)
    )

    fun withAndroidAuto(enabled: Boolean) = withExclusions(if (enabled) appExclusions + ANDROID_AUTO else appExclusions - ANDROID_AUTO)
}

class UserSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("dnsbunker_preferences", Context.MODE_PRIVATE)
    val value = MutableStateFlow(read())

    fun current(): DnsSettings = synchronized(settingsLock) { read().also { value.value = it } }

    internal fun matchesProxy(profile: DnsSettings): Boolean = prefs.getString("proxy", null) == profile.proxySpec

    fun protectionWanted(): Boolean = prefs.getBoolean("protection_wanted", false)

    fun setProtectionWanted(wanted: Boolean) {
        prefs.edit().putBoolean("protection_wanted", wanted).apply()
    }

    fun pausedUntil(): Long = prefs.getLong("paused_until", 0)
    fun setPausedUntil(time: Long) { prefs.edit().putLong("paused_until", time).apply() }

    fun updateCheckEnabled(): Boolean = prefs.getBoolean("update_check", true)
    fun lastUpdateCheck(): Long = prefs.getLong("update_last_check", 0)
    fun lastUpdateFailure(): Long = prefs.getLong("update_last_failure", 0)
    fun recordUpdateFailure(time: Long) { prefs.edit().putLong("update_last_failure", time).apply() }
    fun updateTag(): String? = prefs.getString("update_tag", null)
    fun updateNotes(): String = prefs.getString("update_notes", null).orEmpty()
    fun recordUpdateCheck(time: Long, tag: String?, notes: String?) {
        prefs.edit().putLong("update_last_check", time)
            .remove("update_last_failure")
            .putString("update_tag", tag)
            .putString("update_notes", notes?.take(16_384))
            .apply()
    }

    fun notifiedUpdate(): String? = prefs.getString("update_notified", null)
    fun setNotifiedUpdate(version: String) { prefs.edit().putString("update_notified", version).apply() }

    fun proxy(): AppProxy? {
        val value = prefs.getString("proxy", null) ?: return null
        val parts = value.split('|')
        val kind = AppProxy.Kind.entries.firstOrNull { it.name == parts.first() } ?: AppProxy.Kind.SOCKS5
        return AppProxy(kind, parts.getOrNull(1).orEmpty(), parts.getOrNull(2)?.toIntOrNull() ?: 0)
    }

    private fun read() = DnsSettings(
        proxy = proxy(),
        exemptSsids = prefs.getStringSet("exempt_ssids", emptySet())?.toSet() ?: emptySet(),
        trustedLocalDnsSsids = prefs.getStringSet("trusted_local_ssids", emptySet())?.toSet() ?: emptySet(),
        splitDnsEnabled = prefs.getBoolean("split_dns", true),
        splitDnsSuffixes = prefs.getString("split_suffixes", "home.arpa") ?: "home.arpa",
        watchdogEnabled = prefs.getBoolean("watchdog", true),
        ednsPaddingEnabled = prefs.getBoolean("padding", true),
        allowLocalPlaintext = prefs.getBoolean("local_plaintext", false),
        interceptPublicDns = prefs.getBoolean("intercept_public_dns",false),
        updateCheck = updateCheckEnabled(),
        advancedStats = prefs.getBoolean("advanced_stats", false),
        compatibilityApps = prefs.getStringSet("compatibility_apps", emptySet()).orEmpty().intersect(companionPackages),
        transportSelection = TransportSelection(
            protocols = prefs.getStringSet("dns_protocols", TransportSelection.ALL_PROTOCOLS).orEmpty().intersect(TransportSelection.ALL_PROTOCOLS),
            identities = prefs.getStringSet("dns_identities", TransportSelection.ALL_IDENTITIES).orEmpty().intersect(TransportSelection.ALL_IDENTITIES)
        ),
        excludedApps = prefs.getStringSet("excluded_apps", emptySet())?.toSet() ?: emptySet(),
        rememberBlocked = prefs.getBoolean("remember_blocked", false),
        captiveAuto = prefs.getBoolean("captive_auto", true),
        allowBypass = prefs.getBoolean("allow_bypass", true),
        fallbackMode = FallbackMode.of(prefs.getString("fallback_mode", null)),
        fallbackServers = prefs.getString("fallback_servers", "").orEmpty().lines().map { it.trim() }
            .filter { FallbackServer.parse(it) != null }.take(FallbackServer.LIMIT),
        domainRules = DomainRules(
            allowed = prefs.getStringSet("allowed_domains", emptySet()).orEmpty().toSet(),
            blocked = prefs.getStringSet("blocked_domains", emptySet()).orEmpty().toSet(),
            server = prefs.getString("exception_server", null)?.takeIf(DomainRules::validServer),
            blockedAlone = prefs.getStringSet("blocked_domains_alone", emptySet()).orEmpty().toSet(),
        ),
        appBlocks = AppBlocks(
            wifi = prefs.getStringSet("blocked_apps_wifi", emptySet()).orEmpty().toSet(),
            mobile = prefs.getStringSet("blocked_apps_mobile", emptySet()).orEmpty().toSet(),
            local = prefs.getBoolean("blocked_apps_local", true),
        ),
        dnsBooster = prefs.getBoolean("dns_booster", true),
        blocklists = BlocklistOptions(
            updateHours = prefs.getInt("blocklist_hours", 12),
            unmeteredOnly = prefs.getBoolean("blocklist_unmetered", true),
            expert = prefs.getBoolean("expert_mode", false),
        ),
    )

    fun update(transform: (DnsSettings) -> DnsSettings) = synchronized(settingsLock) {
        val next = transform(read())
        prefs.edit()
            .putString("proxy", next.proxySpec)
            .putStringSet("exempt_ssids", next.exemptSsids)
            .putStringSet("trusted_local_ssids", next.trustedLocalDnsSsids)
            .putBoolean("split_dns", next.splitDnsEnabled)
            .putString("split_suffixes", next.splitDnsSuffixes)
            .putBoolean("watchdog", next.watchdogEnabled)
            .putBoolean("padding", next.ednsPaddingEnabled)
            .putBoolean("local_plaintext", next.allowLocalPlaintext)
            .putBoolean("intercept_public_dns",next.interceptPublicDns)
            .putBoolean("update_check", next.updateCheck)
            .putStringSet("excluded_apps", next.excludedApps)
            .putStringSet("compatibility_apps", next.compatibilityApps.intersect(companionPackages))
            .putBoolean("advanced_stats", next.advancedStats)
            .putStringSet("dns_protocols", next.transportSelection.protocols)
            .putStringSet("dns_identities", next.transportSelection.identities)
            .putBoolean("remember_blocked", next.rememberBlocked)
            .putBoolean("captive_auto", next.captiveAuto)
            .putBoolean("allow_bypass", next.allowBypass)
            .putString("fallback_mode", next.fallbackMode.key)
            .putString("fallback_servers", next.fallbackServers.joinToString("\n"))
            .putStringSet("allowed_domains", next.domainRules.allowed)
            .putStringSet("blocked_domains", next.domainRules.blocked)
            .putStringSet("blocked_domains_alone", next.domainRules.blockedAlone)
            .putString("exception_server", next.domainRules.server)
            .putStringSet("blocked_apps_wifi", next.appBlocks.wifi)
            .putStringSet("blocked_apps_mobile", next.appBlocks.mobile)
            .putBoolean("blocked_apps_local", next.appBlocks.local)
            .putBoolean("dns_booster", next.dnsBooster)
            .putInt("blocklist_hours", next.blocklists.updateHours)
            .putBoolean("blocklist_unmetered", next.blocklists.unmeteredOnly)
            .putBoolean("expert_mode", next.blocklists.expert)
            .remove("domain_history")
            .apply()
        value.value = next
    }
}
