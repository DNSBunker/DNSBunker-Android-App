package org.dnsbunker.android.vpn

import android.net.ConnectivityManager
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import org.dnsbunker.android.core.NativeFullTunnel
import org.dnsbunker.android.core.NativeQuic
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowConnectivityManager

@Implements(NativeFullTunnel::class)
class FullTunnelShadow {
    class Stack(val token: Long, val guarded: Boolean, val intercept: Boolean) {
        private val app = InetAddress.getByName("198.18.0.2").address

        fun check(port: Int, target: String = "203.0.113.5", udp: Boolean = false, targetPort: Int = 443): Int =
            NativeFullTunnel.checkConnection(token, udp, app, port, InetAddress.getByName(target).address, targetPort)

        fun ask(query: ByteArray, port: Int, udp: Boolean = true): ByteArray? =
            NativeFullTunnel.resolveDns(token, query, udp, app, port, InetAddress.getByName("198.18.0.1").address, 53)
    }

    companion object {
        val running = ConcurrentHashMap<Long, Stack>()

        @JvmStatic @Implementation
        fun nativeStart(token: Long, @Suppress("UNUSED_PARAMETER") mtu: Int, @Suppress("UNUSED_PARAMETER") fd: Int, guarded: Boolean, intercept: Boolean): Boolean {
            running[token] = Stack(token, guarded, intercept)
            return true
        }

        @JvmStatic @Implementation
        fun nativeStop(token: Long) { running.remove(token) }
    }
}

@Implements(NativeQuic::class)
class NativeLibraryShadow {
    @Implementation fun getAvailable(): Boolean = true
}

@Implements(ConnectivityManager::class)
class SocketOwnersShadow : ShadowConnectivityManager() {
    companion object { const val GONE = 60_000 }

    @Implementation(minSdk = 29)
    protected fun getConnectionOwnerUid(protocol: Int, local: InetSocketAddress, @Suppress("UNUSED_PARAMETER") remote: InetSocketAddress): Int =
        if (protocol in setOf(6, 17) && local.port < GONE) 10_000 + local.port else -1
}
