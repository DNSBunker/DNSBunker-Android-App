package org.dnsbunker.android.vpn

import android.Manifest
import org.dnsbunker.android.R
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.location.LocationManagerCompat
import org.dnsbunker.android.core.PrivateDns
import org.dnsbunker.android.core.Compat
import org.dnsbunker.android.core.UpdateState
import org.dnsbunker.android.core.Updater
import androidx.core.content.ContextCompat
import org.dnsbunker.android.MainActivity
import org.dnsbunker.android.core.AdvancedStatsSource
import org.dnsbunker.android.core.AppBlocks
import org.dnsbunker.android.core.AppState
import org.dnsbunker.android.core.BlocklistOptions
import org.dnsbunker.android.core.Blocklists
import org.dnsbunker.android.core.DnsClient
import org.dnsbunker.android.core.DnsWire
import org.dnsbunker.android.core.ProtectionStatus
import org.dnsbunker.android.core.UserSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.sync.Semaphore
import org.dnsbunker.android.core.WifiPolicy
import org.dnsbunker.android.core.UnderlayPolicy
import org.dnsbunker.android.core.UnderlayCandidate
import org.dnsbunker.android.core.TunHealthProbe
import org.dnsbunker.android.core.HealthWatch
import org.dnsbunker.android.core.ResolverGate
import org.dnsbunker.android.core.RuntimeSnapshot
import org.dnsbunker.android.core.NativeFullTunnel
import org.dnsbunker.android.core.NativeQuic
import org.dnsbunker.android.core.BlockedLog
import org.dnsbunker.android.core.DnsEndpoint
import org.dnsbunker.android.core.DnsSettings
import org.dnsbunker.android.core.DomainRules
import org.dnsbunker.android.core.Flow
import org.dnsbunker.android.core.DnsPrivacyPolicy
import org.dnsbunker.android.core.AppProxy
import org.dnsbunker.android.core.ServerCheck
import org.dnsbunker.android.core.ServerStatus

class DnsVpnService : VpnService() {
    companion object {
        const val ACTION_START = "org.dnsbunker.android.START"
        const val ACTION_STOP = "org.dnsbunker.android.STOP"
        const val ACTION_DIAGNOSTICS = "org.dnsbunker.android.DIAGNOSTICS"
        const val ACTION_RECONNECT = "org.dnsbunker.android.RECONNECT"
        const val ACTION_REFRESH = "org.dnsbunker.android.REFRESH"
        const val ACTION_PAUSE = "org.dnsbunker.android.PAUSE"
        const val ACTION_RESUME = "org.dnsbunker.android.RESUME"
        const val ACTION_TEST_FALLBACK = "org.dnsbunker.android.TEST_FALLBACK"
        const val EXTRA_SERVERS = "org.dnsbunker.android.SERVERS"
        const val EXTRA_EXCEPTION = "org.dnsbunker.android.EXCEPTION"
        const val EXTRA_MINUTES = "org.dnsbunker.android.MINUTES"
        private const val CHANNEL_ID = "dnsbunker_vpn"
        private const val NOTIFICATION_ID = 1001
        private const val WARNING_CHANNEL_ID = "dnsbunker_warnings"
        private const val WARNING_ID = 1002
        private const val UPDATE_CHANNEL_ID = "dnsbunker_updates"
        private const val UPDATE_ID = 1003
        const val EXTRA_CHECK_UPDATE = "org.dnsbunker.android.CHECK_UPDATE"
        private const val DNS_V4 = "198.18.0.1"
        private const val TUN_V4 = "198.18.0.2"
        private const val DNS_V6 = "fd77:db4b::1"
        private const val TUN_V6 = "fd77:db4b::2"
        const val PORTAL_LIMIT_MS = 10 * 60_000L
        private const val WAKE_MS = 45_000L
        private const val SETTLE_MS = 45_000L
    }

