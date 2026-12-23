package org.dnsbunker.android.vpn

import android.net.Network
import java.math.BigInteger
import java.net.InetAddress
import org.dnsbunker.android.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TunnelPlanTest {
    private val network: Network = ShadowNetwork.newInstance(7)
    private val both = mapOf("test.game" to 10_600, "test.mail" to 10_601)

    private fun profile(wifi: Set<String> = emptySet(), mobile: Set<String> = emptySet(), local: Boolean = true) =
        DnsSettings(appBlocks = AppBlocks(wifi, mobile, local))

    private fun protecting(profile: DnsSettings, accounts: Map<String, Int> = both, locked: Boolean = false, network: Network? = this.network,
        mobileData: Boolean = false, login: String? = null) = TunnelPlan.protecting(profile, accounts, locked, network, mobileData, login)

    @Test fun withoutBlocksOnlyDnsGoesThroughTheTunnel() {
        val plan = protecting(DnsSettings(excludedApps = setOf("test.car")), accounts = emptyMap(), login = "test.login")
        assertEquals(TunnelPlan(excluded = setOf("test.car", "test.login"), bypass = true), plan)
        assertFalse(plan.full)
        assertEquals(emptyList<RoutePlan.Route>(), plan.routes)
        assertEquals(TunnelPlan(), protecting(DnsSettings(allowBypass = false), accounts = emptyMap()))
    }

    @Test fun aBlockElsewhereAlreadyKeepsEverythingInTheTunnel() {
        val onMobile = protecting(profile(wifi = setOf("test.game")), mapOf("test.game" to 10_600), mobileData = true)
        assertTrue(onMobile.full && onMobile.guarded && !onMobile.bypass && !onMobile.intercept)
        assertEquals(emptySet<Int>(), onMobile.blocked)
        assertEquals("the next network could be the Wi-Fi", RoutePlan.unicastRoutes, onMobile.routes)
        val onWifi = protecting(profile(mobile = setOf("test.game")), mapOf("test.game" to 10_600))
        assertTrue(onWifi.guarded)
        assertEquals("printers and TVs answer directly in the Wi-Fi", RoutePlan.publicRoutes, onWifi.routes)
        assertEquals(network, onWifi.network)
    }

    @Test fun everyNetworkHasItsBlockedAccounts() {
        val profile = profile(wifi = setOf("test.game"), mobile = setOf("test.game", "test.mail"))
        assertEquals(setOf(10_600), protecting(profile).blocked)
        assertEquals(setOf(10_600, 10_601), protecting(profile, mobileData = true).blocked)
        val offline = protecting(profile, network = null)
        assertTrue(offline.guarded && offline.blocked.isEmpty() && offline.network == null)
        assertEquals(RoutePlan.publicRoutes, protecting(profile(wifi = setOf("test.game"), local = false)).routes)
    }

    @Test fun lockdownAndInterceptionStayIndependentOfBlocks() {
        val locked = protecting(DnsSettings(), accounts = emptyMap(), locked = true)
        assertTrue(locked.intercept && locked.lockdown && !locked.guarded && !locked.bypass)
        assertEquals(RoutePlan.everything, locked.routes)
        val strict = protecting(DnsSettings(interceptPublicDns = true), accounts = emptyMap())
        assertTrue(strict.intercept && strict.bypass && strict.network == network)
        assertEquals(RoutePlan.publicRoutes, strict.routes)
        val blocked = protecting(profile(wifi = setOf("test.game")).copy(interceptPublicDns = true), locked = true)
        assertTrue(blocked.intercept && blocked.guarded)
        assertEquals(RoutePlan.everything, blocked.routes)
    }

    @Test fun aRestLeavesOnlyBlockedAppsInTheTunnel() {
        val profile = profile(wifi = setOf("test.game"), mobile = setOf("test.game", "test.mail"))
        val plan = TunnelPlan.resting(profile, both, network, mobileData = false)!!
        assertEquals(TunnelPlan(only = setOf("test.game"), blocked = setOf(10_600), local = true), plan)
        assertFalse("it never leads anywhere", plan.full)
        assertEquals(RoutePlan.everything, plan.routes)
        assertEquals(both.keys, TunnelPlan.resting(profile, both, network, mobileData = true)?.only)
        assertEquals("the next network is unknown", both.keys, TunnelPlan.resting(profile, both, null, mobileData = false)?.only)
        assertNull(TunnelPlan.resting(profile(mobile = setOf("test.game")), mapOf("test.game" to 10_600), network, mobileData = false))
        assertNull("Android would put every app into a tunnel without a list", TunnelPlan.resting(profile, emptyMap(), network, mobileData = false))
        assertEquals(RoutePlan.publicRoutes, TunnelPlan.resting(profile(wifi = setOf("test.game"), local = false), both, network, mobileData = false)?.routes)
    }

    @Test fun unicastRoutesCoverTheLocalNetwork() {
        fun covered(ip: String): Int {
            val address = InetAddress.getByName(ip).address
            return RoutePlan.unicastRoutes.count { route ->
                address.size == route.address.address.size && BigInteger(1, address).xor(BigInteger(1, route.address.address)).shiftRight(address.size * 8 - route.prefix).signum() == 0
            }
        }
        for (ip in listOf("0.0.0.1", "10.0.0.1", "127.0.0.1", "172.31.255.255", "192.168.48.255", "192.168.50.0", "198.18.0.1", "223.255.255.255", "::1", "2001:db8::1", "fd00::1", "fe00::1", "fec0::1")) assertEquals(ip, 1, covered(ip))
        for (ip in listOf("192.168.49.0", "192.168.49.255", "224.0.0.1", "239.255.255.250", "255.255.255.255", "fe80::1", "febf::1", "ff02::1")) assertEquals(ip, 0, covered(ip))
        assertTrue(RoutePlan.unicastRoutes.size < 60)
    }
}
