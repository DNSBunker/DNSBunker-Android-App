package org.dnsbunker.android.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

const val ANDROID_AUTO = "com.google.android.projection.gearhead"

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
    val rememberBlocked: Boolean = false,
    val captiveAuto: Boolean = true,
    val allowBypass: Boolean = true,
    val fallbackMode: FallbackMode = FallbackMode.KILLSWITCH,
    val fallbackServers: List<String> = emptyList(),
) {
    fun withAndroidAuto(enabled: Boolean) = copy(excludedApps = if (enabled) excludedApps + ANDROID_AUTO else excludedApps - ANDROID_AUTO)
    val tunnelExclusions: Set<String> get() = if (proxy?.kind == AppProxy.Kind.ORBOT) excludedApps + AppProxy.ORBOT_PACKAGE else excludedApps
}

class UserSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("dnsbunker_preferences", Context.MODE_PRIVATE)
    val value = MutableStateFlow(read())

    fun current(): DnsSettings = read().also { value.value = it }

    fun protectionWanted(): Boolean = prefs.getBoolean("protection_wanted", false)

    fun setProtectionWanted(wanted: Boolean) {
        prefs.edit().putBoolean("protection_wanted", wanted).apply()
    }

    fun pausedUntil(): Long = prefs.getLong("paused_until", 0)
    fun setPausedUntil(time: Long) { prefs.edit().putLong("paused_until", time).apply() }

    fun updateCheckEnabled(): Boolean = prefs.getBoolean("update_check", true)
    fun lastUpdateCheck(): Long = prefs.getLong("update_last_check", 0)
    fun setLastUpdateCheck(time: Long) { prefs.edit().putLong("update_last_check", time).apply() }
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
        excludedApps = prefs.getStringSet("excluded_apps", emptySet())?.toSet() ?: emptySet(),
        rememberBlocked = prefs.getBoolean("remember_blocked", false),
        captiveAuto = prefs.getBoolean("captive_auto", true),
        allowBypass = prefs.getBoolean("allow_bypass", true),
        fallbackMode = FallbackMode.of(prefs.getString("fallback_mode", null)),
        fallbackServers = prefs.getString("fallback_servers", "").orEmpty().lines().map { it.trim() }
            .filter { FallbackServer.parse(it) != null }.take(FallbackServer.LIMIT),
    )

    fun update(transform: (DnsSettings) -> DnsSettings) {
        val next = transform(value.value)
        prefs.edit()
            .putString("proxy", next.proxy?.let { "${it.kind.name}|${it.host}|${it.port}" })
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
            .putBoolean("remember_blocked", next.rememberBlocked)
            .putBoolean("captive_auto", next.captiveAuto)
            .putBoolean("allow_bypass", next.allowBypass)
            .putString("fallback_mode", next.fallbackMode.key)
            .putString("fallback_servers", next.fallbackServers.joinToString("\n"))
            .remove("domain_history")
            .apply()
        value.value = next
    }
}
