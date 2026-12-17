package org.dnsbunker.android.core

import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketAddress
import javax.net.SocketFactory
import okhttp3.Dns
import okhttp3.OkHttpClient

data class AppProxy(val kind: Kind, val host: String, val port: Int) {
    enum class Kind { SOCKS5, HTTP, ORBOT }

    val label: String get() = when (kind) {
        Kind.ORBOT -> "Orbot · $host:$port"
        Kind.HTTP -> "HTTP CONNECT · $host:$port"
        Kind.SOCKS5 -> "SOCKS5 · $host:$port"
    }

    val endpoint: InetSocketAddress
        get() {
            if (!valid(host, port) || kind == Kind.ORBOT && host != "127.0.0.1") throw IOException("Invalid proxy")
            return InetSocketAddress(InetAddress.getByAddress(host.split('.').map { it.toInt().toByte() }.toByteArray()), port)
        }

    companion object {
        const val ORBOT_PACKAGE = "org.torproject.android"
        fun valid(host: String, port: Int): Boolean {
            val parts = host.split('.')
            return port in 1..65535 && parts.size == 4 && parts.all {
                val n = it.toIntOrNull()
                n != null && n in 0..255 && n.toString() == it
            } && parts.first().toInt() in 1..223
        }

        val remoteDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                listOf(InetAddress.getByAddress(hostname, byteArrayOf(0, 0, 0, 0)))
        }
    }

    fun socket(): Socket = object : Socket(Proxy.NO_PROXY) {
        override fun connect(endpoint: SocketAddress, timeout: Int) {
            val target = endpoint as? InetSocketAddress ?: throw IOException("Invalid destination")
            val oldTimeout = soTimeout
            try {
                super.connect(this@AppProxy.endpoint, timeout)
                soTimeout = if (timeout > 0) timeout else 5000
                val address = target.address ?: throw IOException("Missing destination")
                val host = if (address.isAnyLocalAddress) address.hostName else address.hostAddress!!
                if (host.length !in 1..253 || !host.all { it.isLetterOrDigit() || it in ".-:" }) throw IOException("Invalid destination")
                if (kind == Kind.HTTP) connectHttp(this, host, target.port)
                else connectSocks(this, host, target.port, address.takeUnless { it.isAnyLocalAddress })
                soTimeout = oldTimeout
            } catch (e: Exception) {
                close()
                throw e
            }
        }
        override fun connect(endpoint: SocketAddress) = connect(endpoint, 0)
    }

    private fun connectSocks(socket: Socket, host: String, port: Int, address: InetAddress?) {
        val input = DataInputStream(socket.getInputStream())
        val output = socket.getOutputStream()
        output.write(byteArrayOf(5, 1, 0))
        if (input.readUnsignedShort() != 0x0500) throw IOException("SOCKS5 authentication rejected")
        val dst = when {
            address == null -> byteArrayOf(3, host.length.toByte()) + host.toByteArray(Charsets.US_ASCII)
            address.address.size == 4 -> byteArrayOf(1) + address.address
            else -> byteArrayOf(4) + address.address
        }
        output.write(byteArrayOf(5, 1, 0) + dst + byteArrayOf((port ushr 8).toByte(), port.toByte()))
        if (input.readUnsignedShort() != 0x0500 || input.readUnsignedByte() != 0) throw IOException("SOCKS5 connection rejected")
        val length = when (input.readUnsignedByte()) {
            1 -> 4
            4 -> 16
            3 -> input.readUnsignedByte()
            else -> throw IOException("Invalid SOCKS5 response")
        }
        input.readFully(ByteArray(length + 2))
    }

    private fun connectHttp(socket: Socket, host: String, port: Int) {
        val target = if (':' in host) "[$host]:$port" else "$host:$port"
        socket.getOutputStream().write("CONNECT $target HTTP/1.1\r\nHost: $target\r\n\r\n".toByteArray(Charsets.US_ASCII))
        val input = DataInputStream(socket.getInputStream())
        val header = StringBuilder()
        repeat(8192) {
            header.append(input.readUnsignedByte().toChar())
            if (header.endsWith("\r\n\r\n")) {
                val status = header.toString().substringBefore("\r\n").split(' ')
                if (status.first() !in listOf("HTTP/1.0", "HTTP/1.1") || status.getOrNull(1) != "200")
                    throw IOException("HTTP tunnel rejected")
                return
            }
        }
        throw IOException("Oversized proxy response")
    }

    fun configure(builder: OkHttpClient.Builder): OkHttpClient.Builder =
        builder.proxy(Proxy.NO_PROXY).dns(remoteDns).socketFactory(object : SocketFactory() {
            override fun createSocket() = socket()
            override fun createSocket(host: String, port: Int): Socket = throw IOException("Unexpected dial")
            override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket = throw IOException("Unexpected dial")
            override fun createSocket(host: InetAddress, port: Int): Socket = throw IOException("Unexpected dial")
            override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket = throw IOException("Unexpected dial")
        })
}
