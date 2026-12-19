package org.dnsbunker.android.core

import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.internal.tls.OkHostnameVerifier
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket

enum class FallbackMode(val key: String) {
    KILLSWITCH("killswitch"), SYSTEM("system"), CUSTOM("custom");
    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: KILLSWITCH }
}

enum class FallbackKind(val label: String, val scheme: String, val defaultPort: Int) {
    DOH("DoH", "https", 443), DOH3("DoH/3", "h3", 443), DOT("DoT", "tls", 853), DOQ("DoQ", "quic", 853);

    val supportsProxy: Boolean get() = this == DOH || this == DOT
}

enum class FallbackPreset(val provider: String, val host: String) {
    ROOT("HaGeZi", "root.hagezi.org"),
    WURZN("HaGeZi", "wurzn.hagezi.org"),
    JUURI("HaGeZi", "juuri.hagezi.org"),
    ROBIN_GROPPE("Robin Groppe", "dns.rbn.gr");

    val spec = "https://$host/dns-query"

    fun toggle(servers: List<String>): List<String> = when {
        spec in servers -> servers - spec
        servers.size >= FallbackServer.LIMIT -> servers
        else -> servers + spec
    }
}

data class FallbackServer(val kind: FallbackKind, val host: String, val port: Int, val path: String) {
    val literal: InetAddress? = localLiteral(host)
    val spec: String get() {
        val shownHost = if (':' in host) "[$host]" else host
        val shownPort = if (port == kind.defaultPort) "" else ":$port"
        val shownPath = if (kind == FallbackKind.DOH || kind == FallbackKind.DOH3) path else ""
        return "${kind.scheme}://$shownHost$shownPort$shownPath"
    }
    val label: String get() = "$host (${kind.label})"

    companion object {
        const val LIMIT = 5

        private fun localLiteral(text: String): InetAddress? {
            val address = if (':' in text) {
                if (!text.all { it in '0'..'9' || it in 'a'..'f' || it == '.' || it == ':' }) return null
                runCatching { InetAddress.getByName(text) }.getOrNull() ?: return null
            } else {
                parseIpv4Literal(text) ?: return null
            }
            return address.takeUnless { it.isLoopbackAddress || it.isAnyLocalAddress || it.isMulticastAddress }
        }

        private fun validHost(host: String): Boolean {
            if (':' in host || host.all { it.isDigit() || it == '.' }) return localLiteral(host) != null
            if (host.isEmpty() || host.length > 253) return false
            return host.split('.').all { label ->
                label.isNotEmpty() && label.length <= 63 && !label.startsWith('-') && !label.endsWith('-') &&
                    label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
            }
        }

        fun parse(text: String): FallbackServer? = runCatching {
            val uri = URI(text.trim())
            val kind = FallbackKind.entries.firstOrNull { it.scheme == uri.scheme?.lowercase(Locale.ROOT) } ?: return null
            if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
            val host = (uri.host ?: return null).trim('[', ']').lowercase(Locale.ROOT)
            if (!validHost(host)) return null
            val port = if (uri.port == -1) kind.defaultPort else uri.port
            if (port !in 1..65535) return null
            val rawPath = uri.rawPath.orEmpty()
            val path = when (kind) {
                FallbackKind.DOH, FallbackKind.DOH3 -> rawPath.ifEmpty { "/dns-query" }
                else -> if (rawPath.isEmpty() || rawPath == "/") "" else return null
            }
            if (path.length > 256 || path.any { it <= ' ' || it == '\u007f' }) return null
            FallbackServer(kind, host, port, path)
        }.getOrNull()
    }
}

class FallbackResolver(private val service: VpnService, private val network: Network, private val servers: List<FallbackServer>, private val proxy: AppProxy? = null) : Closeable {
    private val sockets = ProtectedSockets(service, network, proxy)
    private val bootstrap = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()
    private val connecting = PendingConnections()
    private val dotLocks = ConcurrentHashMap<FallbackServer, Mutex>()
    private val dotConnections = ConcurrentHashMap<FallbackServer, SSLSocket>()
    private val quicSessions = ConcurrentHashMap<String, Pair<DatagramSocket, Long>>()
    @Volatile private var closed = false

