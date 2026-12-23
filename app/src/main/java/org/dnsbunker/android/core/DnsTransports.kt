package org.dnsbunker.android.core

import android.net.Network
import android.os.Build
import android.net.VpnService
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.selects.select
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.*
import java.net.*
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.WeakHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import javax.net.SocketFactory
import javax.net.ssl.*

object DnsEndpoint {
    const val HOST = "dnsbunker.org"
    val fallback: List<InetAddress> = listOf(InetAddress.getByName("185.250.250.61"), InetAddress.getByName("2a0a:51c1:a:ea::"))
    @Volatile var addresses: List<InetAddress> = fallback
        private set
    @Volatile private var prefs: android.content.SharedPreferences? = null
    private const val BOOTSTRAP_MS = 10 * 60_000L
    private const val REFRESH_MS = 12 * 3_600_000L
    @Volatile private var lastBootstrap = -BOOTSTRAP_MS
    @Volatile var lastRefresh = 0L
        private set

    fun init(context: android.content.Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences("dnsbunker_endpoint", android.content.Context.MODE_PRIVATE)
        prefs = store
        lastRefresh = store.getLong("refreshed", 0)
        val saved = store.getString("addresses", null)?.split(',')?.mapNotNull { literal(it) }.orEmpty()
        if (saved.isNotEmpty()) addresses = select(saved + fallback)
    }

    internal fun refreshDue(now: Long, last: Long = lastRefresh): Boolean = last > now || now - last >= REFRESH_MS

    fun literal(text: String): InetAddress? {
        val value = text.trim()
        if (':' !in value) return parseIpv4Literal(value)?.takeIf(::usable)
        if (!value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == '.' || it == ':' }) return null
        return runCatching { InetAddress.getByName(value) }.getOrNull()?.takeIf(::usable)
    }

    fun usable(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress) return false
        val bytes = address.address
        val a = bytes[0].toInt() and 255
        val b = bytes[1].toInt() and 255
        return if (bytes.size == 4) {
            !(a == 0 || a == 10 || a == 127 || a >= 224 || (a == 100 && b in 64..127) || (a == 169 && b == 254) ||
                (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 198 && b in 18..19) ||
                (a == 192 && b == 0 && (bytes[2].toInt() and 255) in setOf(0, 2)))
        } else {
            a and 0xe0 == 0x20 && !(a == 0x20 && b == 0x01 && (bytes[2].toInt() and 255) == 0x0d && (bytes[3].toInt() and 255) == 0xb8)
        }
    }

    fun select(candidates: List<InetAddress>): List<InetAddress> {
        val unique = candidates.filter(::usable).distinctBy { it.hostAddress }
        val v4 = unique.filterIsInstance<Inet4Address>().take(2)
        val v6 = unique.filterIsInstance<Inet6Address>().take(2)
        return buildList { for (i in 0 until 2) { v4.getOrNull(i)?.let(::add); v6.getOrNull(i)?.let(::add) } }
    }

    fun trusted(found: List<InetAddress>): Boolean {
        val fresh = found.filter(::usable)
        if (fresh.isEmpty()) return false
        val next = select(fresh + fallback.filter { f -> fresh.none { it.javaClass == f.javaClass } })
        lastRefresh = System.currentTimeMillis()
        prefs?.edit()?.putString("addresses", fresh.joinToString(",") { it.hostAddress ?: "" })?.putLong("refreshed", lastRefresh)?.apply()
        if (next.map { it.hostAddress } == addresses.map { it.hostAddress }) return false
        addresses = next
        return true
    }

    internal fun bootstrap(service: VpnService, network: Network, pending: PendingConnections, current: () -> Boolean): Boolean {
        if (!current()) return false
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastBootstrap < BOOTSTRAP_MS) return false
        lastBootstrap = now
        val found = runCatching { network.getAllByName(HOST).toList() }.getOrDefault(emptyList())
        val sockets = ProtectedSockets(service, network)
        return adopt(found, current) { genuine(sockets, it, pending) }
    }

    internal fun adopt(found: List<InetAddress>, current: () -> Boolean = { true }, verify: (InetAddress) -> Boolean): Boolean {
        val known = (addresses + fallback).mapNotNull { it.hostAddress }.toSet()
        val usableFound = found.filter(::usable).distinctBy { it.hostAddress }
        val (trusted, candidates) = usableFound.partition { it.hostAddress?.let(known::contains) == true }
        val confirmed = trusted + candidates.take(4).filter {
            if (!current()) return false
            verify(it)
        }
        if (confirmed.isEmpty()) return false
        val next = select(confirmed + addresses + fallback)
        if (!current() || next.map { it.hostAddress } == addresses.map { it.hostAddress }) return false
        addresses = next
        return true
    }

    private fun genuine(sockets: ProtectedSockets, address: InetAddress, pending: PendingConnections): Boolean = runCatching {
        pending.track(sockets.newSocket()).use { raw ->
            raw.connect(InetSocketAddress(address, 443), 2000)
            raw.soTimeout = 3000
            (Trust.socketFactory.createSocket(raw, HOST, 443, true) as SSLSocket).use { tls ->
                if (Build.VERSION.SDK_INT >= 24) {
                    tls.sslParameters = tls.sslParameters.apply {
                        endpointIdentificationAlgorithm = "HTTPS"
                        serverNames = listOf(SNIHostName(HOST))
                    }
                } else runCatching { tls.javaClass.getMethod("setHostname", String::class.java).invoke(tls, HOST) }
                tls.startHandshake()
                Trust.verifyPeer(HOST, tls.session)
            }
        }
    }.getOrDefault(false)

    fun url(address: InetAddress) = "https://" + if (address is Inet6Address) "[${address.hostAddress}]/dns-query" else "${address.hostAddress}/dns-query"
}

