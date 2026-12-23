package org.dnsbunker.android.vpn

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [RefusingVpnShadow::class, PhoneVpnBuilderShadow::class, FullTunnelShadow::class, NativeLibraryShadow::class])
class SwitchOffTest {
    private val controller = Robolectric.buildService(DnsVpnService::class.java).create()
    private val service = controller.get()
    private val job = field<Job>("job")
    private val change = field<Mutex>("reconcileMutex")
    private val client = field<AtomicReference<DnsClient?>>("resolverRef")
    private val notifications = RuntimeEnvironment.getApplication().getSystemService(NotificationManager::class.java)
    private var destroyed = false

    private fun <T> field(name: String): T {
        @Suppress("UNCHECKED_CAST")
        return DnsVpnService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service) as T
    }

    private fun command(action: String) { service.onStartCommand(Intent().setAction(action), 0, 1) }

    private fun await(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!condition()) {
            assertTrue("$what: ${AppState.snapshot.value.status}", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    private fun destroy() {
        destroyed = true
        controller.destroy()
    }

    private fun whileTheTunnelOpens(action: String, event: () -> Unit) {
        val begun = CountDownLatch(1)
        val ready = CountDownLatch(1)
        PhoneVpnBuilderShadow.opening = { begun.countDown(); ready.await(5, TimeUnit.SECONDS) }
        command(action)
        assertTrue("the tunnel is being opened", begun.await(5, TimeUnit.SECONDS))
        event()
        PhoneVpnBuilderShadow.opening = {}
        ready.countDown()
        await("the change ends") { !change.isLocked }
        Thread.sleep(200)
    }

    private fun nothingIsLeft() {
        assertEquals("open tunnels", 0, TestPhone.opened.count { !it.closed } + FullTunnelShadow.running.size)
        assertNull("a client keeps running", client.get())
        assertEquals(ProtectionStatus.OFF, AppState.snapshot.value.status)
        assertEquals("notifications", emptyList<Int>(), notifications.activeNotifications.map { it.id })
    }

    @Before fun start() {
        TestPhone.opened.clear()
        FullTunnelShadow.running.clear()
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).run {
            addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        val network = ShadowNetwork.newInstance(70)
        shadowOf(service.getSystemService(ConnectivityManager::class.java)).run {
            addNetwork(network, null)
            setNetworkCapabilities(network, capabilities)
        }
        UserSettings(service).update { it.copy(watchdogEnabled = false) }
    }

    @After fun stop() {
        PhoneVpnBuilderShadow.opening = {}
        if (!destroyed) destroy()
        runBlocking { withTimeout(5_000) { job.join() } }
        TestPhone.opened.forEach(TestPhone::close)
        TestPhone.opened.clear()
        FullTunnelShadow.running.clear()
        DnsCache.clear()
        AppState.resetStatistics()
    }

    @Test fun duringTheStart() {
        whileTheTunnelOpens(DnsVpnService.ACTION_START) { command(DnsVpnService.ACTION_STOP) }
        nothingIsLeft()
    }

    @Test fun duringAChange() {
        command(DnsVpnService.ACTION_START)
        await("the first tunnel stands") { TestPhone.opened.any { !it.closed } && client.get() != null && !change.isLocked }
        UserSettings(service).update { it.copy(interceptPublicDns = true) }
        whileTheTunnelOpens(DnsVpnService.ACTION_REFRESH) { command(DnsVpnService.ACTION_STOP) }
        nothingIsLeft()
    }

    @Test fun byAnotherVpnDuringTheStart() {
        whileTheTunnelOpens(DnsVpnService.ACTION_START) { service.onRevoke() }
        assertEquals("open tunnels", 0, TestPhone.opened.count { !it.closed })
        assertNull("a client keeps running", client.get())
        assertEquals(ProtectionStatus.OFF, AppState.snapshot.value.status)
    }

    @Test fun byTheSystemDuringTheStart() {
        whileTheTunnelOpens(DnsVpnService.ACTION_START) { destroy() }
        nothingIsLeft()
    }

    @Test fun aLateResultDoesNotEndAPause() {
        val report = DnsVpnService::class.java.getDeclaredMethod("reportHealth", DnsClient::class.java, java.lang.Boolean.TYPE).apply { isAccessible = true }
        fun note() = notifications.activeNotifications.single().notification.extras.getString(Notification.EXTRA_TEXT)
        command(DnsVpnService.ACTION_START)
        await("the first tunnel stands") { client.get() != null && !change.isLocked }
        val old = client.get()
        command(DnsVpnService.ACTION_PAUSE)
        await("the pause") { AppState.snapshot.value.status == ProtectionStatus.PAUSED && !change.isLocked }
        val paused = note()
        for (healthy in listOf(true, false)) {
            report.invoke(service, old, healthy)
            assertEquals(ProtectionStatus.PAUSED, AppState.snapshot.value.status)
            assertEquals(paused, note())
        }
    }

    @Test fun andOnAgainDuringTheStart() {
        whileTheTunnelOpens(DnsVpnService.ACTION_START) { command(DnsVpnService.ACTION_STOP); command(DnsVpnService.ACTION_START) }
        await("the protection stands") {
            TestPhone.opened.count { !it.closed } == 1 && client.get() != null && AppState.snapshot.value.status in setOf(ProtectionStatus.ACTIVE, ProtectionStatus.DEGRADED)
        }
        command(DnsVpnService.ACTION_STOP)
        await("the change ends") { !change.isLocked }
        nothingIsLeft()
    }
}
