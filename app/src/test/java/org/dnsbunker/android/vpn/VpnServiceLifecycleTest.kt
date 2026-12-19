package org.dnsbunker.android.vpn

import android.app.NotificationManager
import android.app.Service
import android.net.VpnService
import java.net.InetAddress
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import android.content.Intent
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.dnsbunker.android.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@Implements(VpnService.Builder::class)
class LifecycleVpnBuilderShadow {
    @RealObject lateinit var builder: VpnService.Builder

    @Implementation
    fun addRoute(address: InetAddress, prefixLength: Int): VpnService.Builder {
        require(prefixLength in 0..address.address.size * 8)
        return builder
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], shadows = [LifecycleVpnBuilderShadow::class])
class VpnServiceLifecycleTest {
    private fun org.robolectric.android.controller.ServiceController<DnsVpnService>.destroyAndAwait() {
        val scopeJob = DnsVpnService::class.java.getDeclaredField("job").apply { isAccessible = true }.get(get()) as Job
        destroy()
        runBlocking { withTimeout(5_000) { scopeJob.join() } }
    }

    @Test fun `ordinary network updates do not postpone urgent location or portal changes`() {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        val service = controller.get()
        val schedule = service.javaClass.getDeclaredMethod("scheduleNetworkChange", java.lang.Boolean.TYPE).apply { isAccessible = true }
        val pending = service.javaClass.getDeclaredField("networkChangedJob").apply { isAccessible = true }
        try {
            synchronized(service) {
                schedule.invoke(service, true)
                val urgent = pending.get(service) as Job
                schedule.invoke(service, false)
                assertSame(urgent, pending.get(service))
                assertTrue(urgent.isActive)
            }
        } finally { controller.destroyAndAwait() }
    }

