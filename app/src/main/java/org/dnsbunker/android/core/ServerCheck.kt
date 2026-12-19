package org.dnsbunker.android.core

import android.net.Network
import android.net.VpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.Closeable
import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit

object ServerCheck {
    const val STATUS_URL = "https://dnsbunker.org/app-status.json"

    internal suspend fun <T> cancellableCheck(block: (PendingConnections) -> T): T = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { continuation ->
            val pending = PendingConnections()
            continuation.invokeOnCancellation { pending.close() }
            if (continuation.isActive) continuation.resumeWith(runCatching { pending.use(block) })
        }
    }

    internal suspend fun run(service: VpnService, network: Network, online: Boolean, proxy: AppProxy?, current: () -> Boolean): Pair<ServerStatus, String?> = cancellableCheck { pending ->
        if (!online || !current()) return@cancellableCheck ServerStatus.NO_INTERNET to null
        val sockets = ProtectedSockets(service, network, proxy)
        val reachable = proxy != null || DnsEndpoint.addresses.any { address ->
            if (!current()) return@cancellableCheck ServerStatus.UNREACHABLE to null
            runCatching { pending.track(sockets.newSocket()).use { it.connect(InetSocketAddress(address, 443), 3000) }; true }.getOrDefault(false)
        }
        if (!reachable || !current()) return@cancellableCheck ServerStatus.UNREACHABLE to null
        val body = runCatching { fetch(sockets, pending) }.getOrElse { return@cancellableCheck ServerStatus.UNREACHABLE to null }
        ServerStatus.DNS_FAILING to body?.let(::message)
    }

    private fun fetch(sockets: ProtectedSockets, pending: PendingConnections): String? {
        val client = OkHttpClient.Builder().socketFactory(sockets.factory()).proxy(Proxy.NO_PROXY)
            .connectionSpecs(listOf(ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS).tlsVersions(*tlsVersions()).build()))
            .apply { if (Trust.needsBundledRoots) sslSocketFactory(Trust.socketFactory, Trust.trustManager) }
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    if (hostname != DnsEndpoint.HOST) throw UnknownHostException("Unapproved host")
                    return sockets.dnsBunkerTargets(ipIdentity = false)
                }
            })
            .connectTimeout(3, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS).callTimeout(6, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).build()
        val call = client.newCall(Request.Builder().url(STATUS_URL).header("Accept", "application/json").build())
        pending.track(Closeable { call.cancel(); client.connectionPool.evictAll() })
        call.execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) throw java.io.IOException("Status ${response.code}")
            return response.body?.byteStream()?.let { DnsWire.readBounded(it, 8192).toString(Charsets.UTF_8) }
        }
    }

    fun message(json: String, language: String = Locale.getDefault().language): String? = runCatching {
        val messages = JSONObject(json).optJSONObject("message") ?: return@runCatching null
        val text = messages.optString(language).ifBlank { messages.optString("en") }
        text.replace(Regex("[\\p{Cntrl}&&[^\\n]]"), "").trim().take(500).ifBlank { null }
    }.getOrNull()
}