class ProtectedSockets(private val service: VpnService, private val underlay: Network?, val proxy: AppProxy? = null) {
    fun dnsBunkerTargets(ipIdentity: Boolean): List<InetAddress> =
        if (proxy != null && !ipIdentity) AppProxy.remoteDns.lookup(DnsEndpoint.HOST) else DnsEndpoint.addresses

    fun newSocket(localAddress: InetAddress? = null, localPort: Int = 0): Socket = (proxy?.socket() ?: Socket()).also { socket ->
        try {
            val network = underlay ?: throw IOException("No physical network")
            socket.tcpNoDelay = true
            socket.bind(InetSocketAddress(localAddress, localPort))
            if (!service.protect(socket)) throw IOException("VpnService.protect failed")
            if (proxy?.endpoint?.address?.isLoopbackAddress != true) Compat.bind(network, socket)
        } catch (error: Exception) { socket.close(); throw error }
    }
    private fun connected(host: InetSocketAddress, local: InetAddress? = null, port: Int = 0): Socket {
        val socket = newSocket(local, port)
        try { socket.connect(host, 2000); return socket } catch (e: Exception) { socket.close(); throw e }
    }
    fun factory(): SocketFactory = object : SocketFactory() {
        override fun createSocket() = newSocket()
        private fun endpoint(host: String, port: Int): InetSocketAddress {
            val address = DnsEndpoint.addresses.firstOrNull { it.hostAddress == host }
                ?: throw UnknownHostException("Only literal DNSBunker addresses permitted")
            return InetSocketAddress(address, port)
        }
        override fun createSocket(host: String, port: Int) = connected(endpoint(host, port))
        override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int) = connected(endpoint(host, port), local, localPort)
        override fun createSocket(host: InetAddress, port: Int) = connected(InetSocketAddress(host, port))
        override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int) = connected(InetSocketAddress(host, port), local, localPort)
    }
}
internal fun tlsVersions(): Array<TlsVersion> =
    if (Build.VERSION.SDK_INT >= 29) arrayOf(TlsVersion.TLS_1_3) else arrayOf(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)

data class QueryTiming(val cold:Boolean, val setupMillis:Long, val elapsedMillis:Long)
data class DnsExchange(val answer:ByteArray,val timing:QueryTiming)

