package org.dnsbunker.android.core

import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

internal object ProxyCheck {
    enum class Result { VERIFIED, UNREACHABLE, TIMEOUT, TLS, TUNNEL, DNS }

    suspend fun run(proxy: AppProxy): Result = withContext(Dispatchers.IO) {
        try {
            val client = proxy.configure(OkHttpClient.Builder())
                .connectionSpecs(listOf(ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS).tlsVersions(*tlsVersions()).build()))
                .apply { if (Trust.needsBundledRoots) sslSocketFactory(Trust.socketFactory, Trust.trustManager) }
                .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                .connectTimeout(4, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS)
                .build()
            val query = DnsWire.pad(DnsWire.healthQuery())
            val request = Request.Builder().url("https://${DnsEndpoint.HOST}/dns-query")
                .header("Accept", "application/dns-message")
                .post(query.toRequestBody("application/dns-message".toMediaType())).build()
            val call = client.newCall(request)
            try {
                suspendCancellableCoroutine { continuation ->
                    continuation.invokeOnCancellation { call.cancel() }
                    continuation.resume(call.execute().use { verify(query, it) })
                }
            } finally {
                client.connectionPool.evictAll()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            when (e) {
                is SSLException -> Result.TLS
                is InterruptedIOException -> Result.TIMEOUT
                is ConnectException, is NoRouteToHostException, is SecurityException -> Result.UNREACHABLE
                else -> Result.TUNNEL
            }
        }
    }

    internal fun verify(query: ByteArray, response: Response): Result {
        if (response.code != 200 || response.protocol != Protocol.HTTP_2) return Result.DNS
        val body = response.body ?: return Result.DNS
        if (body.contentType()?.toString()?.substringBefore(';') != "application/dns-message") return Result.DNS
        val answer = DnsWire.readBounded(body.byteStream())
        return if (DnsWire.healthyResponse(query, answer)) Result.VERIFIED else Result.DNS
    }
}
