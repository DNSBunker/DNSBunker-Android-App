package org.dnsbunker.android

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.VpnService
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.dnsbunker.android.core.AppState
import org.dnsbunker.android.core.AppProxy
import org.dnsbunker.android.core.PrivateDns
import org.dnsbunker.android.core.BlockedLog
import org.dnsbunker.android.core.DnsSettings
import org.dnsbunker.android.core.ProtectionStatus
import org.dnsbunker.android.core.UserSettings
import org.dnsbunker.android.core.WifiPolicy
import org.dnsbunker.android.core.UpdateState
import org.dnsbunker.android.core.Updater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.dnsbunker.android.ui.DnsBunkerScreen
import org.dnsbunker.android.ui.DnsBunkerTheme
import org.dnsbunker.android.ui.ScreenActions
import org.dnsbunker.android.vpn.DnsVpnService

class MainActivity : ComponentActivity() {
    private lateinit var settings: UserSettings
    private var pendingWifiAction: String = "exempt"

    private var pendingNetwork: Network? = null
    private val wifiHandler = Handler(Looper.getMainLooper())
    private var wifiLookup: ConnectivityManager.NetworkCallback? = null

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) prepareVpn(requestConsent = false)
        else Toast.makeText(this, R.string.vpn_error_detail, Toast.LENGTH_LONG).show()
    }

    private val alwaysOnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) openAlwaysOnSettings(requestConsent = false)
        else Toast.makeText(this, R.string.vpn_consent_needed, Toast.LENGTH_LONG).show()
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { prepareVpn() }

    private val backgroundLocationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshAndroidState()
        refreshVpnIfRunning()
    }

    private val locationSettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refreshAndroidState()
        continueWifiAction(AppState.snapshot.value.wifiLocationReady)
    }

    private val wifiPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        refreshAndroidState()
        continueWifiAction(grants[Manifest.permission.ACCESS_FINE_LOCATION] == true)
    }

    private val dnsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = refreshAndroidState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pendingWifiAction = savedInstanceState?.getString("pendingWifiAction") ?: "exempt"
        @Suppress("DEPRECATION")
        pendingNetwork = savedInstanceState?.getParcelable<Network>("pendingNetwork")
        settings = UserSettings(this)
        settings.current().let {
            BlockedLog.enabled = it.rememberBlocked
            org.dnsbunker.android.core.AdvancedStats.setEnabled(it.advancedStats)
        }
        if (Build.VERSION.SDK_INT >= 28) {
            for (key in listOf("private_dns_mode", "private_dns_specifier")) {
                runCatching { contentResolver.registerContentObserver(Settings.Global.getUriFor(key), false, dnsObserver) }
            }
        }
        val actions = ScreenActions(
            toggleProtection = ::toggleProtection,
            reconnect = { sendVpn(DnsVpnService.ACTION_RECONNECT) },
            setPadding = { enabled -> change { it.copy(ednsPaddingEnabled = enabled) } },
            setWatchdog = { enabled -> change { it.copy(watchdogEnabled = enabled) } },
            setSplitDns = { enabled -> change { if (it.proxy == null) it.copy(splitDnsEnabled = enabled) else it } },
            setRouterDns = { enabled -> change {
                if (it.proxy == null && it.splitDnsEnabled) it.copy(allowLocalPlaintext = enabled) else it
            } },
            setInterception = { enabled -> change { it.copy(interceptPublicDns = enabled) } },
            addExemptWifi = { addCurrentWifi("exempt") },
            removeExemptWifi = { name -> change { it.copy(exemptSsids = it.exemptSsids - name) } },
            addTrustedWifi = { addCurrentWifi("trusted") },
            removeTrustedWifi = { name -> change { it.copy(trustedLocalDnsSsids = it.trustedLocalDnsSsids - name) } },
            openBatterySettings = {
                if (Build.VERSION.SDK_INT >= 23) {
                    launch(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } else {
                    launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")), Intent(Settings.ACTION_SETTINGS))
                }
            },
            openPrivateDnsSettings = { launch(Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS)) },
            openCaptivePortal = { launch(Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS)) },
            openLocationSettings = {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
                        Intent(Settings.ACTION_APPLICATION_SETTINGS))
                } else {
                    launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS), Intent(Settings.ACTION_SETTINGS))
                }
            },
            allowBackgroundLocation = background@{
                val profile = settings.current()
                val exempt = profile.exemptSsids.isNotEmpty() && !AppState.snapshot.value.lockdown
                val trusted = profile.splitDnsEnabled && profile.allowLocalPlaintext && profile.trustedLocalDnsSsids.isNotEmpty()
                if (profile.proxy != null || (!exempt && !trusted)) return@background
                if (Build.VERSION.SDK_INT >= 30) {
                    launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
                        Intent(Settings.ACTION_APPLICATION_SETTINGS))
                } else if (Build.VERSION.SDK_INT == 29) {
                    backgroundLocationPermission.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }
            },
            setAutoUpdate = { enabled -> change { it.copy(updateCheck = enabled) }; if (enabled) checkUpdates(force = true) },
            checkUpdates = { checkUpdates(force = true) },
            installUpdate = ::installUpdate,
            openDateSettings = { launch(Intent(Settings.ACTION_DATE_SETTINGS), Intent(Settings.ACTION_SETTINGS)) },
            openVpnSettings = { openAlwaysOnSettings() },
            openLockdownSettings = ::openLockdownSettings,
            runDiagnostics = { sendVpn(DnsVpnService.ACTION_DIAGNOSTICS) },
            pause = { minutes -> sendVpn(DnsVpnService.ACTION_PAUSE, minutes) },
            resume = { sendVpn(DnsVpnService.ACTION_RESUME) },
            setExcludedApps = { apps -> change { it.withExclusions(apps) } },
            setCompatibilityApps = { apps -> change { it.copy(compatibilityApps = apps) } },
            setTransportSelection = { selection ->
                if (selection.compatible(settings.proxy() != null, org.dnsbunker.android.core.NativeQuic.available)) {
                    change { it.copy(transportSelection = selection) }
                } else {
                    Toast.makeText(this, R.string.transport_picker_required, Toast.LENGTH_LONG).show()
                }
            },
            setAdvancedStats = { enabled ->
                org.dnsbunker.android.core.AdvancedStats.setEnabled(enabled)
                settings.update { it.copy(advancedStats = enabled) }
            },
            setRememberBlocked = { enabled -> BlockedLog.enabled = enabled; change { it.copy(rememberBlocked = enabled) } },
            setCaptiveAuto = { enabled -> change { it.copy(captiveAuto = enabled) } },
            setAndroidAuto = { enabled -> change { it.withAndroidAuto(enabled) } },
            setProxy = { proxy ->
                if (AppState.snapshot.value.updateState.busy) {
                    Toast.makeText(this, R.string.proxy_busy, Toast.LENGTH_LONG).show()
                } else if (proxy != null && !settings.current().transportSelection.compatible(true)) {
                    Toast.makeText(this, R.string.transport_picker_proxy_blocked, Toast.LENGTH_LONG).show()
                } else {
                    pendingNetwork = null
                    cancelWifiLookup()
                    change { it.copy(proxy = proxy) }
                }
            },
            openOrbot = {
                val intent = packageManager.getLaunchIntentForPackage(AppProxy.ORBOT_PACKAGE)
                if (intent != null) launch(intent)
                else launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://orbot.app/")))
            },
            setAllowBypass = { enabled -> change {
                if (it.proxy == null && !AppState.snapshot.value.lockdown) it.copy(allowBypass = enabled) else it
            } },
            setFallback = { mode, servers -> change { it.copy(fallbackMode = mode, fallbackServers = servers) } },
            testFallback = { servers -> testServers(servers, exception = false) },
            setDomainRules = { rules -> change { it.copy(domainRules = rules) } },
            testExceptionServer = { server -> testServers(listOf(server), exception = true) },
            setAppBlocks = { blocks -> change { it.copy(appBlocks = blocks) } },
            setDnsBooster = { enabled -> change { it.copy(dnsBooster = enabled) } },
            setBlocklistOptions = { options -> settings.update { it.copy(blocklists = options) } },
        )
        setContent {
            val status by AppState.snapshot.collectAsStateWithLifecycle()
            val preferences by settings.value.collectAsStateWithLifecycle()
            DnsBunkerTheme { DnsBunkerScreen(status = status, preferences = preferences, actions = actions) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        Updater.foreground = true
        if (settings.current().proxy != null) {
            pendingNetwork = null
            cancelWifiLookup()
        }
        refreshAndroidState()
        if (AppState.snapshot.value.updateState == UpdateState.NEEDS_PERMISSION && Updater.canInstall(this)) {
            AppState.update { if (it.updateState == UpdateState.NEEDS_PERMISSION) it.copy(updateState = UpdateState.AVAILABLE) else it }
        }
        Updater.resumeConfirmation(this)?.let { confirm ->
            try { startActivity(confirm) } catch (_: Exception) { AppState.update { it.copy(updateState = UpdateState.FAILED) } }
        }
        checkUpdates(force = intent?.getBooleanExtra(DnsVpnService.EXTRA_CHECK_UPDATE, false) == true)
        intent?.removeExtra(DnsVpnService.EXTRA_CHECK_UPDATE)
        refreshVpnIfRunning()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingWifiAction", pendingWifiAction)
        outState.putParcelable("pendingNetwork", pendingNetwork)
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        cancelWifiLookup()
        Updater.foreground = false
        super.onPause()
    }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(dnsObserver)
        super.onDestroy()
    }

    private fun refreshAndroidState() {
        val power = getSystemService(POWER_SERVICE) as PowerManager
        val privateDns = PrivateDns.active(this)
        val locked = PrivateDns.lockdownSetting(this)
        val host = if (privateDns) runCatching { Settings.Global.getString(contentResolver, "private_dns_specifier") }.getOrNull()?.trim()?.lowercase() else null
        val location = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
            LocationManagerCompat.isLocationEnabled(getSystemService(LOCATION_SERVICE) as LocationManager)
        val background = Build.VERSION.SDK_INT < 29 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        AppState.update { it.copy(batteryExempt = Build.VERSION.SDK_INT < 23 || power.isIgnoringBatteryOptimizations(packageName),
            lockdown = locked ?: (it.status != ProtectionStatus.OFF && it.lockdown), privateDnsStrict = privateDns, privateDnsHost = host, wifiLocationReady = location, backgroundLocation = background) }
    }

    private fun checkUpdates(force: Boolean) {
        val preferences = settings
        Updater.scope.launch { Updater.check(preferences, force) }
    }

    private fun installUpdate() {
        val state = AppState.snapshot.value
        if (state.updateState.busy) return
        val release = Updater.available ?: return checkUpdates(force = true)
        val allowed = Updater.canInstall(this)
        val next = if (allowed) UpdateState.DOWNLOADING else UpdateState.NEEDS_PERMISSION
        while (true) {
            val current = AppState.snapshot.value
            if (current.updateState.busy || current.updateVersion != release.version || Updater.available !== release) return
            if (AppState.snapshot.compareAndSet(current, current.copy(updateState = next))) break
        }
        if (!allowed) {
            launch(Updater.installPermissionIntent(this), Intent(Settings.ACTION_SECURITY_SETTINGS))
            return
        }
        val context = applicationContext
        Updater.scope.launch {
            try {
                val apk = Updater.download(context, release)
                AppState.update { it.copy(updateState = UpdateState.INSTALLING) }
                Updater.install(context, apk)
            } catch (c: CancellationException) { throw c } catch (_: Exception) {
                AppState.update { it.copy(updateState = UpdateState.FAILED) }
            }
        }
    }

    private fun testServers(servers: List<String>, exception: Boolean) {
        val status = AppState.snapshot.value
        if (!status.canDiagnose || status.fallbackTesting) return
        ContextCompat.startForegroundService(this, Intent(this, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_TEST_FALLBACK)
            .putExtra(DnsVpnService.EXTRA_SERVERS, servers.toTypedArray()).putExtra(DnsVpnService.EXTRA_EXCEPTION, exception))
    }

    private fun change(transform: (DnsSettings) -> DnsSettings) {
        settings.update(transform)
        refreshVpnIfRunning()
    }

    private fun launch(vararg intents: Intent) {
        for (intent in intents) {
            try {
                startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_LONG).show()
    }

    internal fun openLockdownSettings() {
        if (Build.VERSION.SDK_INT >= 24) launch(Intent(Settings.ACTION_VPN_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS))
    }

    internal fun openAlwaysOnSettings(requestConsent: Boolean = true) {
        if (Build.VERSION.SDK_INT < 24 || privateDnsConflict()) return
        try {
            val consent = VpnService.prepare(this)
            when {
                consent == null -> openLockdownSettings()
                requestConsent -> alwaysOnConsent.launch(consent)
                else -> Toast.makeText(this, R.string.vpn_consent_needed, Toast.LENGTH_LONG).show()
            }
        } catch (_: RuntimeException) {
            Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    private fun toggleProtection() {
        val status = AppState.snapshot.value.status
        if (status == ProtectionStatus.OFF || status == ProtectionStatus.ERROR) requestVpn()
        else sendVpn(DnsVpnService.ACTION_STOP)
    }

    private fun privateDnsConflict(): Boolean {
        if (!PrivateDns.active(this)) return false
        refreshAndroidState()
        Toast.makeText(this, R.string.private_dns_body, Toast.LENGTH_LONG).show()
        launch(Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        return true
    }

    private fun requestVpn() {
        if (privateDnsConflict()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else prepareVpn()
    }

    internal fun prepareVpn(requestConsent: Boolean = true) {
        if (privateDnsConflict()) return
        try {
            val intent = VpnService.prepare(this)
            when {
                intent == null -> sendVpn(DnsVpnService.ACTION_START)
                requestConsent -> vpnConsent.launch(intent)
                else -> Toast.makeText(this, R.string.vpn_error_detail, Toast.LENGTH_LONG).show()
            }
        } catch (_: RuntimeException) {
            AppState.update { it.copy(status = ProtectionStatus.ERROR, detail = getString(R.string.vpn_error_detail)) }
        }
    }

    private fun sendVpn(action: String, minutes: Int = 0) {
        val intent = Intent(this, DnsVpnService::class.java).setAction(action).putExtra(DnsVpnService.EXTRA_MINUTES, minutes)
        if (action == DnsVpnService.ACTION_STOP) startService(intent)
        else ContextCompat.startForegroundService(this, intent)
    }

    private fun refreshVpnIfRunning() {
        val status = AppState.snapshot.value.status
        if (status == ProtectionStatus.OFF || status == ProtectionStatus.ERROR && !settings.protectionWanted()) return
        sendVpn(DnsVpnService.ACTION_REFRESH)
    }

    @Suppress("DEPRECATION")
    private fun currentWifiNetwork(): Network? {
        val manager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        return runCatching {
            val network = manager.allNetworks.singleOrNull {
                val caps = manager.getNetworkCapabilities(it) ?: return@singleOrNull false
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            } ?: return@runCatching null
            val caps = manager.getNetworkCapabilities(network) ?: return@runCatching null
            network.takeIf {
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    (Build.VERSION.SDK_INT < 23 || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL))
            }
        }.getOrNull()
    }

    private fun canAddWifi(action: String): Boolean {
        val profile = settings.current()
        if (profile.proxy != null) return false
        return when (action) {
            "trusted" -> profile.splitDnsEnabled && profile.allowLocalPlaintext
            "exempt" -> !AppState.snapshot.value.lockdown
            else -> false
        }
    }

    private fun continueWifiAction(allowed: Boolean) {
        val original = pendingNetwork ?: return
        pendingNetwork = null
        if (allowed) addCurrentWifi(pendingWifiAction, original)
        else saveWifi(pendingWifiAction, null)
    }

    private fun addCurrentWifi(action: String, expected: Network? = null) {
        cancelWifiLookup()
        if (!canAddWifi(action)) return
        val original = currentWifiNetwork() ?: return saveWifi(action, null)
        if (expected != null && original != expected) return saveWifi(action, null)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            pendingWifiAction = action
            pendingNetwork = original
            wifiPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        if (!LocationManagerCompat.isLocationEnabled(getSystemService(LOCATION_SERVICE) as LocationManager)) {
            pendingWifiAction = action
            pendingNetwork = original
            Toast.makeText(this, R.string.wifi_needs_location, Toast.LENGTH_LONG).show()
            try {
                locationSettings.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                pendingNetwork = null
                launch(Intent(Settings.ACTION_SETTINGS), Intent(Settings.ACTION_APPLICATION_SETTINGS))
            } catch (_: SecurityException) {
                pendingNetwork = null
                launch(Intent(Settings.ACTION_SETTINGS))
            }
            return
        }
        if (Build.VERSION.SDK_INT < 31) {
            val name = readWifiName()
            if (name != null) saveWifi(action, name.takeIf { original == currentWifiNetwork() })
            else wifiHandler.postDelayed({ saveWifi(action, readWifiName()?.takeIf { original == currentWifiNetwork() }) }, 1000)
            return
        }
        val manager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (wifiLookup !== this) return
                val ssid = WifiPolicy.normalizeSsid((caps.transportInfo as? WifiInfo)?.ssid) ?: return
                if (network != original || network != currentWifiNetwork()) return
                cancelWifiLookup()
                saveWifi(action, ssid)
            }
        }
        wifiLookup = callback
        try {
            manager.registerNetworkCallback(request, callback, wifiHandler)
            wifiHandler.postDelayed({
                if (wifiLookup !== callback) return@postDelayed
                cancelWifiLookup()
                saveWifi(action, readWifiName()?.takeIf { original == currentWifiNetwork() })
            }, 2000)
        } catch (_: RuntimeException) {
            cancelWifiLookup()
            saveWifi(action, null)
        }
    }

    private fun cancelWifiLookup() {
        wifiHandler.removeCallbacksAndMessages(null)
        val callback = wifiLookup ?: return
        wifiLookup = null
        val manager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        runCatching { manager.unregisterNetworkCallback(callback) }
    }

    @Suppress("DEPRECATION")
    private fun readWifiName(): String? = runCatching {
        val wifi = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager
        WifiPolicy.normalizeSsid(wifi?.connectionInfo?.ssid)
    }.getOrNull()

    private fun saveWifi(action: String, name: String?) {
        if (!canAddWifi(action)) return
        if (name == null) {
            Toast.makeText(this, R.string.wifi_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        if (action == "trusted") change { it.copy(trustedLocalDnsSsids = it.trustedLocalDnsSsids + name) }
        else change { it.copy(exemptSsids = it.exemptSsids + name) }
    }
}
