package org.dnsbunker.android.core

import android.net.VpnService
import java.net.DatagramSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowVpnService

@Implements(VpnService::class)
class RefusingVpnShadow : ShadowVpnService() {
    companion object { val sockets = AtomicInteger() }

    private fun refuse(): Boolean { sockets.incrementAndGet(); return false }

    @Implementation override fun protect(socket: Socket): Boolean = refuse()
    @Suppress("UNUSED_PARAMETER") @Implementation protected fun protect(socket: DatagramSocket): Boolean = refuse()
    @Suppress("UNUSED_PARAMETER") @Implementation protected fun protect(socket: Int): Boolean = refuse()
}