    private val httpClient = lazy {
        OkHttpClient.Builder()
            .socketFactory(object : SocketFactory() {
                override fun createSocket(): Socket = sockets.newSocket()
                override fun createSocket(host: String, port: Int): Socket = throw UnknownHostException(host)
                override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket = throw UnknownHostException(host)
                override fun createSocket(host: InetAddress, port: Int): Socket = sockets.newSocket().also { it.connect(InetSocketAddress(host, port), 3000) }
                override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket =
                    sockets.newSocket(local, localPort).also { it.connect(InetSocketAddress(host, port), 3000) }
            })
            .connectionSpecs(listOf(ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS).tlsVersions(*tlsVersions()).build()))
            .apply { if (Trust.needsBundledRoots) sslSocketFactory(Trust.socketFactory, Trust.trustManager) }
            .proxy(Proxy.NO_PROXY)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val server = servers.firstOrNull { it.host == hostname } ?: throw UnknownHostException("Unapproved host")
                    return addresses(server)
                }
            })
            .connectTimeout(3, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).callTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).build()
    }
    private val http by httpClient

    private fun addresses(server: FallbackServer): List<InetAddress> {
        server.literal?.let { return listOf(it) }
        if (proxy != null) return AppProxy.remoteDns.lookup(server.host)
        val now = System.nanoTime()
        bootstrap[server.host]?.takeIf { now - it.first < 300_000_000_000L }?.let { return it.second }
        val found = network.getAllByName(server.host).filter { !it.isLoopbackAddress && !it.isAnyLocalAddress && !it.isMulticastAddress }
        if (found.isEmpty()) throw UnknownHostException(server.host)
        bootstrap[server.host] = now to found
        return found
    }

    suspend fun resolve(query: ByteArray): ByteArray = resolveWithServer(query).first

    suspend fun resolveWithServer(query: ByteArray): Pair<ByteArray, String> {
        var last: Exception? = null
        for (server in servers) {
            if (proxy != null && !server.kind.supportsProxy) continue
            if (closed) throw IOException("Fallback closed")
            try {
                val answer = withContext(Dispatchers.IO) {
                    when (server.kind) {
                        FallbackKind.DOH -> doh(server, query)
                        FallbackKind.DOT -> dot(server, query)
                        FallbackKind.DOH3 -> quic(server, 1, query)
                        FallbackKind.DOQ -> quic(server, 0, query)
                    }
                }
                if (!DnsWire.validResponse(query, answer)) throw IOException("Invalid fallback answer")
                if (closed) throw IOException("Fallback closed")
                return answer to server.label
            } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (e: Exception) { last = e }
        }
        throw IOException("No fallback server answered", last)
    }

    private fun doh(server: FallbackServer, query: ByteArray): ByteArray {
        val host = if (':' in server.host) "[${server.host}]" else server.host
        val url = "https://$host:${server.port}${server.path}"
        val request = Request.Builder().url(url).header("Accept", "application/dns-message")
            .post(query.toRequestBody("application/dns-message".toMediaType())).build()
        val call = synchronized(this) {
            if (closed) throw IOException("Fallback closed")
            http.newCall(request)
        }
        val cancellation = connecting.track(Closeable { call.cancel() })
        try {
            call.execute().use { response ->
                if (response.code != 200) throw IOException("Fallback DoH ${response.code}")
                val body = response.body ?: throw IOException("Fallback DoH body")
                if (body.contentType()?.toString()?.substringBefore(';') != "application/dns-message") throw IOException("Fallback DoH media")
                return DnsWire.readBounded(body.byteStream())
            }
        } finally {
            connecting.release(cancellation)
        }
    }

    private suspend fun dot(server: FallbackServer, query: ByteArray): ByteArray {
        val lock = dotLocks.getOrPut(server) { Mutex() }
        return lock.withLock {
            var answer: ByteArray? = null
            for (attempt in 0..1) {
                try {
                    val socket = dotConnections[server]?.takeUnless { it.isClosed } ?: connectDot(server).also {
                        synchronized(this@FallbackResolver) {
                            if (closed) {
                                it.close()
                                throw IOException("Fallback closed")
                            }
                            dotConnections[server] = it
                        }
                    }
                    DataOutputStream(socket.outputStream).apply { writeShort(query.size); write(query); flush() }
                    val input = DataInputStream(socket.inputStream)
                    val n = input.readUnsignedShort()
                    if (n !in 12..65535) throw IOException("Fallback DoT size")
                    answer = ByteArray(n).also { input.readFully(it) }
                    break
                } catch (e: IOException) {
                    dotConnections.remove(server)?.let { runCatching { it.close() } }
                    if (attempt == 1 || closed) throw e
                }
            }
            answer ?: throw IOException("Fallback DoT")
        }
    }

    private fun connectDot(server: FallbackServer): SSLSocket {
        if (closed) throw IOException("Fallback closed")
        var last: IOException? = null
        for (address in addresses(server)) {
            if (closed) throw IOException("Fallback closed")
            val raw = connecting.track(sockets.newSocket())
            try {
                raw.connect(InetSocketAddress(address, server.port), 3000); raw.soTimeout = 4000
                val tls = Trust.socketFactory.createSocket(raw, server.host, server.port, true) as SSLSocket
                try {
                    tls.enabledProtocols = if (Build.VERSION.SDK_INT >= 29) arrayOf("TLSv1.3", "TLSv1.2")
                        else tls.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
                    val named = server.literal == null
                    if (Build.VERSION.SDK_INT >= 24) {
                        tls.sslParameters = tls.sslParameters.apply {
                            endpointIdentificationAlgorithm = "HTTPS"
                            serverNames = if (named) listOf(SNIHostName(server.host)) else emptyList()
                        }
                    } else if (named) {
                        runCatching { tls.javaClass.getMethod("setHostname", String::class.java).invoke(tls, server.host) }
                    }
                    tls.startHandshake()
                    if (!OkHostnameVerifier.verify(server.host, tls.session)) throw SSLPeerUnverifiedException("Fallback DoT certificate does not match ${server.host}")
                    return tls
                } catch (e: Exception) { tls.close(); throw e }
            } catch (e: IOException) {
                raw.close()
                last = e
            } catch (e: Exception) {
                raw.close()
                throw e
            } finally {
                connecting.release(raw)
            }
        }
        throw last ?: IOException("Fallback DoT unavailable")
    }

    private fun quic(server: FallbackServer, kind: Int, query: ByteArray): ByteArray {
        if (!NativeQuic.available) throw IOException("Native QUIC unavailable")
        var last: IOException? = null
        for (address in addresses(server)) {
            val ip = address.hostAddress ?: continue
            try {
                val handle = quicSession(server, ip)
                val data = NativeQuic.nativeQueryTimed(handle, kind, query, 3000)
                if (data.size < 29) throw IOException("QUIC timing envelope")
                return data.copyOfRange(17, data.size)
            } catch (e: IOException) { last = e }
        }
        throw last ?: IOException("Fallback QUIC unavailable")
    }

    @Synchronized private fun quicSession(server: FallbackServer, ip: String): Long {
        if (closed) throw IOException("Fallback closed")
        val key = "${server.spec}|$ip"
        quicSessions[key]?.let { return it.second }
        val socket = DatagramSocket(null)
        try {
            socket.bind(InetSocketAddress(InetAddress.getByName(if (InetAddress.getByName(ip) is Inet6Address) "::" else "0.0.0.0"), 0))
            if (!service.protect(socket)) throw IOException("Unable to protect QUIC socket")
            Compat.bind(network, socket)
            val fd = ParcelFileDescriptor.fromDatagramSocket(socket).detachFd()
            val peer = if (server.literal != null) ip else server.host
            val handle = NativeQuic.nativeCreateCustom(fd, ip, peer, NativeQuic.roots, server.port, server.path.ifEmpty { "/dns-query" })
            if (handle == 0L) throw IOException("Unable to initialize fallback QUIC")
            quicSessions[key] = socket to handle
            return handle
        } catch (e: Exception) { socket.close(); throw if (e is IOException) e else IOException(e) }
    }

    @Synchronized override fun close() {
        closed = true
        connecting.close()
        for (socket in dotConnections.values) runCatching { socket.close() }
        dotConnections.clear()
        for ((socket, handle) in quicSessions.values) { NativeQuic.nativeClose(handle); socket.close() }
        quicSessions.clear()
        if (httpClient.isInitialized()) runCatching { http.dispatcher.executorService.shutdown(); http.connectionPool.evictAll() }
    }
}