interface DnsTransport : Closeable {
    val name: String
    suspend fun query(message: ByteArray): ByteArray
    suspend fun exchange(message:ByteArray):DnsExchange {
        val start=System.nanoTime();val answer=query(message)
        return DnsExchange(answer,QueryTiming(false,0,(System.nanoTime()-start)/1_000_000))
    }
    override fun close() {}
}
class DnsOverHttps(sockets: ProtectedSockets, private val ipIdentity: Boolean = false) : DnsTransport {
    override val name = "DoH/2 · " + if (ipIdentity) "IP" else "SNI"
    private companion object {
        val DNS_MESSAGE = "application/dns-message".toMediaType()
        val HOST_URL = listOf("https://${DnsEndpoint.HOST}/dns-query".toHttpUrl())
    }
    @Volatile private var literalUrls: Pair<List<InetAddress>, List<HttpUrl>>? = null
    private fun urls(): List<HttpUrl> {
        if (!ipIdentity) return HOST_URL
        val addresses = DnsEndpoint.addresses
        literalUrls?.let { if (it.first === addresses) return it.second }
        return addresses.map { DnsEndpoint.url(it).toHttpUrl() }.also { literalUrls = addresses to it }
    }
    private val lifecycle=Any()
    @Volatile private var closed=false
    private val activeCalls: MutableSet<Call> = java.util.Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())
    private data class ConnectionAge(val born:Long,val setup:Long)
    private class Timing {val start=System.nanoTime();var connectStart=0L;var cold=false;var setup=0L}
    private val connections=WeakHashMap<Connection,ConnectionAge>()
    private val events=object:EventListener.Factory {
        override fun create(call:Call):EventListener=object:EventListener() {
            private val timing=call.request().tag(Timing::class.java)!!
            override fun connectStart(call:Call,inetSocketAddress:InetSocketAddress,proxy:Proxy){timing.connectStart=System.nanoTime();timing.cold=true}
            override fun connectEnd(call:Call,inetSocketAddress:InetSocketAddress,proxy:Proxy,protocol:Protocol?){timing.setup=(System.nanoTime()-timing.connectStart)/1_000_000}
            override fun connectionAcquired(call:Call,connection:Connection){
                synchronized(connections){
                    val age=connections.getOrPut(connection){ConnectionAge(System.nanoTime(),timing.setup)}
                    if(age.born>=timing.start){timing.cold=true;timing.setup=maxOf(timing.setup,age.setup)}
                }
            }
        }
    }
    private val http = OkHttpClient.Builder().eventListenerFactory(events).dispatcher(Dispatcher().apply{maxRequests=128;maxRequestsPerHost=64}).socketFactory(sockets.factory())
        .connectionSpecs(listOf(ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS).tlsVersions(*tlsVersions()).build()))
        .apply { if (Trust.needsBundledRoots) sslSocketFactory(Trust.socketFactory, Trust.trustManager) }
        .proxy(Proxy.NO_PROXY)
        .hostnameVerifier { host, session -> Trust.verifyPeer(host, session) }
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                if (hostname != DnsEndpoint.HOST) throw UnknownHostException("Unapproved bootstrap")
                return sockets.dnsBunkerTargets(ipIdentity)
            }
        }).connectTimeout(2,TimeUnit.SECONDS).readTimeout(3,TimeUnit.SECONDS).callTimeout(4,TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    private suspend fun queryUrl(url:HttpUrl,message:ByteArray):DnsExchange = suspendCancellableCoroutine { continuation ->
        val timing=Timing()
        val request=Request.Builder().tag(Timing::class.java,timing).url(url).header("Accept","application/dns-message")
            .post(message.toRequestBody(DNS_MESSAGE)).build()
        val call=http.newCall(request)
        synchronized(lifecycle) {
            if(closed) {continuation.resumeWithException(IOException("DoH closed"));return@suspendCancellableCoroutine}
            activeCalls.add(call)
        }
        continuation.invokeOnCancellation {call.cancel();activeCalls.remove(call)}
        call.enqueue(object:Callback {
            override fun onFailure(call:Call,e:IOException) {activeCalls.remove(call);continuation.resumeWithException(e)}
            override fun onResponse(call:Call,response:Response) {
                val result=runCatching {
                    response.use {
                        if(response.code!=200||response.protocol!=Protocol.HTTP_2)throw IOException("DoH/2 response rejected")
                        val body=response.body?:throw IOException("Missing DoH body")
                        if(body.contentType()?.toString()?.substringBefore(';')!="application/dns-message"||body.contentLength()>65535)throw IOException("DoH media or size")
                        val answer=DnsWire.readBounded(body.byteStream())
                        if(!DnsWire.validResponse(message,answer))throw IOException("Invalid DoH answer")
                        DnsExchange(answer,QueryTiming(timing.cold,timing.setup,(System.nanoTime()-timing.start)/1_000_000))
                    }
                }
                activeCalls.remove(call)
                continuation.resumeWith(result)

            }
        })
    }
    override suspend fun query(message: ByteArray): ByteArray = exchange(message).answer
    override suspend fun exchange(message:ByteArray):DnsExchange {
        return firstSuccess(urls().map {url->suspend {queryUrl(url,message)}})
    }
    override fun close() {
        synchronized(lifecycle){closed=true;for(call in activeCalls)call.cancel();activeCalls.clear()}
        http.dispatcher.cancelAll();http.connectionPool.evictAll();http.dispatcher.executorService.shutdown()
    }

}
internal class PendingConnections : Closeable {
    private val pending = mutableSetOf<Closeable>()
    private var closed = false

