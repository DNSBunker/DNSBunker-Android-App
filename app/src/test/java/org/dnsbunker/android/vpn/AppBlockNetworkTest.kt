package org.dnsbunker.android.vpn

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.dnsbunker.android.core.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowWifiInfo

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [RefusingVpnShadow::class, PhoneVpnBuilderShadow::class, SocketOwnersShadow::class, FullTunnelShadow::class, NativeLibraryShadow::class])
class AppBlockNetworkTest {
    private val controller = Robolectric.buildService(DnsVpnService::class.java)
    private val service = controller.get()
    private val settings by lazy { UserSettings(service) }
    private val networks by lazy { shadowOf(service.getSystemService(ConnectivityManager::class.java)) }
    private val query = DnsWire.addressQuery("news.example", 1)

    private fun <T> field(name: String): T {
        @Suppress("UNCHECKED_CAST")
        return DnsVpnService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service) as T
    }

    private val plan get() = field<TunnelPlan>("plan")
    private val phone get() = TestPhone.opened.last()
    private val stack get() = FullTunnelShadow.running.values.single()

    private fun install(pkg: String, uid: Int) {
        val app = ApplicationInfo().apply { packageName = pkg; this.uid = uid }
        shadowOf(service.packageManager).installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = app })
    }

    private fun connect(id: Int, transport: Int, ssid: String? = null, captive: Boolean = false): Network {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).run {
            addTransportType(transport)
            addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            addCapability(if (captive) NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL else NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            if (ssid != null) setTransportInfo(ShadowWifiInfo.newInstance().also { shadowOf(it).setSSID(ssid) })
        }
        return ShadowNetwork.newInstance(id).also {
            networks.addNetwork(it, null)
            networks.setNetworkCapabilities(it, capabilities)
        }
    }

    private fun wifi(ssid: String? = null) = connect(55, NetworkCapabilities.TRANSPORT_WIFI, ssid)
    private fun mobile() = connect(56, NetworkCapabilities.TRANSPORT_CELLULAR)

    private fun command(action: String) { service.onStartCommand(Intent().setAction(action), 0, 1) }

    private fun await(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!condition()) {
            assertTrue("$what: $plan ${AppState.snapshot.value.status} ${AppState.snapshot.value.detail}", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    private fun block(wifi: Set<String> = emptySet(), mobile: Set<String> = emptySet(), local: Boolean = true) =
        settings.update { it.copy(appBlocks = AppBlocks(wifi, mobile, local)) }

    private fun expect(vararg blocked: Int, action: String = DnsVpnService.ACTION_REFRESH) {
        command(action)
        await("blocked: ${blocked.toList()}") { plan.blocked == blocked.toSet() && plan.guarded && FullTunnelShadow.running.size == 1 && !phone.closed }
    }

    private fun protect(vararg blocked: Int) = expect(*blocked, action = DnsVpnService.ACTION_START)

    @Before fun start() {
        TestPhone.opened.clear()
        FullTunnelShadow.running.clear()
        shadowOf(RuntimeEnvironment.getApplication() as Application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(service.getSystemService(LocationManager::class.java)).setLocationEnabled(true)
        controller.create()
        install("test.game", 10_600)
        install("test.mail", 10_601)
    }

    @After fun stop() {
        val job = field<Job>("job")
        controller.destroy()
        runBlocking { withTimeout(5_000) { job.join() } }
        val left = FullTunnelShadow.running.size + TestPhone.opened.count { !it.closed }
        TestPhone.opened.forEach(TestPhone::close)
        TestPhone.opened.clear()
        DnsCache.clear()
        BlockedLog.enabled = false
        AppState.resetStatistics()
        assertEquals("nothing keeps running", 0, left)
    }

    @Test fun aBlockedAppReachesNothing() {
        block(wifi = setOf("test.game"))
        wifi()
        protect(10_600)
        assertTrue("connections are checked", stack.guarded)
        assertFalse("other DNS servers stay reachable for the other apps", stack.intercept)
        for (udp in listOf(true, false)) for (target in listOf("203.0.113.5", "192.168.1.5", "2001:db8::5", "9.9.9.9")) {
            assertEquals(target, NativeFullTunnel.BLOCKED, stack.check(600, target, udp))
            assertEquals(target, NativeFullTunnel.ALLOWED, stack.check(601, target, udp))
            assertEquals("nobody knows whose it is", NativeFullTunnel.UNKNOWN, stack.check(SocketOwnersShadow.GONE, target, udp))
        }
        assertEquals("its ads run under an account of their own", NativeFullTunnel.BLOCKED, stack.check(10_600))
        for (udp in listOf(true, false)) assertEquals(3, DnsWire.responseCode(stack.ask(query, 600, udp)!!))
        assertEquals(2, DnsWire.responseCode(stack.ask(query, SocketOwnersShadow.GONE)!!))
        for (address in listOf("203.0.113.5", "192.168.1.5", "10.0.0.5", "172.16.0.5", "100.64.0.5", "169.254.0.5", "2001:db8::5", "fd00::5"))
            assertTrue(address, phone.carries(address))
        for (address in listOf("224.0.0.251", "ff02::fb", "fe80::1", "192.168.49.1"))
            assertFalse("discovery of devices would break for everyone: $address", phone.carries(address))
        assertFalse("apps may not choose a way past the tunnel", phone.bypass)
    }

    @Test fun everyNetworkAppliesItsOwnListWithoutAGap() {
        block(wifi = setOf("test.game"), mobile = setOf("test.game", "test.mail"))
        val wifi = wifi()
        protect(10_600)
        networks.removeNetwork(wifi)
        mobile()
        expect(10_600, 10_601)
        settings.update { it.copy(excludedApps = setOf("test.mail")) }
        expect(10_600)
        assertEquals(setOf("test.mail"), phone.excluded)
        install("test.game", 10_700)
        expect(10_700)
        assertTrue("every tunnel replaced an open one", TestPhone.opened.drop(1).all { it.seamless })
        block()
        command(DnsVpnService.ACTION_REFRESH)
        await("the standard mode is back") { !plan.guarded && FullTunnelShadow.running.isEmpty() && !phone.closed }
        assertTrue(phone.bypass)
        assertFalse(phone.carries("203.0.113.5"))
        assertTrue("DNS stays inside", phone.carries("198.18.0.1") && phone.carries("fd77:db4b::1"))
    }

    @Test fun theTunnelStandsBeforeTheAppIsBlocked() {
        block(wifi = setOf("test.game"))
        val mobile = mobile()
        protect()
        assertTrue("the next network could be the Wi-Fi", phone.carries("203.0.113.5") && phone.carries("192.168.1.5"))
        assertFalse("nobody is blocked here, so nobody is checked", stack.guarded)
        val before = stack
        networks.removeNetwork(mobile)
        command(DnsVpnService.ACTION_REFRESH)
        await("offline") { plan.network == null && FullTunnelShadow.running.size == 1 && stack !== before }
        assertTrue(plan.guarded)
        assertFalse("without a network nothing leaves", NativeFullTunnel.protectSocket(stack.token, 0))
        wifi()
        expect(10_600)
        assertEquals(NativeFullTunnel.BLOCKED, stack.check(600))
        assertTrue(TestPhone.opened.drop(1).all { it.seamless })
    }

    @Test fun theLocalNetworkCanStayReachable() {
        block(wifi = setOf("test.game"), local = false)
        wifi()
        protect(10_600)
        assertTrue(phone.carries("203.0.113.5"))
        assertFalse(phone.carries("192.168.1.5"))
        command(DnsVpnService.ACTION_PAUSE)
        await("pause") { plan.only.isNotEmpty() }
        assertTrue(phone.carries("203.0.113.5"))
        assertFalse(phone.carries("192.168.1.5"))
    }

    @Test fun aPauseKeepsBlockedAppsOffline() = runBlocking {
        block(wifi = setOf("test.game"))
        wifi()
        protect(10_600)
        command(DnsVpnService.ACTION_PAUSE)
        await("only the blocked app is left") { plan.only == setOf("test.game") && FullTunnelShadow.running.isEmpty() && !phone.closed }
        await("the app says so") { AppState.snapshot.value.status == ProtectionStatus.PAUSED }
        assertEquals(setOf("test.game"), phone.allowed)
        assertEquals(emptySet<String>(), phone.excluded)
        assertTrue(phone.seamless && !phone.bypass)
        for (address in listOf("203.0.113.5", "192.168.1.5", "224.0.0.251", "2001:db8::5", "fe80::1", "ff02::fb")) assertTrue(address, phone.carries(address))
        for (version in listOf(4, 6)) assertEquals(3, DnsWire.responseCode(phone.ask(query, version, 2_000)!!))
        command(DnsVpnService.ACTION_RESUME)
        await("the pause is over") { plan.guarded && FullTunnelShadow.running.size == 1 }
        assertEquals(NativeFullTunnel.BLOCKED, stack.check(600))

        block(mobile = setOf("test.game"))
        command(DnsVpnService.ACTION_PAUSE)
        await("nobody is blocked here, so there is no tunnel") { TestPhone.opened.all { it.closed } }
        assertEquals(TunnelPlan(), plan)
        await("the app says so") { AppState.snapshot.value.status == ProtectionStatus.PAUSED }
    }

    @Test fun exemptWifiKeepsBlockedAppsOffline() = runBlocking {
        settings.update { it.copy(exemptSsids = setOf("Home")) }
        block(wifi = setOf("test.game", "test.gone"))
        val wifi = wifi("Home")
        command(DnsVpnService.ACTION_START)
        await("the exempt Wi-Fi") { AppState.snapshot.value.status == ProtectionStatus.WIFI_EXEMPT && plan.only.isNotEmpty() }
        assertEquals("an app that is not installed cannot be in a tunnel", setOf("test.game"), phone.allowed)
        assertEquals(3, DnsWire.responseCode(phone.ask(query, 4, 2_000)!!))
        block(wifi = setOf("test.gone"))
        command(DnsVpnService.ACTION_REFRESH)
        await("no installed app is blocked, and an empty list would catch all apps") { TestPhone.opened.all { it.closed } }
        block(wifi = setOf("test.game"))
        networks.removeNetwork(wifi)
        mobile()
        command(DnsVpnService.ACTION_REFRESH)
        await("the protection is back") { plan.guarded && plan.blocked.isEmpty() && FullTunnelShadow.running.size == 1 }
    }

    @Test fun aBlockedAppMayNotSignInToAWifiEither() {
        val login = ComponentName("test.login", "test.login.Main")
        val app = ApplicationInfo().apply { packageName = login.packageName; uid = 10_602; flags = ApplicationInfo.FLAG_SYSTEM }
        shadowOf(service.packageManager).run {
            installPackage(PackageInfo().apply { packageName = login.packageName; applicationInfo = app })
            addOrUpdateActivity(ActivityInfo().apply { packageName = login.packageName; name = login.className; applicationInfo = app; exported = true })
            addIntentFilterForActivity(login, IntentFilter(ConnectivityManager.ACTION_CAPTIVE_PORTAL_SIGN_IN).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        }
        assertEquals("test.login", PortalPolicy.loginPackage(service.packageManager))
        block(wifi = setOf("test.login"))
        connect(57, NetworkCapabilities.TRANSPORT_WIFI, captive = true)
        protect(10_602)
        assertEquals(emptySet<String>(), phone.excluded)
        assertEquals(NativeFullTunnel.BLOCKED, stack.check(602))
        assertNotEquals(ProtectionStatus.PORTAL, AppState.snapshot.value.status)
        block(mobile = setOf("test.login"))
        command(DnsVpnService.ACTION_REFRESH)
        await("the sign-in is allowed again") { AppState.snapshot.value.status == ProtectionStatus.PORTAL && phone.excluded == setOf("test.login") }
        assertTrue(plan.guarded && plan.blocked.isEmpty())
    }

    @Test fun publicDnsIsOnlyInterceptedOnRequest() {
        block(wifi = setOf("test.game"))
        settings.update { it.copy(interceptPublicDns = true) }
        wifi()
        protect(10_600)
        assertTrue(stack.intercept && stack.guarded)
        await("the app says so") { AppState.snapshot.value.interceptPublicDns }
        command(DnsVpnService.ACTION_PAUSE)
        await("pause") { plan.only.isNotEmpty() }
        await("other apps ask whom they want during a pause") { !AppState.snapshot.value.interceptPublicDns }
    }
}