    @Test fun `service creates foreground channel and destruction clears protection state`() {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        val service = controller.get()
        try {
            val manager = service.getSystemService(NotificationManager::class.java)
            assertNotNull(manager.getNotificationChannel("dnsbunker_vpn"))
            AppState.update { it.copy(status = ProtectionStatus.ACTIVE, transport = "DoH/2") }
        } finally { controller.destroyAndAwait() }
        assertEquals(ProtectionStatus.OFF, AppState.snapshot.value.status)
        assertEquals("—", AppState.snapshot.value.transport)
    }
    @Test fun `explicit stop releases the VPN before waiting for service destruction`() {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        val descriptors = ParcelFileDescriptor.createPipe()
        val service = controller.get()
        DnsVpnService::class.java.getDeclaredField("tunnel").apply { isAccessible = true }.set(service, descriptors[0])
        val monitor = kotlinx.coroutines.Job()
        val field = DnsVpnService::class.java.getDeclaredField("watchdogJob").apply { isAccessible = true }
        field.set(service, monitor)
        try {
            AppState.update { it.copy(status = ProtectionStatus.ACTIVE) }
            service.onStartCommand(Intent().setAction(DnsVpnService.ACTION_STOP), 0, 1)
            assertTrue(monitor.isCancelled)
            assertNull(field.get(service))
            assertEquals(ProtectionStatus.OFF, AppState.snapshot.value.status)
            assertNull(DnsVpnService::class.java.getDeclaredField("tunnel").apply { isAccessible = true }.get(service))
        } finally { controller.destroyAndAwait(); descriptors[1].close() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `TUN recovery retains the old descriptor throughout backoff`() = runTest {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        val descriptors = ParcelFileDescriptor.createPipe()
        val service = controller.get()
        DnsVpnService::class.java.getDeclaredField("tunnel").apply { isAccessible = true }.set(service, descriptors[0])
        try {
            val recovery = launch { service.recoverTunnel(descriptors[0]) }
            runCurrent()
            assertTrue("Recovery must keep DNS routes installed until replacement", descriptors[0].fileDescriptor.valid())
            assertEquals(ProtectionStatus.DEGRADED, AppState.snapshot.value.status)
            recovery.cancelAndJoin()
        } finally { controller.destroyAndAwait(); descriptors[1].close() }
    }

    @Test fun `no physical underlay cannot create an unbound default network socket`() {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        try {
            try { ProtectedSockets(controller.get(), null).newSocket(); fail("must fail closed") }
            catch (_: IOException) { }
        } finally { controller.destroyAndAwait() }
    }

    @Test fun `start after stop re-arms the service while refresh keeps it stopped`() {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        val service = controller.get()
        val stopping = DnsVpnService::class.java.getDeclaredField("stopping").apply { isAccessible = true }
        try {
            service.onStartCommand(Intent().setAction(DnsVpnService.ACTION_STOP), 0, 1)
            assertTrue(stopping.getBoolean(service))
            service.onStartCommand(Intent().setAction(DnsVpnService.ACTION_REFRESH), 0, 2)
            assertTrue("refresh must not restart a stopped VPN", stopping.getBoolean(service))
            service.onStartCommand(Intent().setAction(DnsVpnService.ACTION_START), 0, 3)
            assertFalse("explicit start must re-arm the service", stopping.getBoolean(service))
        } finally { controller.destroyAndAwait() }
    }

    @Test fun `explicit start and stop remember whether protection should come back after updates`() {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        val service = controller.get()
        val settings = UserSettings(service)
        settings.update { it.copy(interceptPublicDns = true) }
        try {
            service.onStartCommand(Intent().setAction(DnsVpnService.ACTION_START), 0, 1)
            assertTrue(settings.protectionWanted())
            service.onStartCommand(Intent().setAction(DnsVpnService.ACTION_REFRESH), 0, 2)
            assertTrue(settings.protectionWanted())
            service.onStartCommand(Intent().setAction(DnsVpnService.ACTION_STOP), 0, 3)
            assertFalse(settings.protectionWanted())
        } finally { controller.destroyAndAwait() }
    }

    @Test fun `stale commands cannot restart a stopped VPN in a new service instance`() {
        val original = Robolectric.buildService(DnsVpnService::class.java).create()
        try {
            UserSettings(original.get()).setProtectionWanted(true)
            original.get().onStartCommand(Intent().setAction(DnsVpnService.ACTION_STOP), 0, 1)
        } finally { original.destroyAndAwait() }
        val commands = listOf(DnsVpnService.ACTION_REFRESH, DnsVpnService.ACTION_RECONNECT, DnsVpnService.ACTION_RESUME,
            DnsVpnService.ACTION_PAUSE, DnsVpnService.ACTION_DIAGNOSTICS, DnsVpnService.ACTION_TEST_FALLBACK)
        for (command in commands) {
            val controller = Robolectric.buildService(DnsVpnService::class.java).create()
            try {
                val service = controller.get()
                assertEquals(command, Service.START_NOT_STICKY, service.onStartCommand(Intent().setAction(command), 0, 1))
                assertFalse(UserSettings(service).protectionWanted())
                assertEquals(0L, UserSettings(service).pausedUntil())
                assertEquals(ProtectionStatus.OFF, AppState.snapshot.value.status)
            } finally { controller.destroyAndAwait() }
        }
    }

    @Test fun `Android always-on start still enables protection`() {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        try {
            val service = controller.get()
            val settings = UserSettings(service)
            settings.setProtectionWanted(false)
            assertEquals(Service.START_STICKY, service.onStartCommand(Intent(VpnService.SERVICE_INTERFACE), 0, 1))
            assertTrue(settings.protectionWanted())
        } finally { controller.destroyAndAwait() }
    }

    @Test fun `pause and portal alarms respect the remembered protection state`() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val shadow = org.robolectric.Shadows.shadowOf(app)
        val receiver = PauseReceiver()
        val settings = UserSettings(app)
        settings.setProtectionWanted(false)
        receiver.onReceive(app, Intent())
        assertNull(shadow.nextStartedService)
        settings.setProtectionWanted(true)
        receiver.onReceive(app, Intent())
        assertEquals(DnsVpnService.ACTION_REFRESH, shadow.nextStartedService.action)
    }

    @Test fun `restart receiver only reacts to boot and update when protection was wanted`() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val shadow = org.robolectric.Shadows.shadowOf(app)
        val receiver = RestartReceiver()
        org.robolectric.shadows.ShadowVpnService.setPrepareResult(null)
        UserSettings(app).setProtectionWanted(false)
        receiver.onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNull(shadow.nextStartedService)
        UserSettings(app).setProtectionWanted(true)
        receiver.onReceive(app, Intent(Intent.ACTION_TIME_CHANGED))
        assertNull(shadow.nextStartedService)
        receiver.onReceive(app, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        val started = shadow.nextStartedService
        assertNotNull(started)
        assertEquals(DnsVpnService.ACTION_START, started.action)
    }

    @Test fun `losing the VPN to another app warns the user and forgets the wish to run`() {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        val service = controller.get()
        val manager = service.getSystemService(NotificationManager::class.java)
        try {
            UserSettings(service).setProtectionWanted(true)
            service.onRevoke()
            assertFalse(UserSettings(service).protectionWanted())
            val warning = org.robolectric.Shadows.shadowOf(manager).allNotifications
                .firstOrNull { it.extras.getString(android.app.Notification.EXTRA_TITLE) == service.getString(org.dnsbunker.android.R.string.revoked_title) }
            assertNotNull("revocation warning posted", warning)
        } finally { controller.destroyAndAwait() }
    }
}