    @Volatile private var stopping = false
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.IO)
    private val reconcileMutex = Mutex()
    private val outputLock=Any()
    private val tunnelLock = Any()
    private val statusLock = Any()
    @Volatile private var fullStack:NativeFullTunnel.Session?=null
    @Volatile private var plan = TunnelPlan()
    private var pauseJob: Job? = null
    private var pauseMark = 0L
    private var pauseEnd = 0L
    @Volatile private var portalNetwork: Network? = null
    private var portalJob: Job? = null
    private var portalProxy: AppProxy? = null
    private val portalSince = ConcurrentHashMap<Network, Long>()
    @Volatile private var lastNetworkChange = 0L
    private val wake by lazy {
        (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DNSBunker:network")
            .apply { setReferenceCounted(false) }
    }
    private fun stayAwake() { try { wake.acquire(WAKE_MS) } catch (_: Exception) { } }
    private fun allowSleep() { try { if (wake.isHeld) wake.release() } catch (_: Exception) { } }
    private fun settling() = SystemClock.elapsedRealtime() - lastNetworkChange < SETTLE_MS
    @Volatile private var diagnosisJob: Job? = null
    private var lastDiagnosis = -60_000L
    private val networkEpoch = AtomicLong(0)
    private val capabilities = ConcurrentHashMap<Network, NetworkCapabilities>()
    private val networkManager by lazy { getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager }
    private val settings by lazy { UserSettings(this) }
    private val virtualDns4 by lazy { InetAddress.getByName(DNS_V4).address }
    private val virtualDns6 by lazy { InetAddress.getByName(DNS_V6).address }
    private val owners by lazy { QueryOwners(this) }
    private val waiting = WaitingQueries()
    @Volatile private var tunnel: ParcelFileDescriptor? = null
    private val sessionStreams=ConcurrentHashMap<ParcelFileDescriptor,Pair<FileInputStream,FileOutputStream>>()
    private var readJob: Job? = null
    private var tunnelNeedsRecovery = false
    private var recoveryScheduled = false
    @Volatile private var watchdogJob: Job? = null
    @Volatile private var diagnosticsJob: Job? = null
    private var fallbackTestJob: Job? = null
    @Volatile private var healthJob: Job? = null
    @Volatile private var healthEpoch = 0L
    private val healthWatch = HealthWatch()
    @Volatile private var resolverProfile: org.dnsbunker.android.core.DnsSettings? = null
    private var resolverNetwork: Network? = null
    private var resolverLocal = false
    private var resolverSuffixes: List<String> = emptyList()
    private val knownDomains = ConcurrentHashMap<Network, String>()
    @Volatile private var activeRules = DomainRules()
    private var vpnNetwork: Network? = null
    @Volatile private var networkChangedJob: Job? = null
    private var fastChangePending = false
    private var wifiCheckJob: Job? = null
    private val resolverRef=AtomicReference<DnsClient?>(null)
    private var resolver:DnsClient?
        get() {
            val client = resolverRef.get() ?: return null
            val profile = resolverProfile ?: return null
            return client.takeIf { settings.matchesProxy(profile) && resolverRef.get() === client }
        }
        set(value){val old=resolverRef.getAndSet(value);resolverGate.changed();if(old!==value)old?.close()}
    private val resolverGate = ResolverGate()
    private fun invalidateResolver(network:Network) {
        val old=resolverRef.get()?:return
        if(old.networkHandle==Compat.id(network) && resolverRef.compareAndSet(old,null))scope.launch {old.close()}
    }
    @Volatile private var activeNetwork: Network? = null
    @Volatile private var offline = false

    private val dnsObserver = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (!stopping) scope.launch { reconcile() }
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val pkg = intent.data?.schemeSpecificPart ?: return
            owners.forget()
            if (stopping) return
            val profile = settings.current()
            if (pkg in profile.tunnelExclusions) scope.launch { reconcile(rebuildTunnel = true) }
            else if (pkg in profile.appBlocks.all) scope.launch { reconcile() }
        }
    }

    private val locationReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (stopping || intent.action != LocationManager.MODE_CHANGED_ACTION) return
            enterForeground(notificationText ?: getString(R.string.preparing), refresh = false)
            refreshNetworkCallback()
            scheduleNetworkChange(fast = true)
        }
    }
    @Volatile private var locationForeground = false

    private fun domainsChanged(network: Network, properties: android.net.LinkProperties) {
        val domains = properties.domains.orEmpty()
        val changed = knownDomains.put(network, domains) != domains
        if (network == activeNetwork && (changed || (Build.VERSION.SDK_INT >= 28 && properties.isPrivateDnsActive))) scheduleNetworkChange()
    }

    private fun underlayLost(network: Network) {
        knownDomains.remove(network)
        capabilities.remove(network)
        portalSince.remove(network)
        val active = network == activeNetwork
        if (active && !plan.full) resolverGate.expect()
        invalidateResolver(network)
        scheduleNetworkChange(fast = active || network == portalNetwork)
    }
    private fun underlayChanged(network: Network, caps: NetworkCapabilities) {
        val old = capabilities.put(network, caps)
        val wifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val name = if (wifi) callbackSsid(caps) else null
        val portalChanged = captive(caps) != (old?.let(::captive) ?: false)
        if (portalChanged && captive(caps)) invalidateResolver(network)
        if (old == null || meaningfulChange(old, caps) ||
            old.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != wifi || callbackSsid(old) != name) {
            scheduleNetworkChange(fast = portalChanged)
        } else if (wifi && name == null && locationForeground && network == activeNetwork) {
            if (wifiCheckJob?.isActive == true) return
            wifiCheckJob = scope.launch {
                delay(250)
                val current = ssid(network)
                if (network == activeNetwork && current != AppState.snapshot.value.currentWifi) scheduleNetworkChange()
            }
        }
    }
    private fun newNetworkCallback(): ConnectivityManager.NetworkCallback =
        if (Build.VERSION.SDK_INT >= 31 && locationForeground) {
            object : ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
                override fun onAvailable(network: Network) = scheduleNetworkChange(fast = offline)
                override fun onLost(network: Network) = underlayLost(network)
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = underlayChanged(network, caps)
                override fun onLinkPropertiesChanged(network: Network, properties: android.net.LinkProperties) = domainsChanged(network, properties)
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = scheduleNetworkChange(fast = offline)
                override fun onLost(network: Network) = underlayLost(network)
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = underlayChanged(network, caps)
                override fun onLinkPropertiesChanged(network: Network, properties: android.net.LinkProperties) = domainsChanged(network, properties)
            }
        }
    private lateinit var networkCallback: ConnectivityManager.NetworkCallback
    private val underlayRequest by lazy { NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build() }

    private val lockdownEnabled: Boolean get() = if (Build.VERSION.SDK_INT >= 29) isLockdownEnabled
        else PrivateDns.lockdownSetting(this) == true

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(NotificationChannel(CHANNEL_ID, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW))
    }

    private fun warnRevoked(title: Int = R.string.revoked_title, body: Int = R.string.revoked_body) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            Build.VERSION.SDK_INT >= 33) return
        if (Build.VERSION.SDK_INT >= 26) {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
                NotificationChannel(WARNING_CHANNEL_ID, getString(R.string.warning_channel), NotificationManager.IMPORTANCE_HIGH))
        }
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val warning = NotificationCompat.Builder(this, WARNING_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(getString(title))
            .setContentText(getString(body))
            .setStyle(NotificationCompat.BigTextStyle().bigText(getString(body)))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(this).notify(WARNING_ID, warning) } catch (_: SecurityException) { }
    }

    private suspend fun checkForUpdate() {
        val release = Updater.check(settings) ?: return
        if (settings.notifiedUpdate() == release.version) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        if (Build.VERSION.SDK_INT >= 26) {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
                NotificationChannel(UPDATE_CHANNEL_ID, getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java).putExtra(EXTRA_CHECK_UPDATE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = getString(R.string.update_notification, release.version)
        val note = NotificationCompat.Builder(this, UPDATE_CHANNEL_ID).setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("DNSBunker").setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).build()
        try {
            NotificationManagerCompat.from(this).notify(UPDATE_ID, note)
            settings.setNotifiedUpdate(release.version)
        } catch (_: SecurityException) { }
    }

    private suspend fun updateBlocklists() {
        fun network() = activeNetwork?.let { capabilities[it] ?: networkManager.getNetworkCapabilities(it) }
        if (captive(network() ?: return)) return
        Blocklists.update(this, settings.current().blocklists) {
            network()?.let { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) && !it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) } == true
        }
    }

    private fun clearWarning() = NotificationManagerCompat.from(this).cancel(WARNING_ID)

    private fun hasLocationAccess(): Boolean =
        settings.proxy() == null &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
            LocationManagerCompat.isLocationEnabled(getSystemService(LOCATION_SERVICE) as LocationManager)

    private fun enterForeground(text: String, refresh: Boolean = true) {
        var withLocation = false
        synchronized(noticeLock) {
            val notice = notice(text)
            val notification = notification(notice)
            if (Build.VERSION.SDK_INT >= 34) {
                val base = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                if (hasLocationAccess()) {
                    withLocation = try {
                        startForeground(NOTIFICATION_ID, notification, base or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION); true
                    } catch (_: Exception) { false }
                }
                if (!withLocation) startForeground(NOTIFICATION_ID, notification, base)
            } else {
                startForeground(NOTIFICATION_ID, notification)
                withLocation = hasLocationAccess()
            }
            postedNotice = notice
        }
        val changed = withLocation != locationForeground
        locationForeground = withLocation
        if (changed && refresh) refreshNetworkCallback()
    }

    private fun refreshNetworkCallback() {
        try { networkManager.unregisterNetworkCallback(networkCallback) } catch (_: Exception) { }
        capabilities.clear()
        networkCallback = newNetworkCallback()
        try { networkManager.registerNetworkCallback(underlayRequest, networkCallback) } catch (_: SecurityException) { }
    }

    override fun onCreate() {
        super.onCreate()
        DnsEndpoint.init(this)
        settings.current().let {
            BlockedLog.enabled = it.rememberBlocked
            org.dnsbunker.android.core.AdvancedStats.setEnabled(it.advancedStats)
        }
        if (Build.VERSION.SDK_INT >= 28) runCatching {
            contentResolver.registerContentObserver(android.provider.Settings.Global.getUriFor("private_dns_mode"), false, dnsObserver)
        }
        if (Build.VERSION.SDK_INT >= 24) runCatching {
            contentResolver.registerContentObserver(android.provider.Settings.Secure.getUriFor("always_on_vpn_lockdown"), false, dnsObserver)
        }
        val packages = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        val locationFilter = IntentFilter(LocationManager.MODE_CHANGED_ACTION)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(packageReceiver, packages, Context.RECEIVER_NOT_EXPORTED)
            registerReceiver(locationReceiver, locationFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(packageReceiver, packages)
            registerReceiver(locationReceiver, locationFilter)
        }
        createChannel()
        enterForeground(getString(R.string.preparing), refresh = false)
        networkCallback = newNetworkCallback()
        scope.launch {
            while (isActive) {
                delay(15 * 60_000L)
                checkForUpdate()
                updateBlocklists()
            }
        }
        try {
            networkManager.registerNetworkCallback(underlayRequest, networkCallback)
            networkManager.registerNetworkCallback(NetworkRequest.Builder().removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .addTransportType(NetworkCapabilities.TRANSPORT_VPN).build(),vpnCallback)
        } catch (_: SecurityException) {
            AppState.recordFailure(getString(R.string.network_events_unavailable))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action != ACTION_STOP) {
            enterForeground(notificationText ?: getString(R.string.preparing))
            if (action == ACTION_RECONNECT || action == ACTION_REFRESH || action == ACTION_DIAGNOSTICS || action == ACTION_PAUSE || action == ACTION_RESUME || action == ACTION_TEST_FALLBACK) {
                if (stopping || !settings.protectionWanted()) {
                    stopping = true
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
            } else {
                stopping = false
                settings.setProtectionWanted(true)
                clearWarning()
            }
        }
        when (action) {
            ACTION_STOP -> {
                stopping = true
                settings.setProtectionWanted(false)
                settings.setPausedUntil(0)
                PauseAlarm.cancel(this)
                org.dnsbunker.android.core.TransportMemory.clear()
                org.dnsbunker.android.core.DnsCache.clear()
                pauseJob?.cancel()
                diagnosisJob?.cancel()
                portalJob?.cancel()
                portalNetwork = null
                portalSince.clear()
                PauseAlarm.cancelPortal(this)
                allowSleep()
                clearWarning()
                networkEpoch.incrementAndGet()
                networkChangedJob?.cancel()
                watchdogJob?.cancel()
                healthJob?.cancel()
                resolver = null
                closeTunnel()
                reportOff()
                synchronized(noticeLock) {
                    notificationText = null
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                }
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                val minutes = intent.getIntExtra(EXTRA_MINUTES, 15).coerceIn(1, PauseAlarm.MAX_MINUTES)
                if (!lockdownEnabled) {
                    val until = System.currentTimeMillis() + minutes * 60_000L
                    settings.setPausedUntil(until)
                    PauseAlarm.schedule(this, minutes * 60_000L)
                }
                scope.launch { reconcile() }
            }
            ACTION_RESUME -> {
                settings.setPausedUntil(0)
                PauseAlarm.cancel(this)
                portalNetwork?.let { portalSince[it] = -1L }
                scope.launch { reconcile() }
            }
            ACTION_TEST_FALLBACK -> {
                val specs = intent.getStringArrayExtra(EXTRA_SERVERS).orEmpty().take(org.dnsbunker.android.core.FallbackServer.LIMIT)
                val exception = intent.getBooleanExtra(EXTRA_EXCEPTION, false)
                if (fallbackTestJob?.isActive != true) {
                    fallbackTestJob = scope.launch {
                        try {
                            testFallback(specs, exception)
                        } finally {
                            AppState.update { it.copy(fallbackTesting = false) }
                        }
                    }
                }
            }
            ACTION_RECONNECT -> scope.launch {
                reconcile(renewResolver = true, manual = true)
            }
            ACTION_DIAGNOSTICS -> runDiagnostics()
            else -> scope.launch { reconcile() }
        }
        return START_STICKY
    }

    private val resting: Boolean
        get() = AppState.snapshot.value.status.let { it == ProtectionStatus.PAUSED || it == ProtectionStatus.WIFI_EXEMPT }

    @Synchronized
    private fun scheduleNetworkChange(fast: Boolean = false) {
        if (stopping) return
        stayAwake()
        lastNetworkChange = SystemClock.elapsedRealtime()
        networkEpoch.incrementAndGet()
        diagnosisJob?.cancel()
        if (fastChangePending && networkChangedJob?.isActive == true) return
        networkChangedJob?.cancel()
        val soon = fast || resting
        fastChangePending = soon
        networkChangedJob = scope.launch {
            delay(if (soon) 250 else 1800)
            if (soon) withTimeoutOrNull(1_550) { while (availableUnderlay() == null) delay(100) }
            synchronized(this@DnsVpnService) {
                if (networkChangedJob !== coroutineContext[Job]) return@launch
                fastChangePending = false
            }
            reconcile()
        }
    }

    private fun portalExpired(network: Network, now: Long = SystemClock.elapsedRealtime()): Boolean =
        portalSince[network]?.let { it < 0 || now - it >= PORTAL_LIMIT_MS } == true

    private fun meaningfulChange(old: NetworkCapabilities, next: NetworkCapabilities): Boolean =
        old.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != next.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
            old.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED) != next.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED) ||
            captive(old) != captive(next) || validated(old) != validated(next)

    private fun captive(caps: NetworkCapabilities?): Boolean = Build.VERSION.SDK_INT >= 23 && caps != null &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) && !validated(caps)

    private fun watchPortal(network: Network, proxy: AppProxy?) {
        if (portalJob?.isActive == true) return
        portalJob = scope.launch {
            while (isActive && portalNetwork == network) {
                delay(20_000)
                if (portalNetwork != network) {
                    break
                }
                if (portalExpired(network)) { reconcile(); break }
                val profile = PortalPolicy.restrict(settings.current().forTunnel())
                if (profile.proxy != proxy || !isActive) break
                val reachable = try { DnsClient(this@DnsVpnService, network, profile).use { it.probe() } }
                    catch (c: CancellationException) { throw c } catch (_: Exception) { false }
                if (reachable && isActive && settings.proxy() == proxy && portalNetwork == network && Build.VERSION.SDK_INT >= 23)
                    runCatching { networkManager.reportNetworkConnectivity(network, true) }
            }
        }
    }

    private fun callbackSsid(caps: NetworkCapabilities): String? =
        if (Build.VERSION.SDK_INT >= 31) WifiPolicy.normalizeSsid((caps.transportInfo as? WifiInfo)?.ssid)
        else null

    @Suppress("DEPRECATION")
    private fun fallbackSsid(network: Network): String? = runCatching {
        val wifi = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager
        val name = WifiPolicy.normalizeSsid(wifi?.connectionInfo?.ssid) ?: return@runCatching null
        val onlyWifi = networkManager.allNetworks.singleOrNull { candidate ->
            val caps = networkManager.getNetworkCapabilities(candidate)
            caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        }
        name.takeIf { onlyWifi == network }
    }.getOrNull()

    private fun validated(caps: NetworkCapabilities): Boolean =
        if (Build.VERSION.SDK_INT >= 23) caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        else caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)

    @Suppress("DEPRECATION")
    private fun availableUnderlay(): Network? {
        val networks=networkManager.allNetworks.toList()
        val candidates=networks.mapNotNull { network ->
            val c=capabilities[network] ?: networkManager.getNetworkCapabilities(network) ?: return@mapNotNull null
            UnderlayCandidate(Compat.id(network),c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                validated(c),
                captive(c),
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED),
                c.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
        }
        val chosen=UnderlayPolicy.choose(candidates,activeNetwork?.let(Compat::id))
        return networks.firstOrNull { Compat.id(it)==chosen }
    }
    private val vpnCallback=object: ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (Build.VERSION.SDK_INT >= 23) return
            scope.launch { delay(500); networkManager.getNetworkCapabilities(network)?.let { onCapabilitiesChanged(network, it) } }
        }
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if(android.os.Build.VERSION.SDK_INT>=30) {
                if(caps.ownerUid!=android.os.Process.myUid())return
            } else if(tunnel==null||(Build.VERSION.SDK_INT>=23&&networkManager.activeNetwork!=network)||VpnService.prepare(this@DnsVpnService)!=null)return
            vpnNetwork=network
            AppState.update { it.copy(androidValidated=Build.VERSION.SDK_INT < 23 || validated(caps)) }
        }
        override fun onLost(network: Network) { if(vpnNetwork==network) {vpnNetwork=null;AppState.update {it.copy(androidValidated=false)}} }
    }

    private fun ssid(network: Network?): String? {
        if (network == null) return null
        val caps = capabilities[network] ?: networkManager.getNetworkCapabilities(network) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || !hasLocationAccess()) return null
        return callbackSsid(caps) ?: fallbackSsid(network)
    }

    private suspend fun reconcile(renewResolver: Boolean = false, manual: Boolean = false, rebuildTunnel: Boolean = false): Unit = reconcileMutex.withLock {
        if (stopping || (manual && !AppState.snapshot.value.canReconnect)) return@withLock
        val epoch = networkEpoch.get()
        val underlay = availableUnderlay()
        val caps = underlay?.let { capabilities[it] ?: networkManager.getNetworkCapabilities(it) }
        val captiveWifi = captive(caps) && caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val configured = settings.current().forTunnel()
        val profile = if (captiveWifi) PortalPolicy.restrict(configured) else configured
        if (activeRules != profile.domainRules) {
            activeRules = profile.domainRules
            org.dnsbunker.android.core.DnsCache.clear()
        }
        if (PrivateDns.active(this, underlay)) {
            stopping = true
            settings.setProtectionWanted(false)
            settings.setPausedUntil(0)
            PauseAlarm.cancel(this)
            PauseAlarm.cancelPortal(this)
            resolver = null
            closeTunnel()
            synchronized(statusLock) { AppState.update { it.copy(status = ProtectionStatus.OFF, privateDnsStrict = true, lockdown = lockdownEnabled) } }
            warnRevoked(R.string.private_dns_title, R.string.private_dns_body)
            stopSelf()
            return@withLock
        }
        val locked = lockdownEnabled
        val mobileData = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        val accounts = if (QueryOwners.supported) owners.accounts(profile.activeAppBlocks.all) else emptyMap()
        if (resolverProfile?.proxy != profile.proxy || resolverProfile?.transportSelection != profile.transportSelection) {
            resolverGate.expect()
            resolver = null
            diagnosisJob?.cancel()
            healthJob?.cancel()
            org.dnsbunker.android.core.DnsCache.clear()
            org.dnsbunker.android.core.TransportMemory.clear()
        }
        activeNetwork = underlay
        offline = underlay == null
        val clearTests = captiveWifi || resolverNetwork != underlay || resolverProfile?.proxy != profile.proxy
        val currentSsid = if (profile.proxy == null) ssid(underlay) else null
        report { it.copy(underlayAvailable=underlay!=null,currentWifi=currentSsid,lockdown=locked,privateDnsStrict=false,privateDnsHost=null,
            captivePortal=captiveWifi,
            fallbackTests = if (clearTests) emptyMap() else it.fallbackTests,
            underlayValidated=caps?.let { validated(it) }==true) }
        val pausedUntil = settings.pausedUntil()
        val pauseLeft = PauseAlarm.remaining(pausedUntil, System.currentTimeMillis())
        if (pausedUntil != pauseMark) {
            pauseMark = pausedUntil
            pauseEnd = SystemClock.elapsedRealtime() + pauseLeft
        }
        val pauseMillis = minOf(pauseLeft, pauseEnd - SystemClock.elapsedRealtime())
        val paused = !locked && pauseMillis > 0
        if (pausedUntil != 0L && !paused) { settings.setPausedUntil(0); PauseAlarm.cancel(this) }
        if (paused) {
            portalJob?.cancel()
            portalJob = null
            diagnosisJob?.cancel()
            allowSleep()
            resolver = null
            holdBlockedApps(TunnelPlan.resting(profile, accounts, underlay, mobileData), underlay)
            val time = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(pausedUntil))
            report { it.copy(status = ProtectionStatus.PAUSED, transport = "—", pausedUntil = pausedUntil, networkDomains = emptyList(),
                serverStatus = ServerStatus.UNKNOWN, serverMessage = null, detail = getString(R.string.paused_detail, time)) }
            refreshNotification(getString(R.string.paused_notification, time))
            PauseAlarm.schedule(this, pauseMillis)
            pauseJob?.cancel()
            pauseJob = scope.launch {
                while (isActive) {
                    val left = minOf(PauseAlarm.remaining(pausedUntil, System.currentTimeMillis()), pauseEnd - SystemClock.elapsedRealtime())
                    if (left <= 0) break
                    delay(left.coerceIn(1_000L, 30_000L))
                }
                reconcile()
            }
            return@withLock
        }
        pauseJob?.cancel()
        if (AppState.snapshot.value.pausedUntil != null) report { it.copy(pausedUntil = null) }
        val login = if (underlay != null && PortalPolicy.permit(caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true,
                captive(caps), locked, profile.captiveAuto, portalExpired(underlay)))
            PortalPolicy.loginPackage(packageManager)?.takeUnless { it in accounts && it in profile.activeAppBlocks.on(mobileData) } else null
        val portal = underlay?.takeIf { login != null }
        if (captiveWifi) {
            diagnosisJob?.cancel()
            if (resolverProfile != profile) resolver = null
        }
        if (portal != portalNetwork || portalProxy != profile.proxy || resolverProfile?.transportSelection != profile.transportSelection) {
            portalJob?.cancel()
            portalJob = null
            portalNetwork = portal
            portalProxy = profile.proxy
            if (portal == null) PauseAlarm.cancelPortal(this)
        }
        if (portal != null) {
            healthJob?.cancel()
            watchdogJob?.cancel()
            resolver = null
        }
        if (!settings.matchesProxy(profile)) return@withLock
        val exempt = WifiPolicy.exempt(currentSsid, profile.exemptSsids, locked)
        if (exempt) {
            allowSleep()
            resolver = null
            holdBlockedApps(TunnelPlan.resting(profile, accounts, underlay, mobileData), underlay)
            report { it.copy(status = ProtectionStatus.WIFI_EXEMPT, transport = "—", networkDomains = emptyList(), detail = getString(R.string.wifi_exempt_detail, currentSsid)) }
            refreshNotification(getString(R.string.status_exempt))
            return@withLock
        }
        val next = TunnelPlan.protecting(profile, accounts, locked, underlay, mobileData, login)
        if (next.full && !NativeQuic.available) {
            resolver = null
            healthJob?.cancel()
            watchdogJob?.cancel()
            diagnosticsJob?.cancel()
            val message = getString(R.string.strict_unavailable)
            report { it.copy(status = ProtectionStatus.ERROR, detail = message, transport = "—", fallbackActive = false, fallbackServer = null) }
            refreshNotification(message)
            return@withLock
        }
        var rebuilt = false
        if (rebuildTunnel || tunnel == null || tunnelNeedsRecovery || plan != next) {
            report { it.copy(status = ProtectionStatus.STARTING, detail = getString(R.string.tunnel_starting)) }
            try {
                if (resolver == null && portal == null) resolverGate.expect()
                openTunnel(next, underlay)
                rebuilt = true
                report { it.copy(interceptPublicDns = next.intercept) }
            } catch (error: Exception) {
                val retained = tunnel
                report { it.copy(status = if (retained == null) ProtectionStatus.ERROR else ProtectionStatus.DEGRADED,
                    detail = getString(if (retained == null) R.string.vpn_error_detail else R.string.tunnel_recovering)) }
                if (retained != null) scope.launch { recoverTunnel(retained) }
                return@withLock
            }
        }
        if (portal != null) {
            diagnosisJob?.cancel()
            allowSleep()
            val now = SystemClock.elapsedRealtime()
            val since = portalSince.getOrPut(portal) { now }
            resolver = null
            healthJob?.cancel()
            watchdogJob?.cancel()
            diagnosticsJob?.cancel()
            resolverProfile = profile
            PauseAlarm.schedulePortal(this, since + PORTAL_LIMIT_MS)
            val until = System.currentTimeMillis() + (since + PORTAL_LIMIT_MS - now).coerceAtLeast(0)
            val time = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(until))
            report { it.copy(status = ProtectionStatus.PORTAL, transport = "—", fallbackActive = false, fallbackServer = null, checkingDns = false, serverStatus = ServerStatus.UNKNOWN, networkDomains = emptyList(),
                serverMessage = null, detail = getString(R.string.portal_detail, time)) }
            refreshNotification(getString(R.string.portal_notification, time))
            watchPortal(portal, profile.proxy)
            return@withLock
        }
        val local=profile.proxy == null && WifiPolicy.allowLocal(currentSsid,profile.trustedLocalDnsSsids,profile.allowLocalPlaintext)
        val suffixes=if(profile.splitDnsEnabled && local)
            DnsPrivacyPolicy.networkSuffixes(underlay?.let { knownDomains[it] ?: networkManager.getLinkProperties(it)?.domains })
        else emptyList()
        if (AppState.snapshot.value.networkDomains != suffixes) report { it.copy(networkDomains = suffixes) }
        val changed=renewResolver || resolver==null || resolverNetwork!=underlay || resolverProfile?.resolverKey()!=profile.resolverKey() || resolverLocal!=local || resolverSuffixes!=suffixes
        if(changed) {
            diagnosticsJob?.cancel()
            healthJob?.cancel()
            val memoryKey = caps?.let { c -> when {
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi:" + (currentSsid ?: "?")
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
                c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "eth"
                else -> "other"
            } }
            if (!settings.matchesProxy(profile)) return@withLock
            resolverProfile = profile
            resolver=underlay?.let { DnsClient(this,it,profile,allowLocalDns=local,networkSuffixes=suffixes,memoryKey=memoryKey,domainRules={ activeRules },onResult=::hintHealth) }
            if (stopping) {
                resolver = null
                return@withLock
            }
            resolverNetwork=underlay;resolverLocal=local;resolverSuffixes=suffixes
            report { it.copy(protocolHealth = emptyList(), lastActivity = null, lastActivityMillis = 0, fallbackActive = false, fallbackServer = null,
                serverStatus = ServerStatus.UNKNOWN, serverMessage = null) }
            resolver?.startBackgroundProbes()
        }
        if (Build.VERSION.SDK_INT >= 22) setUnderlyingNetworks(underlay?.let { arrayOf(it) } ?: emptyArray())
        if (underlay == null) {
            allowSleep()
            report { it.copy(status = ProtectionStatus.DEGRADED, detail = getString(R.string.offline_detail), transport = "—", padding = profile.ednsPaddingEnabled) }
            refreshNotification(getString(R.string.offline_notification))
        } else if(changed || AppState.snapshot.value.status != ProtectionStatus.ACTIVE) {
            healthEpoch = epoch
            if (changed || rebuilt || healthJob?.isActive != true) {
                val client = resolver
                healthJob?.cancel()
                val probe = scope.launch(start = CoroutineStart.LAZY) {
                    val healthy = verify(client)
                    if (client != null && client === resolver && tunnel != null && (healthy || healthEpoch == networkEpoch.get())) {
                        reportHealth(client, healthy)
                        if (!healthy) restartWatchdog()
                    }
                }
                healthJob = probe
                report { it.copy(status = ProtectionStatus.DEGRADED,
                    checkingDns = true, detail = getString(R.string.health_checking), transport = "—", padding = profile.ednsPaddingEnabled) }
                probe.invokeOnCompletion {
                    AppState.update { if (healthJob === probe) it.copy(checkingDns = false) else it }
                }
                probe.start()
            }
        } else allowSleep()
        if (!profile.watchdogEnabled || underlay == null) {
            watchdogJob?.cancel()
            watchdogJob = null
        } else if (watchdogJob?.isActive != true) {
            watchdogJob = scope.launch { watchConnection() }
        }
    }

    private fun openTunnel(next: TunnelPlan, underlay: Network?) {
        val dns4 = InetAddress.getByName(DNS_V4)
        val dns6 = InetAddress.getByName(DNS_V6)
        val builder = Builder()
            .setSession(getString(R.string.vpn_session))
            .setMtu(if (next.full) NativeFullTunnel.MTU else 1500)
            .addAddress(InetAddress.getByName(TUN_V4), 32)
            .addDnsServer(dns4)
            .addRoute(dns4, 32)
            .addAddress(InetAddress.getByName(TUN_V6), 128)
            .addDnsServer(dns6)
            .addRoute(dns6, 128)
            .setBlocking(true)
        for (route in next.routes) builder.addRoute(route.address, route.prefix)
        if (Build.VERSION.SDK_INT >= 22) builder.setUnderlyingNetworks(underlay?.let { arrayOf(it) } ?: emptyArray())
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)
        if (next.bypass) builder.allowBypass()
        fun added(add: () -> Unit) = try { add(); true } catch (_: PackageManager.NameNotFoundException) { false }
        for (app in next.excluded - packageName) added { builder.addDisallowedApplication(app) }
        if (next.only.isNotEmpty() && next.only.count { app -> added { builder.addAllowedApplication(app) } } == 0) throw IOException("No blocked app left")
        val newTunnel = builder.establish() ?: throw IOException("VPN consent missing")
        synchronized(tunnelLock) {
            if (stopping) {
                newTunnel.close()
                throw IOException("Protection is off")
            }
            val oldTunnel = tunnel
            val oldReader = readJob
            plan = next
            tunnel = newTunnel
            tunnelNeedsRecovery = false
            readJob = scope.launch {
                try { readPackets(newTunnel, next) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { recoverTunnel(newTunnel) }
            }
            oldReader?.cancel()
            runCatching { oldTunnel?.close() }
            oldTunnel?.let { sessionStreams.remove(it) }
        }
    }

    private fun holdBlockedApps(next: TunnelPlan?, underlay: Network?) {
        healthJob?.cancel()
        if (next == null) return closeTunnel()
        diagnosticsJob?.cancel()
        watchdogJob?.cancel()
        watchdogJob = null
        try {
            if (tunnel == null || tunnelNeedsRecovery || plan != next) openTunnel(next, underlay)
            else if (Build.VERSION.SDK_INT >= 22) setUnderlyingNetworks(underlay?.let { arrayOf(it) } ?: emptyArray())
            report { it.copy(interceptPublicDns = false) }
        } catch (_: Exception) { closeTunnel() }
    }

    internal suspend fun answer(query: ByteArray, flow: Flow, plan: TunnelPlan): ByteArray {
        val real = !flow.udp || !TunHealthProbe.isHealthPort(flow.app.port)
        val checked = real && plan.blocked.isNotEmpty()
        val uid = if (checked) owners.uid(flow) else null
        val blocked = uid != null && uid in plan.blocked
        if (blocked) {
            AppState.recordQuery(0, true, DnsWire.BlockCategory.APP, source = AdvancedStatsSource.RULES)
            if (BlockedLog.enabled) BlockedLog.record(DnsWire.firstQuestionName(query), DnsWire.BlockCategory.APP, app = owners.app(uid))
        }
        if (blocked || plan.only.isNotEmpty()) return DnsWire.nxdomain(query)
        if (checked && uid == null) return DnsWire.servfail(query)
        return resolverGate.ask({ resolver }) { client ->
            client.resolve(query, real) { (uid ?: owners.uid(flow))?.let(owners::app) }
        } ?: DnsWire.servfail(query)
    }

    private fun hintHealth(resolved: Boolean) {
        if (AppState.snapshot.value.status == if (resolved) ProtectionStatus.DEGRADED else ProtectionStatus.ACTIVE) healthWatch.hint()
    }

    private suspend fun verify(client: DnsClient?): Boolean = client?.probe() == true && TunHealthProbe.check()

    private suspend fun relayPackets(descriptor: ParcelFileDescriptor, plan: TunnelPlan) {
        val native = try {
            val blocks = if (plan.blocked.isEmpty()) null else { flow: Flow -> owners.uid(flow)?.let { it in plan.blocked } }
            NativeFullTunnel.start(this, plan.network, descriptor, plan.intercept, { scope.launch { recoverTunnel(descriptor) } }, blocks) { query, flow ->
                val answer = waiting.ask { answer(query, flow, plan) } ?: throw IOException("Too many queries")
                if (flow.udp) DnsWire.udpSafeResponse(query, answer) else answer
            }
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (_: Exception) { scope.launch { recoverTunnel(descriptor) }; return }
        if (tunnel !== descriptor || stopping) { native.close(); return }
        fullStack = native
        try { awaitCancellation() }
        finally {
            native.close()
            if (fullStack === native) fullStack = null
        }
    }

    private suspend fun readPackets(descriptor: ParcelFileDescriptor, plan: TunnelPlan) {
        if (tunnel !== descriptor || stopping) return
        if (plan.full) return relayPackets(descriptor, plan)
        val input = FileInputStream(descriptor.fileDescriptor)
        val output = FileOutputStream(descriptor.fileDescriptor)
        sessionStreams[descriptor] = input to output
        val buffer = ByteArray(65535)
        val tunnelScope = CoroutineScope(SupervisorJob(job) + Dispatchers.IO)
        fun sendPacket(bytes: ByteArray) {
            synchronized(outputLock) {
                if (tunnel === descriptor && !stopping) output.write(bytes)
            }
        }
        val permits = Semaphore(2 * WaitingQueries.LIMIT)
        val tcp = DnsTcpProxy(tunnelScope, { query ->
            waiting.ask { answer(query, Flow(false, source, sourcePort, destination, destinationPort), plan) } ?: DnsWire.servfail(query)
        }, { sendPacket(it) }) { scope.launch { recoverTunnel(descriptor) } }
        try {
            while (scope.isActive && tunnel === descriptor) {
                val length = input.read(buffer)
                if (length < 0) throw IOException("TUN closed")
                if (length == 0) continue
                val request = DnsUdpPacket.parse(buffer, length)
                if (request == null) {
                    val segment = DnsTcpPacket.parse(buffer, length)
                    if (segment != null && segment.destinationPort == 53 &&
                        isVirtualDnsAddress(segment.ipVersion, segment.destination)
                    ) tcp.handle(segment)
                    continue
                }
                if (!isVirtualDnsAddress(request.ipVersion, request.destination)) continue
                if (!DnsWire.validQuery(request.dnsMessage) || !permits.tryAcquire()) continue
                val responseJob = tunnelScope.launch {
                    try {
                        val flow = Flow(true, request.source, request.sourcePort, request.destination, 53)
                        val answer = waiting.ask { answer(request.dnsMessage, flow, plan) } ?: return@launch
                        sendPacket(DnsUdpPacket.response(request, DnsWire.udpSafeResponse(request.dnsMessage, answer)))
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: IOException) {
                        scope.launch { recoverTunnel(descriptor) }
                    } catch (_: Exception) {
                    }
                }
                responseJob.invokeOnCompletion { permits.release() }
            }
        } catch (_: IOException) {
        } finally {
            tunnelScope.cancel()
            if (tunnel !== descriptor) sessionStreams.remove(descriptor)
            if (scope.isActive && tunnel === descriptor) scope.launch { recoverTunnel(descriptor) }
        }
    }

    private var recoveryAttempt = 0
    internal suspend fun recoverTunnel(descriptor: ParcelFileDescriptor) {
        val recover = reconcileMutex.withLock {
            if (stopping || tunnel !== descriptor || recoveryScheduled) false else {
                resolver = null
                tunnelNeedsRecovery = true
                recoveryScheduled = true
                if (plan.only.isEmpty()) report { it.copy(status = ProtectionStatus.DEGRADED,
                    transport = "—", detail = getString(R.string.tunnel_recovering), reconnects = it.reconnects + 1) }
                true
            }
        }
        if (recover) {
            stayAwake()
            delay((500L shl recoveryAttempt.coerceAtMost(5)).coerceAtMost(16_000L))
            recoveryAttempt++
            reconcileMutex.withLock { recoveryScheduled = false }
            if (scope.isActive && tunnel === descriptor) reconcile()
        }
    }

    private fun DnsSettings.resolverKey() = copy(excludedApps = emptySet(), compatibilityApps = emptySet(), advancedStats = false, rememberBlocked = false, updateCheck = true, captiveAuto = true, allowBypass = true,
        domainRules = DomainRules(server = domainRules.server), appBlocks = AppBlocks(), blocklists = BlocklistOptions())

    @Synchronized private fun diagnoseFailure() {
        val selection = settings.current().transportSelection
        if (AppState.snapshot.value.captivePortal || "SNI" !in selection.identities ||
            !selection.compatible(settings.proxy() != null, NativeQuic.available)) return
        val underlay = activeNetwork ?: return
        val now = SystemClock.elapsedRealtime()
        if (diagnosisJob?.isActive == true || now - lastDiagnosis < 60_000L) return
        lastDiagnosis = now
        val epoch = networkEpoch.get()
        val client = resolver ?: return
        val proxy = settings.proxy()
        val check = scope.launch(start = CoroutineStart.LAZY) {
            fun current() = isActive && !stopping && epoch == networkEpoch.get() && client === resolver &&
                activeNetwork == underlay && settings.proxy() == proxy && settings.current().transportSelection == selection
            val caps = capabilities[underlay] ?: networkManager.getNetworkCapabilities(underlay)
            val online = caps?.let { validated(it) } == true
            val changed = proxy == null && online && ServerCheck.cancellableCheck {
                DnsEndpoint.bootstrap(this@DnsVpnService, underlay, it, ::current)
            }
            if (!current()) return@launch
            if (changed) {
                reconcile(renewResolver = true)
                return@launch
            }
            val (state, message) = ServerCheck.run(this@DnsVpnService, underlay, online, proxy, ::current)
            AppState.update {
                if (current() && it.status == ProtectionStatus.DEGRADED) it.copy(serverStatus = state, serverMessage = message) else it
            }
        }
        diagnosisJob = check
        check.start()
    }

    private fun runDiagnostics() {
        val client = resolver ?: return
        if (!AppState.snapshot.value.canDiagnose || diagnosticsJob?.isActive == true) return
        val check = scope.launch(start = CoroutineStart.LAZY) {
            if (resolver !== client || stopping) return@launch
            for (name in client.transportNames()) launch { client.probeTransport(name) }
        }
        diagnosticsJob = check
        AppState.update { it.copy(diagnosticsRunning = true, protocolHealth = emptyList()) }
        check.invokeOnCompletion {
            AppState.update { if (diagnosticsJob === check) it.copy(diagnosticsRunning = false) else it }
        }
        check.start()
    }

    private suspend fun testFallback(specs: List<String>, exception: Boolean) {
        val network = activeNetwork ?: return
        val client = resolver ?: return
        val proxy = settings.proxy()
        fun current() = !stopping && !AppState.snapshot.value.captivePortal && !captive(capabilities[network]) &&
            resolver === client && activeNetwork == network && settings.proxy() == proxy
        if (!current()) return
        AppState.update { it.copy(fallbackTesting = true, fallbackTests = emptyMap()) }
        val results = LinkedHashMap<String, Pair<Long, Long>?>()
        for (spec in specs) {
            if (!current()) return
            val server = org.dnsbunker.android.core.FallbackServer.parse(spec)
            results[spec] = if (server == null) null else try {
                client.testFallback(server, proxy, exception)
            } catch (c: CancellationException) { throw c } catch (_: Exception) { null }
            if (!current()) return
            AppState.update { if (current()) it.copy(fallbackTests = LinkedHashMap(results)) else it }
        }
    }

    private fun refreshEndpoints(client: DnsClient) {
        if (!DnsEndpoint.refreshDue(System.currentTimeMillis())) return
        scope.launch { if (client.refreshEndpoints() && client === resolver) reconcile(renewResolver = true) }
    }

    private fun restartWatchdog() {
        if (stopping || tunnel == null || resolver == null || !settings.current().watchdogEnabled) return
        watchdogJob?.cancel()
        watchdogJob = scope.launch { watchConnection() }
    }

    private fun report(still: () -> Boolean = { true }, change: (RuntimeSnapshot) -> RuntimeSnapshot) {
        synchronized(statusLock) { if (!stopping && still()) AppState.update(change) }
    }

    private fun reportOff() = synchronized(statusLock) {
        AppState.update { it.copy(status = ProtectionStatus.OFF, transport = "—", currentWifi = null, networkDomains = emptyList(), fallbackActive = false, fallbackServer = null, detail = getString(R.string.off_detail)) }
    }

    private fun reportHealth(client: DnsClient, healthy: Boolean) {
        val current = { client === resolver }
        if (stopping || !current()) return
        if (healthy) {
            recoveryAttempt = 0
            if (networkChangedJob?.isActive != true) allowSleep()
            if (Build.VERSION.SDK_INT >= 23) vpnNetwork?.let { networkManager.reportNetworkConnectivity(it,true) }
            report(current) { it.copy(serverStatus = ServerStatus.OK, serverMessage = null) }
            refreshEndpoints(client)
        } else {
            diagnoseFailure()
        }
        val snapshot = AppState.snapshot.value
        val custom = snapshot.fallbackServer
        val detail = when {
            healthy && snapshot.status == ProtectionStatus.DEGRADED && !snapshot.checkingDns -> getString(R.string.connection_restored)
            healthy -> getString(R.string.active_detail)
            snapshot.usingFallback && custom == null -> getString(R.string.fallback_detail)
            snapshot.usingFallback && custom != null -> getString(R.string.fallback_custom_detail, custom)
            else -> getString(R.string.health_failed)
        }
        val note = when {
            healthy -> getString(R.string.active_notification)
            snapshot.usingFallback && custom == null -> getString(R.string.fallback_notification)
            snapshot.usingFallback && custom != null -> getString(R.string.fallback_custom_notification, custom)
            else -> getString(R.string.degraded_notification)
        }
        report(current) { it.copy(status = if (healthy) ProtectionStatus.ACTIVE else ProtectionStatus.DEGRADED,
            transport = if (healthy) client.lastTransport ?: "—" else "—",
            fallbackActive = if (healthy) false else it.fallbackActive,
            fallbackServer = if (healthy) null else it.fallbackServer,
            detail = detail) }
        refreshNotification(note, still = current)
    }

    private fun isVirtualDnsAddress(version: Int, address: ByteArray): Boolean =
        when (version) {
            4 -> address.contentEquals(virtualDns4)
            6 -> address.contentEquals(virtualDns6)
            else -> false
        }

    private suspend fun watchConnection() {
        var consecutiveFailures = 0
        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            if (tunnel == null) return
            val interactive = (getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive
            val since = System.nanoTime()
            val hinted = healthWatch.pause(AppState.snapshot.value.status == ProtectionStatus.ACTIVE, settling(), interactive)
            if (!settings.current().watchdogEnabled || tunnel == null) return
            val client = resolver ?: return
            val steady = !hinted && AppState.snapshot.value.status == ProtectionStatus.ACTIVE
            val answered = client.resolvedSince(since)
            if (!HealthWatch.needed(steady, interactive, answered)) continue
            client.startBackgroundProbes()
            val epoch = networkEpoch.get()
            val success = steady && (answered || TunHealthProbe.check()) || verify(client)
            if (!kotlinx.coroutines.currentCoroutineContext().isActive) return
            if (epoch != networkEpoch.get() || client !== resolver || tunnel == null) continue
            reportHealth(client, success)
            if (success) {
                consecutiveFailures = 0
            } else {
                consecutiveFailures++
                if (consecutiveFailures >= 3) {
                    report({ client === resolver }) { it.copy(status = ProtectionStatus.DEGRADED, detail = getString(R.string.watchdog_failed), reconnects = it.reconnects + 1) }
                    reconcile(renewResolver = true)
                    consecutiveFailures = 0
                }
            }
        }
    }

    private fun closeTunnel() {
        synchronized(tunnelLock) {
            diagnosticsJob?.cancel()
            watchdogJob?.cancel()
            watchdogJob = null
            fullStack?.close();fullStack=null
            readJob?.cancel()
            readJob = null
            val descriptor = tunnel
            tunnel = null
            plan = TunnelPlan()
            tunnelNeedsRecovery = false
            runCatching { descriptor?.close() }
            descriptor?.let{sessionStreams.remove(it)}
        }
        AppState.update { it.copy(interceptPublicDns = false) }
    }

    @Volatile private var notificationText: String? = null
    private data class Notice(val text: String, val status: ProtectionStatus, val lockdown: Boolean)
    private val noticeLock = Any()
    private var postedNotice: Notice? = null
    private fun notice(text: String) = Notice(text, AppState.snapshot.value.status, lockdownEnabled)

    private fun refreshNotification(message: String, force: Boolean = false, still: () -> Boolean = { true }) {
        synchronized(noticeLock) {
            if (stopping || !still()) return
            notificationText = message
            val notice = notice(message)
            if (!force && notice == postedNotice) return
            postedNotice = notice
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification(notice))
        }
    }

    private fun serviceIntent(code: Int, action: String, minutes: Int = 0): PendingIntent {
        val intent = Intent(this, DnsVpnService::class.java).setAction(action).putExtra(EXTRA_MINUTES, minutes)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(this, code, intent, flags)
            else PendingIntent.getService(this, code, intent, flags)
    }

    private fun notification(notice: Notice): Notification {
        val activity = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("DNSBunker")
            .setContentText(notice.text)
            .setContentIntent(activity)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        when (notice.status) {
            ProtectionStatus.PAUSED -> builder.addAction(0, getString(R.string.resume_short), serviceIntent(20, ACTION_RESUME))
            ProtectionStatus.PORTAL -> builder.addAction(0, getString(R.string.portal_end), serviceIntent(24, ACTION_RESUME))
            ProtectionStatus.ACTIVE, ProtectionStatus.DEGRADED -> if (!notice.lockdown) {
                listOf(Triple(21, 5, R.string.notif_pause_5), Triple(22, 15, R.string.notif_pause_15), Triple(23, 60, R.string.notif_pause_60))
                    .forEach { (code, minutes, label) ->
                        builder.addAction(NotificationCompat.Action.Builder(0, getString(label), serviceIntent(code, ACTION_PAUSE, minutes))
                            .setAuthenticationRequired(true).build())
                    }
            }
            else -> {}
        }
        return builder.build()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        owners.forget()
        if (stopping) return
        val snapshot = AppState.snapshot.value
        val detail = if (snapshot.usingFallback) {
            snapshot.fallbackServer?.let { getString(R.string.fallback_custom_detail, it) } ?: getString(R.string.fallback_detail)
        } else when (snapshot.status) {
            ProtectionStatus.ACTIVE -> getString(R.string.active_detail)
            ProtectionStatus.STARTING -> getString(R.string.tunnel_starting)
            ProtectionStatus.DEGRADED -> getString(if (activeNetwork == null) R.string.offline_detail else R.string.health_failed)
            ProtectionStatus.ERROR -> getString(R.string.vpn_error_detail)
            ProtectionStatus.WIFI_EXEMPT -> getString(R.string.wifi_exempt_detail, ssid(activeNetwork).orEmpty())
            ProtectionStatus.PORTAL -> AppState.snapshot.value.detail
            ProtectionStatus.PAUSED -> getString(R.string.paused_detail,
                android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(settings.pausedUntil())))
            ProtectionStatus.OFF -> getString(R.string.off_detail)
        }
        report { it.copy(detail = detail) }
        refreshNotification(detail, force = true)
        createChannel()
    }

    override fun onRevoke() {
        org.dnsbunker.android.core.DnsCache.clear()
        settings.setProtectionWanted(false)
        settings.setPausedUntil(0)
        PauseAlarm.cancel(this)
        stopping=true
        allowSleep()
        PauseAlarm.cancelPortal(this)
        portalSince.clear()
        networkEpoch.incrementAndGet()
        resolver=null
        healthJob?.cancel();watchdogJob?.cancel()
        closeTunnel()
        reportOff()
        AppState.update { it.copy(androidValidated = false) }
        warnRevoked()
        super.onRevoke()
        stopSelf()
    }

    override fun onDestroy() {
        stopping = true
        allowSleep()
        resolver = null
        healthJob?.cancel()
        contentResolver.unregisterContentObserver(dnsObserver)
        unregisterReceiver(packageReceiver)
        unregisterReceiver(locationReceiver)
        try { networkManager.unregisterNetworkCallback(vpnCallback) } catch (_: Exception) { }
        try { networkManager.unregisterNetworkCallback(networkCallback) } catch (_: Exception) { }
        closeTunnel()
        scope.cancel()
        reportOff()
        synchronized(noticeLock) { NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID) }
        super.onDestroy()
    }
}
