package org.dnsbunker.android.core

import java.net.InetAddress
import java.net.InetSocketAddress

data class Flow(val udp: Boolean, val app: InetSocketAddress, val target: InetSocketAddress) {
    constructor(udp: Boolean, app: ByteArray, appPort: Int, target: ByteArray, targetPort: Int) :
        this(udp, InetSocketAddress(InetAddress.getByAddress(app), appPort), InetSocketAddress(InetAddress.getByAddress(target), targetPort))
}
