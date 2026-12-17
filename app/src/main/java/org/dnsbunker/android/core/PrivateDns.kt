package org.dnsbunker.android.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.provider.Settings

object PrivateDns {
    fun conflicts(mode: String?, active: Boolean, hostname: String?) =
        mode == "hostname" || (mode != "off" && (active || !hostname.isNullOrBlank()))

    fun lockdownSetting(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < 24) return false
        return runCatching {
            val owner = Settings.Secure.getString(context.contentResolver, "always_on_vpn_app") ?: return null
            owner == context.packageName && Settings.Secure.getInt(context.contentResolver, "always_on_vpn_lockdown", 0) == 1
        }.getOrNull()
    }

    fun active(context: Context, network: Network? = null): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        val mode = runCatching { Settings.Global.getString(context.contentResolver, "private_dns_mode") }.getOrNull()
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val link = runCatching { manager.getLinkProperties(network ?: manager.activeNetwork) }.getOrNull()
        return conflicts(mode, link?.isPrivateDnsActive == true, link?.privateDnsServerName)
    }
}
