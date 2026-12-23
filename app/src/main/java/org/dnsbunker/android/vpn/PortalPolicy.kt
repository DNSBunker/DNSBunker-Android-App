package org.dnsbunker.android.vpn

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import org.dnsbunker.android.core.DnsSettings
import org.dnsbunker.android.core.FallbackMode

internal object PortalPolicy {
    fun restrict(settings: DnsSettings): DnsSettings = settings.copy(
        exemptSsids = emptySet(),
        allowLocalPlaintext = false,
        allowBypass = false,
        fallbackMode = FallbackMode.KILLSWITCH,
        domainRules = settings.domainRules.copy(server = null)
    )

    fun permit(wifi: Boolean, captive: Boolean, locked: Boolean, enabled: Boolean, expired: Boolean) =
        wifi && captive && !locked && enabled && !expired

    @Suppress("DEPRECATION")
    fun loginPackage(manager: PackageManager): String? {
        if (Build.VERSION.SDK_INT < 23) return null
        return runCatching {
            val intent = Intent(ConnectivityManager.ACTION_CAPTIVE_PORTAL_SIGN_IN)
            val handlers = manager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).mapNotNull { it.activityInfo }
            select(handlers) { manager.getPackagesForUid(it) }
        }.getOrNull()
    }

    internal fun select(handlers: List<android.content.pm.ActivityInfo>, packages: (Int) -> Array<String>?): String? {
        val app = handlers.filter { it.enabled && it.exported }
            .mapNotNull { it.applicationInfo }
            .filter { it.enabled && it.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            .distinctBy { it.packageName }.singleOrNull() ?: return null
        return app.packageName?.takeIf { it.isNotBlank() && packages(app.uid)?.singleOrNull() == it }
    }
}