    @Synchronized fun <T : Closeable> track(resource: T): T {
        if (closed) {
            resource.close()
            throw IOException("Transport closed")
        }
        pending.add(resource)
        return resource
    }

    @Synchronized fun release(resource: Closeable) {
        pending.remove(resource)
    }

    override fun close() {
        val active = synchronized(this) {
            closed = true
            pending.toList().also { pending.clear() }
        }
        for (resource in active) runCatching { resource.close() }
    }
}

class DnsOverTls(private val sockets: ProtectedSockets, private val ipIdentity: Boolean = false) : DnsTransport {
    override val name = "DoT · " + if (ipIdentity) "IP" else "SNI"
    private val connecting = PendingConnections()
    private val session = DotSession(3_000, ::connect)
    @Volatile private var closed=false
    private fun connect(): SSLSocket {
        if(closed)throw IOException("DoT closed")
        var last: IOException? = null
        for (address in sockets.dnsBunkerTargets(ipIdentity)) {
            if (closed) throw IOException("DoT closed")
            val raw = connecting.track(sockets.newSocket())
            try {
                raw.connect(InetSocketAddress(address,853),2000);raw.soTimeout = 3000
                val peer = if (ipIdentity) address.hostAddress!! else DnsEndpoint.HOST
                val tls = Trust.socketFactory.createSocket(raw,peer,853,true) as SSLSocket
                try {
                    tls.enabledProtocols = if (Build.VERSION.SDK_INT >= 29) arrayOf("TLSv1.3")
                        else tls.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
                    if (Build.VERSION.SDK_INT >= 24) {
                        tls.sslParameters = tls.sslParameters.apply {
                            endpointIdentificationAlgorithm = "HTTPS"
                            serverNames = if (ipIdentity) emptyList() else listOf(SNIHostName(DnsEndpoint.HOST))
                        }
                    } else if (!ipIdentity) {
                        runCatching { tls.javaClass.getMethod("setHostname", String::class.java).invoke(tls, peer) }
                    }
                    tls.startHandshake()
                    if (!Trust.verifyPeer(peer, tls.session))
                        throw SSLPeerUnverifiedException("DoT certificate does not match $peer")
                    return tls
                } catch (e: Exception) { tls.close();throw e }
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
        throw last ?: IOException("DoT unavailable")
    }
    override suspend fun query(message: ByteArray): ByteArray = exchange(message).answer
    override suspend fun exchange(message:ByteArray):DnsExchange = withContext(Dispatchers.IO) { session.exchange(message) }
    override fun close() {
        closed = true
        connecting.close()
        session.close()
    }
}

data class ProtocolHealth(val name: String, val ready: Boolean, val latencyMillis: Long? = null,val setupMillis:Long?=null)
class DnsClient(private val service: VpnService, private val network: Network?, private val settings: DnsSettings,
    private val allowLocalDns: Boolean = false, transportOverride: List<DnsTransport>? = null,
    memoryKey: String? = null,
    networkSuffixes: List<String> = emptyList(),
    private val budgetMillis: Long = 6_000, private val attemptMillis: Long = 3_500,
    private val domainRules: () -> DomainRules = { settings.domainRules }, private val blocklists: suspend (String) -> Boolean = Blocklists::blocks,
    private val exceptionOverride: (suspend (ByteArray) -> ByteArray)? = null, private val exceptionMillis: Long = 2_500,
    private val onResult: (Boolean) -> Unit = {}) : Closeable {
    val networkHandle:Long?=network?.let(Compat::id)
    private val sockets = ProtectedSockets(service,network,settings.proxy)
    private val selection = settings.transportSelection
    private val proxied = settings.proxy != null
    private val backend = network?.takeIf {
        transportOverride == null && !proxied &&
            ("DoH/3" in selection.protocols || "DoQ" in selection.protocols) && NativeQuic.available
    }?.let { QuicBackend(service, it) }
    private val transports: List<DnsTransport> = transportOverride?.filter { transport ->
        val name = transport.name
        selection.allows(name.substringBefore(" · "), name.substringAfter(" · "), proxied)
    } ?: buildList {
        if (backend != null) {
            for (identity in TransportSelection.ALL_IDENTITIES) {
                if (selection.allows("DoH/3", identity, proxied)) add(QuicDnsTransport(backend, 1, identity == "IP"))
                if (selection.allows("DoQ", identity, proxied)) add(QuicDnsTransport(backend, 0, identity == "IP"))
            }
        }
        for (identity in TransportSelection.ALL_IDENTITIES) {
            if (selection.allows("DoH/2", identity, proxied)) add(DnsOverHttps(sockets, identity == "IP"))
        }
        for (identity in TransportSelection.ALL_IDENTITIES) {
            if (selection.allows("DoT", identity, proxied)) add(DnsOverTls(sockets, identity == "IP"))
        }
    }
    private val localZones = DnsPrivacyPolicy.localSuffixes(settings.splitDnsSuffixes, networkSuffixes)
    private val policy = TransportPolicy(memory = TransportMemory.slot(memoryKey))
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val shutdown = CompletableDeferred<Unit>()
    private val closed get() = shutdown.isCompleted
    @Volatile var lastTransport = "—"
        private set
    @Volatile private var resolvedAt: Long? = null
    fun resolvedSince(nanos: Long): Boolean = resolvedAt?.let { it - nanos >= 0 } == true
    fun startBackgroundProbes() {
        if (closed) return
        transports.filter { policy.needsProbe(it.name) }.forEach { transport ->
            scope.launch { probeTransport(transport.name) }
        }
    }
    fun transportNames() = transports.map { it.name }
    suspend fun probeTransport(name: String): Boolean {
        val transport = transports.firstOrNull { it.name == name } ?: return false
        if (closed) return false
        val query = DnsWire.pad(DnsWire.healthQuery())
        var setup:Long?=null;var warm:Long?=null
        val ready = try {
            val first=transport.exchange(query)
            if(first.timing.cold)setup=first.timing.setupMillis
            if(!DnsWire.healthyResponse(query,first.answer))false else {
                val second=transport.exchange(query)
                if(!second.timing.cold)warm=second.timing.elapsedMillis
                DnsWire.healthyResponse(query,second.answer)
            }
        } catch(c:CancellationException){throw c}catch(_:Exception){false}
        if (!closed) {
            if (ready) policy.success(name,warm?:Long.MAX_VALUE) else policy.failure(name)
            AppState.update { old -> if(closed) old else old.copy(protocolHealth = old.protocolHealth.filterNot { it.name == name } + ProtocolHealth(name,ready,warm.takeIf { ready },setup)) }
        }
        return ready
    }
    suspend fun resolve(originalMessage: ByteArray, recordMetrics: Boolean = true, app: (() -> AskingApp?)? = null): ByteArray {
        if (closed) throw IOException("DNS client closed")
        require(DnsWire.validQuery(originalMessage)) { "Invalid DNS query" }
        if (transports.isEmpty()) {
            if (recordMetrics) AppState.recordDnsFailure()
            throw IOException("No compatible DNS transport")
        }
        val start = System.nanoTime()
        val name = DnsWire.firstQuestionName(originalMessage)
        val rule = if (recordMetrics) domainRules().find(name) else null
        if (rule?.allows == false) return denied(originalMessage, DnsWire.BlockCategory.OWN, start, app)
        if (DnsPrivacyPolicy.isLocal(name,localZones)) {
            if (settings.proxy != null || !settings.splitDnsEnabled || !allowLocalDns || network == null) throw IOException("Local DNS not permitted")
            val answer = try {
                LocalSplitDns(service,network).resolve(originalMessage)
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (recordMetrics && !closed) AppState.recordDnsFailure()
                throw e
            }
            if (closed) throw IOException("Network changed")
            if (recordMetrics) AppState.recordQuery((System.nanoTime() - start) / 1_000_000, false, source = AdvancedStatsSource.ROUTER)
            return answer
        }
        if (!recordMetrics) return upstream(originalMessage, start, null, allowFallback = false)
        if (rule != null) exception(originalMessage, name, start, app)?.let { return it }
        else if (blocklists(name)) return denied(originalMessage, DnsWire.BlockCategory.LIST, start, app)
        val cached = DnsCache.lookup(originalMessage)
        if (cached != null && cached.fresh) {
            served(originalMessage, cached, start, app)
            return cached.response
        }
        if (cached == null) {
            val turn = CompletableDeferred<Unit>()
            val ahead = begin(originalMessage, turn)
            if (ahead != null) {
                ahead.await()
                if (closed) throw IOException("Network changed")
                DnsCache.lookup(originalMessage)?.takeIf { it.fresh }?.let {
                    served(originalMessage, it, start, app)
                    return it.response
                }
            }
            return try {
                upstream(originalMessage, start, null, allowFallback = true, app)
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                if (!closed) AppState.recordDnsFailure()
                throw e
            } finally { finish(originalMessage, turn) }
        }
        if (settings.dnsBooster) {
            renew(originalMessage)
            served(originalMessage, cached, start, app)
            return cached.response
        }
        val claim = java.util.concurrent.atomic.AtomicBoolean(false)
        val refresh = scope.async { upstream(originalMessage, start, claim, allowFallback = false, app) }
        val fresh = withTimeoutOrNull(1_800) {
            try { refresh.await() } catch (c: CancellationException) { if (!refresh.isCancelled) throw c; null } catch (_: Exception) { null }
        }
        currentCoroutineContext().ensureActive()
        if (closed) throw IOException("Network changed")
        if (fresh != null) return fresh
        if (claim.compareAndSet(false, true)) served(originalMessage, cached, start, app)
        return cached.response
    }
    private val underway = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private fun begin(query: ByteArray, turn: CompletableDeferred<Unit>): CompletableDeferred<Unit>? =
        DnsCache.key(query)?.let { underway.putIfAbsent(it, turn) }
    private fun finish(query: ByteArray, turn: CompletableDeferred<Unit>) {
        DnsCache.key(query)?.let { underway.remove(it, turn) }
        turn.complete(Unit)
    }
    private fun renew(query: ByteArray) {
        val turn = CompletableDeferred<Unit>()
        if (begin(query, turn) != null) return
        val done = java.util.concurrent.atomic.AtomicBoolean(true)
        scope.launch {
            try { upstream(query, System.nanoTime(), done, allowFallback = false) }
            catch (c: CancellationException) { throw c } catch (_: Exception) { }
        }.invokeOnCompletion { finish(query, turn) }
    }
    private fun served(query: ByteArray, hit: DnsCache.Hit, start: Long, app: (() -> AskingApp?)?) {
        AppState.recordQuery((System.nanoTime() - start) / 1_000_000, hit.category != DnsWire.BlockCategory.NONE, hit.category, cached = true)
        logBlocked(query, hit.category, app)
    }
    private fun denied(query: ByteArray, category: DnsWire.BlockCategory, start: Long, app: (() -> AskingApp?)?): ByteArray {
        AppState.recordQuery((System.nanoTime() - start) / 1_000_000, true, category, source = AdvancedStatsSource.RULES)
        logBlocked(query, category, app)
        return DnsWire.nxdomain(query)
    }
    private fun logBlocked(query: ByteArray, category: DnsWire.BlockCategory, app: (() -> AskingApp?)?) {
        if (BlockedLog.enabled && category != DnsWire.BlockCategory.NONE)
            BlockedLog.record(DnsWire.firstQuestionName(query), category, app = app?.invoke())
    }
    private suspend fun exception(query: ByteArray, name: String, start: Long, app: (() -> AskingApp?)?): ByteArray? {
        if (exceptionOverride == null && (network == null || !settings.answersExceptions)) return null
        val cached = DnsCache.lookup(query)?.takeIf { it.category == DnsWire.BlockCategory.NONE }
        if (cached == null || !cached.fresh) {
            val request = scope.async {
                val answer = askExceptionServer(query)
                if (DnsWire.responseCode(answer) !in setOf(0, 3)) throw IOException("Exception server refused")
                if (domainRules().find(name)?.allows == true) DnsCache.store(query, answer)
                answer
            }
            val answer = if (cached != null && settings.dnsBooster) null else withTimeoutOrNull(exceptionMillis) {
                try { request.await() } catch (c: CancellationException) { if (!request.isCancelled) throw c; null } catch (_: Exception) { null }
            }
            currentCoroutineContext().ensureActive()
            if (closed) throw IOException("Network changed")
            if (answer != null) {
                val category = DnsWire.blockCategory(answer)
                AppState.recordQuery((System.nanoTime() - start) / 1_000_000, category != DnsWire.BlockCategory.NONE, category, source = AdvancedStatsSource.RULES)
                logBlocked(query, category, app)
                return answer
            }
        }
        if (cached == null) return null
        served(query, cached, start, app)
        return cached.response
    }
    private suspend fun upstream(originalMessage: ByteArray, start: Long, claim: java.util.concurrent.atomic.AtomicBoolean?, allowFallback: Boolean,
        app: (() -> AskingApp?)? = null): ByteArray {
        val recordMetrics = allowFallback || claim != null
        val fallback = allowFallback && fallbackConfigured
        if (fallback && System.nanoTime() < fallbackUntil) return fallbackDns(originalMessage, start)
        val outbound = if(settings.ednsPaddingEnabled) DnsWire.pad(originalMessage) else originalMessage
        val names = transportNames()
        val ordered = policy.order(names).ifEmpty { names.sortedBy { policy.state(it).retryAt } }
        val paused = policy.paused(names, ordered)
        var last: Exception? = null
        var clockError = false
        for (pair in ordered.chunked(2) + paused.chunked(2)) {
            if(closed)throw IOException("DNS client closed")
            val remaining = budgetMillis - (System.nanoTime()-start)/1_000_000
            if (remaining < if (pair.first() in ordered) 250 else attemptMillis) break
            val (name, exchange) = try { race(pair.first(), pair.getOrNull(1), outbound, remaining) }
                catch (c: CancellationException) { throw c }
                catch (e: RaceFailure) { last = e.cause as? Exception ?: e; if (e.clock) clockError = true; continue }
            val answer=exchange.answer
            if (closed) throw IOException("Network changed")
            val ms = (System.nanoTime()-start)/1_000_000
            policy.success(name,exchange.timing.elapsedMillis);lastTransport = name
            if (AppState.snapshot.value.clockWrong) AppState.update { it.copy(clockWrong = false) }
            fallbackUntil = 0L
            if (AppState.snapshot.value.fallbackActive) AppState.update { it.copy(fallbackActive = false, fallbackServer = null) }
            if (recordMetrics) DnsCache.store(originalMessage, answer)
            if (recordMetrics && DnsWire.resolved(answer)) {
                resolvedAt = System.nanoTime()
                onResult(true)
            }
            if (recordMetrics && (claim == null || claim.compareAndSet(false, true))) {
                if (AppState.snapshot.value.transport != name) AppState.update { it.copy(transport=name) }
                val category=DnsWire.blockCategory(answer)
                AppState.recordQuery(ms, category != DnsWire.BlockCategory.NONE, category, exchange.timing, transport = name)
                logBlocked(originalMessage, category, app)
            }
            return answer
        }
        if (closed) throw IOException("Network changed")
        if (clockError && android.provider.Settings.Global.getInt(service.contentResolver, android.provider.Settings.Global.AUTO_TIME, 1) == 0)
            AppState.update { it.copy(clockWrong = true) }
        if (recordMetrics) onResult(false)
        if (fallbackConfigured) fallbackUntil = System.nanoTime() + 30_000_000_000L
        if (fallback && !closed) return fallbackDns(originalMessage, start)
        throw IOException("No verified encrypted transport",last)
    }
    private class RaceFailure(cause: Exception?, val clock: Boolean) : IOException("No transport answered", cause)
    private suspend fun race(first: String, second: String?, outbound: ByteArray, remaining: Long): Pair<String, DnsExchange> {
        val timeout = minOf(remaining, attemptMillis)
        if (closed) throw IOException("DNS client closed")
        val results = Channel<Pair<String, Result<DnsExchange>>>(2)
        val retryImmediately = CompletableDeferred<Boolean>()
        val started = System.nanoTime()
        val hedge = policy.hedgeDelay(first)
        fun run(name: String, wait: Boolean) = scope.launch {
            if (wait && withTimeoutOrNull(hedge) { retryImmediately.await() } == false) return@launch
            val result = try {
                val transport = transports.first { it.name == name }
                Result.success(withTimeoutOrNull(timeout) { transport.exchange(outbound) } ?: throw IOException("DNS attempt timed out"))
            } catch (c: CancellationException) { if (!isActive) throw c; Result.failure(c) } catch (e: Exception) { Result.failure(e) }
            if (name == first) retryImmediately.complete(result.isFailure && result.exceptionOrNull() !is CancellationException)
            results.trySend(name to result)
        }
        val jobs = listOfNotNull(run(first, false), second?.let { run(it, true) })
        var pending = jobs.size
        var last: Exception? = null
        var clock = false
        var firstFailed = false
        try {
            val winner = withTimeoutOrNull(minOf(remaining, timeout + hedge + 1_000)) {
                while (pending > 0) {
                    val (name, result) = select<Pair<String, Result<DnsExchange>>> {
                        shutdown.onAwait { throw IOException("Network changed") }
                        results.onReceive { it }
                    }
                    pending--
                    val exchange = result.getOrNull()
                    if (exchange != null) {
                        if (name != first && !firstFailed) policy.slow(first, (System.nanoTime() - started) / 1_000_000)
                        return@withTimeoutOrNull name to exchange
                    }
                    val error = result.exceptionOrNull() as? Exception
                    if (error is CancellationException) throw error
                    last = error
                    if (name == first) firstFailed = true
                    policy.failure(name)
                    if (ClockCheck.isTimeError(error)) clock = true
                }
                null
            }
            return winner ?: throw RaceFailure(last ?: IOException("DNS attempt timed out"), clock)
        } finally {
            for (job in jobs) job.cancel()
        }
    }
    @Volatile private var fallbackUntil = 0L
    private val fallbackTests = PendingConnections()

    internal suspend fun testFallback(server: FallbackServer, expectedProxy: AppProxy?, exception: Boolean = false): Pair<Long, Long>? {
        if (closed || network == null || settings.proxy != expectedProxy || settings.proxy != null && !server.kind.supportsProxy) return null
        val test = fallbackTests.track(if (exception) exceptionResolver(network, server) else FallbackResolver(service, network, listOf(server), settings.proxy))
        try {
            suspend fun measure(): Long? {
                if (closed) return null
                val query = DnsWire.healthQuery()
                val start = System.nanoTime()
                val answer = withTimeoutOrNull(8_000) { test.resolve(query) } ?: return null
                if (!DnsWire.healthyResponse(query, answer)) return null
                return (System.nanoTime() - start) / 1_000_000
            }
            val first = measure() ?: return null
            val warm = measure() ?: return null
            return warm to first
        } finally {
            fallbackTests.release(test)
            test.close()
        }
    }

    private val fallbackConfigured = network != null && settings.effectiveFallbackMode != FallbackMode.KILLSWITCH
    private val customResolver = lazy { FallbackResolver(service, network ?: throw IOException("No network"), settings.usableFallbackServers, settings.proxy) }
    private fun exceptionResolver(network: Network, server: FallbackServer) = FallbackResolver(service, network, listOf(server), settings.proxy, ::addresses)
    private val exceptionServer = settings.exceptionServer
    private val exceptions = lazy { exceptionResolver(network ?: throw IOException("No network"), exceptionServer ?: throw IOException("No server")) }
    private suspend fun askExceptionServer(query: ByteArray): ByteArray {
        exceptionOverride?.let { return it(query) }
        if (settings.exceptionsUseNetwork) return LocalSplitDns(service, network ?: throw IOException("No network")).resolve(query, privateOnly = false)
        val resolver = synchronized(exceptions) {
            if (closed) throw IOException("Network changed")
            exceptions.value
        }
        return resolver.resolve(if (settings.ednsPaddingEnabled) DnsWire.pad(query) else query)
    }
    private suspend fun fallbackDns(query: ByteArray, start: Long): ByteArray {
        val net = network ?: throw IOException("No network")
        val (answer, label) = if (settings.fallbackMode == FallbackMode.CUSTOM) {
            val resolver = synchronized(customResolver) {
                if (closed) throw IOException("Network changed")
                customResolver.value
            }
            resolver.resolveWithServer(query)
        } else if (settings.proxy == null) LocalSplitDns(service, net).resolve(query, privateOnly = false) to null
        else throw IOException("Direct fallback disabled")
        if (closed) throw IOException("Network changed")
        AppState.snapshot.value.let { if (!it.fallbackActive || it.fallbackServer != label) AppState.update { s -> s.copy(fallbackActive = true, fallbackServer = label) } }
        AppState.recordQuery((System.nanoTime() - start) / 1_000_000, false, source = AdvancedStatsSource.FALLBACK)
        return answer
    }
    private suspend fun addresses(host: String): List<InetAddress> = coroutineScope {
        listOf(1, 28).map { type ->
            async {
                try { DnsWire.answerAddresses(resolve(DnsWire.addressQuery(host, type), false)) }
                catch (c: CancellationException) { throw c } catch (_: Exception) { emptyList() }
            }
        }.awaitAll().flatten()
    }
    suspend fun refreshEndpoints(): Boolean = DnsEndpoint.trusted(addresses(DnsEndpoint.HOST))
    suspend fun probe(): Boolean = try {
        val q = DnsWire.healthQuery();DnsWire.healthyResponse(q,resolve(q,false))
    } catch(c: CancellationException) { throw c } catch (_: Exception) { false }
    override fun close() {
        if (!shutdown.complete(Unit)) return
        scope.cancel()
        fallbackTests.close()
        for (transport in transports) runCatching { transport.close() }
        backend?.close()
        for (resolver in listOf(customResolver, exceptions)) synchronized(resolver) {
            if (resolver.isInitialized()) runCatching { resolver.value.close() }
        }
    }
}
