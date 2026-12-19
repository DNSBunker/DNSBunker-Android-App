package org.dnsbunker.android.core

import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class AppProxyTest {
    private fun withProxy(kind: AppProxy.Kind, server: (Socket) -> Unit, client: (AppProxy) -> Unit) {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            listener.soTimeout = 4000
            val task = FutureTask {
                listener.accept().use { socket ->
                    socket.soTimeout = 3000
                    server(socket)
                }
            }
            Thread(task).start()
            client(AppProxy(kind, "127.0.0.1", listener.localPort))
            task.get(5, TimeUnit.SECONDS)
        }
    }

    @Test fun orbotPassesDestinationNamesToSocksWithoutLocalLookup() {
        withProxy(AppProxy.Kind.ORBOT, { socket ->
            val input = DataInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            assertEquals(5, input.readUnsignedByte())
            assertEquals(256, input.readUnsignedShort())
            output.write(byteArrayOf(5, 0))
            assertEquals(0x05010003, input.readInt())
            val name = ByteArray(input.readUnsignedByte())
            input.readFully(name)
            assertEquals("resolver.invalid", name.toString(Charsets.US_ASCII))
            assertEquals(853, input.readUnsignedShort())
            output.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0, 71))
        }) { proxy ->
            proxy.socket().use {
                it.soTimeout = 4000
                it.connect(InetSocketAddress(AppProxy.remoteDns.lookup("resolver.invalid").single(), 853), 3000)
                assertEquals(4000, it.soTimeout)
                assertEquals(71, it.getInputStream().read())
            }
        }
    }

    @Test fun connectTunnelPreservesFirstPayloadByte() {
        withProxy(AppProxy.Kind.HTTP, { socket ->
            val input = socket.getInputStream().bufferedReader()
            assertEquals("CONNECT [0:0:0:0:0:0:0:1]:443 HTTP/1.1", input.readLine())
            assertTrue(input.readLine().startsWith("Host: "))
            assertEquals("", input.readLine())
            socket.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\nX".toByteArray())
        }) { proxy ->
            proxy.socket().use {
                it.connect(InetSocketAddress(InetAddress.getByName("::1"), 443), 3000)
                assertEquals(88, it.getInputStream().read())
            }
        }
    }

    @Test fun updateClientDelegatesHostnamesToTheProxy() {
        withProxy(AppProxy.Kind.HTTP, { socket ->
            val input = socket.getInputStream().bufferedReader()
            assertEquals("CONNECT releases.invalid:443 HTTP/1.1", input.readLine())
            while (!input.readLine().isNullOrEmpty()) {}
            socket.getOutputStream().write("HTTP/1.1 403 Forbidden\r\n\r\n".toByteArray())
        }) { proxy ->
            val client = proxy.configure(okhttp3.OkHttpClient.Builder()).retryOnConnectionFailure(false).build()
            val request = okhttp3.Request.Builder().url("https://releases.invalid/").build()
            val error = assertThrows(IOException::class.java) { client.newCall(request).execute().close() }
            assertEquals("HTTP tunnel rejected", error.message)
        }
    }

    @Test fun proxyRejectionClosesConnectionWithoutDirectRetry() {
        for (kind in listOf(AppProxy.Kind.SOCKS5, AppProxy.Kind.HTTP)) {
            withProxy(kind, { socket ->
                val input = socket.getInputStream()
                if (kind == AppProxy.Kind.SOCKS5) {
                    DataInputStream(input).readFully(ByteArray(3))
                    socket.getOutputStream().write(byteArrayOf(5, -1))
                } else {
                    val lines = input.bufferedReader()
                    while (!lines.readLine().isNullOrEmpty()) {}
                    socket.getOutputStream().write("HTTP/1.1 407 Proxy Authentication Required\r\n\r\n".toByteArray())
                }
            }) { proxy ->
                proxy.socket().use {
                    assertThrows(IOException::class.java) { it.connect(InetSocketAddress("192.0.2.1", 443), 2000) }
                    assertTrue(it.isClosed)
                }
            }
        }
    }

    @Test fun invalidSettingsCannotRedirectOrbotOrTriggerNameLookups() {
        assertTrue(AppProxy.valid("127.0.0.1", 9050))
        for (host in listOf("localhost", "127.1", "1.2.3.400", "0.0.0.0", "127.0.00.1", "224.1.1.1"))
            assertFalse(AppProxy.valid(host, 9050))
        for (port in listOf(-1, 0, 65536)) assertFalse(AppProxy.valid("127.0.0.1", port))
        assertThrows(IOException::class.java) { AppProxy(AppProxy.Kind.ORBOT, "192.0.2.2", 9050).endpoint }
    }

    @Test fun privateDnsDecisionCoversStrictAndAutomaticModes() {
        assertTrue(PrivateDns.conflicts("hostname", false, null))
        assertTrue(PrivateDns.conflicts("opportunistic", true, null))
        assertTrue(PrivateDns.conflicts(null, false, "dnsbunker.org"))
        assertFalse(PrivateDns.conflicts("opportunistic", false, null))
        assertFalse(PrivateDns.conflicts("off", false, null))
    }

    @Test fun tricklingBytesCannotExtendTheProxyHandshakeIndefinitely() {
        for (kind in AppProxy.Kind.entries) {
            withProxy(kind, { socket ->
                val input = socket.getInputStream()
                val output = socket.getOutputStream()
                val response = if (kind == AppProxy.Kind.HTTP) {
                    val lines = input.bufferedReader()
                    while (!lines.readLine().isNullOrEmpty()) {}
                    "HTTP/1.1 200 OK\r\n\r\n".toByteArray()
                } else {
                    val data = DataInputStream(input)
                    data.readFully(ByteArray(3))
                    output.write(byteArrayOf(5, 0))
                    data.readFully(ByteArray(10))
                    byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0)
                }
                try {
                    for (byte in response) {
                        output.write(byte.toInt())
                        Thread.sleep(60)
                    }
                } catch (_: IOException) {}
            }) { proxy ->
                proxy.socket().use {
                    assertThrows(java.net.SocketTimeoutException::class.java) {
                        it.connect(InetSocketAddress("192.0.2.1", 443), 350)
                    }
                    assertTrue(it.isClosed)
                }
            }
        }
    }

    @Test fun socksRejectsEmptyBoundName() {
        withProxy(AppProxy.Kind.SOCKS5, { socket ->
            val input = DataInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            input.readFully(ByteArray(3))
            output.write(byteArrayOf(5, 0))
            input.readFully(ByteArray(10))
            output.write(byteArrayOf(5, 0, 0, 3, 0, 0, 0))
        }) { proxy ->
            proxy.socket().use {
                assertThrows(IOException::class.java) { it.connect(InetSocketAddress("192.0.2.1", 443), 2000) }
                assertTrue(it.isClosed)
            }
        }
    }

    @Test fun changingProxyInterruptsAStalledHandshake() {
        val received = java.util.concurrent.CountDownLatch(1)
        withProxy(AppProxy.Kind.SOCKS5, { socket ->
            val input = DataInputStream(socket.getInputStream())
            input.readFully(ByteArray(3))
            received.countDown()
            assertEquals(-1, input.read())
        }) { proxy ->
            val pending = PendingConnections()
            val connection = pending.track(proxy.socket())
            val task = FutureTask {
                assertThrows(IOException::class.java) {
                    connection.connect(InetSocketAddress("192.0.2.1", 853), 10000)
                }
            }
            Thread(task).start()
            try {
                assertTrue(received.await(3, TimeUnit.SECONDS))
                pending.close()
                task.get(2, TimeUnit.SECONDS)
                assertTrue(connection.isClosed)
            } finally {
                pending.close()
            }
        }
    }

    @Test fun closedTransportRejectsNewWorkAndLeavesTransferredSocketsAlone() {
        val pending = PendingConnections()
        Socket().use { transferred ->
            pending.track(transferred)
            pending.release(transferred)
            pending.close()
            assertFalse(transferred.isClosed)
            val late = Socket()
            assertThrows(IOException::class.java) { pending.track(late) }
            assertTrue(late.isClosed)
        }
    }
}
