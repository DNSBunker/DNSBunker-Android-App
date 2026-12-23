package org.dnsbunker.android.vpn

import android.net.Network
import org.dnsbunker.android.core.AppBlocks
import org.dnsbunker.android.core.DnsSettings
import org.dnsbunker.android.core.RoutePlan

internal data class TunnelPlan(
    val excluded: Set<String> = emptySet(),
    val bypass: Boolean = false,
    val intercept: Boolean = false,
    val lockdown: Boolean = false,
    val guarded: Boolean = false,
    val local: Boolean = false,
    val blocked: Set<Int> = emptySet(),
    val only: Set<String> = emptySet(),
    val network: Network? = null,
) {
    val full: Boolean get() = intercept || guarded

    val routes: List<RoutePlan.Route> get() = when {
        lockdown || only.isNotEmpty() && local -> RoutePlan.everything
        !full && only.isEmpty() -> emptyList()
        local -> RoutePlan.unicastRoutes
        else -> RoutePlan.publicRoutes
    }

    companion object {
        fun protecting(profile: DnsSettings, accounts: Map<String, Int>, locked: Boolean, network: Network?, mobileData: Boolean, login: String? = null): TunnelPlan {
            val blocks = profile.activeAppBlocks
            val guarded = accounts.isNotEmpty()
            val intercept = profile.interceptPublicDns || locked
            return TunnelPlan(
                excluded = profile.tunnelExclusions + setOfNotNull(login),
                bypass = profile.allowBypass && !locked && !guarded,
                intercept = intercept,
                lockdown = locked,
                guarded = guarded,
                local = blocks.local && accounts.keys.any { it in blocks.wifi || mobileData && it in blocks.mobile },
                blocked = if (network == null) emptySet() else accounts.offline(blocks, mobileData).values.toSet(),
                network = network.takeIf { intercept || guarded },
            )
        }

        fun resting(profile: DnsSettings, accounts: Map<String, Int>, network: Network?, mobileData: Boolean): TunnelPlan? {
            val blocks = profile.activeAppBlocks
            val offline = if (network == null) accounts else accounts.offline(blocks, mobileData)
            return if (offline.isEmpty()) null else TunnelPlan(only = offline.keys, blocked = offline.values.toSet(), local = blocks.local)
        }

        private fun Map<String, Int>.offline(blocks: AppBlocks, mobileData: Boolean) = filterKeys { it in blocks.on(mobileData) }
    }
}
