package org.dnsbunker.android.core

import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class ProxyCheckTest {
    @Test fun onlyMatchingHealthyDnsAnswersPass() {
        val query = DnsWire.pad(DnsWire.healthQuery())
        val answer = DnsWire.servfail(query).apply { this[3] = 0x80.toByte(); this[7] = 1 } +
            byteArrayOf(-64, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 93, -72, -40, 34)
        fun check(bytes: ByteArray, type: String = "application/dns-message", code: Int = 200) =
            Response.Builder().request(Request.Builder().url("https://dnsbunker.org/dns-query").build())
                .code(code).protocol(Protocol.HTTP_2).message("Test")
                .body(bytes.toResponseBody(type.toMediaType())).build().use { ProxyCheck.verify(query, it) }
        assertEquals(ProxyCheck.Result.VERIFIED, check(answer))
        assertEquals(ProxyCheck.Result.DNS, check(answer, "text/html"))
        assertEquals(ProxyCheck.Result.DNS, check(answer, code = 302))
        assertEquals(ProxyCheck.Result.DNS, check(DnsWire.servfail(query)))
        answer[0] = answer[0].inc()
        assertEquals(ProxyCheck.Result.DNS, check(answer))
    }

    @Test fun proxyRejectionDoesNotTriggerDirectRetry() = runBlocking<Unit> {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            listener.soTimeout = 5000
            val task = FutureTask {
                listener.accept().use { socket ->
                    socket.soTimeout = 3000
                    val input = socket.getInputStream().bufferedReader()
                    assertEquals("CONNECT dnsbunker.org:443 HTTP/1.1", input.readLine())
                    while (!input.readLine().isNullOrEmpty()) {}
                    socket.getOutputStream().write("HTTP/1.1 407 Proxy Authentication Required\r\n\r\n".toByteArray())
                }
            }
            Thread(task).start()
            val proxy = AppProxy(AppProxy.Kind.HTTP, "127.0.0.1", listener.localPort)
            assertEquals(ProxyCheck.Result.TUNNEL, ProxyCheck.run(proxy))
            task.get(6, TimeUnit.SECONDS)
        }
    }
}
