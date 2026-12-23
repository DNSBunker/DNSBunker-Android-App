package org.dnsbunker.android.vpn

import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject

class TestPhone(private val routes: List<Pair<InetAddress, Int>> = emptyList(), val allowed: Set<String> = emptySet(),
    val excluded: Set<String> = emptySet(), val bypass: Boolean = false) : Closeable {
    companion object {
        val opened = ConcurrentLinkedQueue<TestPhone>()

        private fun field(target: Any, owner: Class<*>, name: String): Any? {
            val unsafe = Class.forName("sun.misc.Unsafe").let { type -> type.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) }
            val offset = unsafe.javaClass.getMethod("objectFieldOffset", java.lang.reflect.Field::class.java).invoke(unsafe, owner.getDeclaredField(name))
            return unsafe.javaClass.getMethod("getObject", Any::class.java, java.lang.Long.TYPE).invoke(unsafe, target, offset)
        }
    }

    private val phone: Socket
    private val service: Socket
    private val waiting: FileInputStream
    private val ports = AtomicInteger(10_000)
    private val datagrams = ConcurrentHashMap<Int, CompletableDeferred<ByteArray>>()
    private val segments = ConcurrentHashMap<Int, Channel<DnsTcpSegment>>()
    @Volatile var closed = false
        private set

    val seamless = opened.lastOrNull()?.closed == false

    val descriptor: ParcelFileDescriptor

    fun carries(address: String): Boolean {
        val target = InetAddress.getByName(address).address
        return routes.any { (route, prefix) ->
            route.address.size == target.size && (0 until prefix).all { bit -> (route.address[bit / 8].toInt() xor target[bit / 8].toInt()) shr (7 - bit % 8) and 1 == 0 }
        }
    }

    init {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { listener ->
            phone = Socket(listener.inetAddress, listener.localPort).apply { tcpNoDelay = true }
            service = listener.accept().apply { tcpNoDelay = true }
        }
        val raw = field(field(service, Socket::class.java, "impl")!!, java.net.SocketImpl::class.java, "fd") as FileDescriptor
        waiting = FileInputStream(raw)
        descriptor = object : ParcelFileDescriptor(createPipe().first()) {
            override fun getFileDescriptor(): FileDescriptor = raw
            override fun dup(): ParcelFileDescriptor = object : ParcelFileDescriptor(this) { override fun detachFd(): Int = 0 }
            override fun close() {
                closed = true
                runCatching { service.shutdownInput() }
                runCatching { service.close() }
            }
        }
        thread(isDaemon = true) { runCatching { receive(DataInputStream(phone.getInputStream().buffered())) } }
        opened += this
    }

    private fun receive(input: DataInputStream) {
        while (true) {
            val head = ByteArray(6).also(input::readFully)
            val size = if (head[0].toInt() ushr 4 == 4) u16(head, 2) else 40 + u16(head, 4)
            val packet = head.copyOf(size).also { input.readFully(it, 6, size - 6) }
            val ip = if (head[0].toInt() ushr 4 == 4) 20 else 40
            val port = u16(packet, ip + 2)
            if (packet[if (ip == 20) 9 else 6].toInt() == 17) datagrams.remove(port)?.complete(packet.copyOfRange(ip + 8, size))
            else segments[port]?.trySend(DnsTcpPacket.parse(packet, size) ?: throw IOException("broken segment"))
        }
    }

    private fun u16(data: ByteArray, at: Int) = ((data[at].toInt() and 255) shl 8) or (data[at + 1].toInt() and 255)

    fun send(packet: ByteArray) = synchronized(waiting) {
        val end = System.nanoTime() + 5_000_000_000
        while (waiting.available() > 0) {
            if (closed || System.nanoTime() > end) throw EOFException("nobody reads from the tunnel")
            Thread.yield()
        }
        phone.getOutputStream().write(packet)
    }

    fun port(): Int = ports.updateAndGet { if (it >= 60_000) 10_000 else it + 1 }

    fun datagram(version: Int, query: ByteArray, port: Int = port()) = packet(version, 17, port, byteArrayOf(0, 0, 0, 0) + query)

    suspend fun ask(query: ByteArray, version: Int, millis: Long, port: Int = port()): ByteArray? {
        val answer = CompletableDeferred<ByteArray>()
        datagrams[port] = answer
        send(datagram(version, query, port))
        return withTimeoutOrNull(millis) { answer.await() }.also { datagrams.remove(port) }
    }

    inner class Connection(private val version: Int) : Closeable {
        private val port = port()
        private val incoming = Channel<DnsTcpSegment>(Channel.UNLIMITED).also { segments[port] = it }
        private var sequence = 1_000L
        private var acknowledged = 0L

        private fun send(flags: Int, payload: ByteArray = byteArrayOf()) {
            val header = ByteArray(16)
            for (index in 0..3) {
                header[index] = (sequence ushr (24 - 8 * index)).toByte()
                header[4 + index] = (acknowledged ushr (24 - 8 * index)).toByte()
            }
            header[8] = 0x50; header[9] = flags.toByte(); header[10] = 0x7f
            send(packet(version, 6, port, header + payload))
            sequence += payload.size
        }

        suspend fun open(millis: Long): Boolean {
            send(DnsTcpPacket.SYN)
            val reply = withTimeoutOrNull(millis) { incoming.receive() } ?: return false
            sequence++
            acknowledged = (reply.sequence + 1) and 0xffff_ffffL
            send(DnsTcpPacket.ACK)
            return true
        }

        suspend fun ask(query: ByteArray, millis: Long): ByteArray? {
            val framed = byteArrayOf((query.size ushr 8).toByte(), query.size.toByte()) + query
            send(DnsTcpPacket.ACK or DnsTcpPacket.PSH, framed)
            var answer = ByteArray(0)
            return withTimeoutOrNull(millis) {
                while (answer.size < 2 || answer.size < 2 + u16(answer, 0)) {
                    val segment = incoming.receive()
                    if (segment.flags and DnsTcpPacket.RST != 0) return@withTimeoutOrNull null
                    if (segment.payload.isEmpty() || segment.sequence != acknowledged) continue
                    answer += segment.payload
                    acknowledged = (acknowledged + segment.payload.size) and 0xffff_ffffL
                    send(DnsTcpPacket.ACK)
                }
                answer.copyOfRange(2, answer.size)
            }
        }

        suspend fun finish() {
            withTimeoutOrNull(1_000) { while (incoming.receive().flags and DnsTcpPacket.FIN == 0) Unit } ?: return
            acknowledged++
            send(DnsTcpPacket.ACK or DnsTcpPacket.FIN)
        }

        override fun close() { segments.remove(port) }
    }

    private fun packet(version: Int, protocol: Int, port: Int, rest: ByteArray): ByteArray {
        val ip = if (version == 4) 20 else 40
        val size = ip + 4 + rest.size
        val data = ByteArray(size)
        fun put(at: Int, value: Int) { data[at] = (value ushr 8).toByte(); data[at + 1] = value.toByte() }
        fun sum(from: Int, to: Int) = (from until to step 2).sumOf { ((data[it].toInt() and 255) shl 8) or if (it + 1 < to) data[it + 1].toInt() and 255 else 0 }
        fun checksum(value: Int): Int { var sum = value; while (sum > 0xffff) sum = (sum and 0xffff) + (sum ushr 16); return sum.inv() and 0xffff }
        put(ip, port); put(ip + 2, 53)
        rest.copyInto(data, ip + 4)
        if (protocol == 17) put(ip + 4, size - ip)
        if (version == 4) {
            data[0] = 0x45; put(2, size); data[8] = 64; data[9] = protocol.toByte()
            InetAddress.getByName("198.18.0.2").address.copyInto(data, 12)
            InetAddress.getByName("198.18.0.1").address.copyInto(data, 16)
            put(10, checksum(sum(0, 20)))
        } else {
            data[0] = 0x60; put(4, size - ip); data[6] = protocol.toByte(); data[7] = 64
            InetAddress.getByName("fd77:db4b::2").address.copyInto(data, 8)
            InetAddress.getByName("fd77:db4b::1").address.copyInto(data, 24)
        }
        val sum = checksum(sum(if (version == 4) 12 else 8, size) + protocol + size - ip)
        put(ip + if (protocol == 17) 6 else 16, if (sum == 0 && protocol == 17) 0xffff else sum)
        return data
    }

    override fun close() {
        descriptor.close()
        phone.close()
    }
}

@Implements(VpnService.Builder::class)
class PhoneVpnBuilderShadow {
    companion object { @Volatile var opening: () -> Unit = {} }

    @RealObject lateinit var builder: VpnService.Builder
    private val routes = mutableListOf<Pair<InetAddress, Int>>()
    private val allowed = mutableSetOf<String>()
    private val excluded = mutableSetOf<String>()
    private var bypass = false

    @Implementation fun addRoute(address: InetAddress, prefixLength: Int): VpnService.Builder { routes += address to prefixLength; return builder }
    @Implementation fun addAllowedApplication(packageName: String): VpnService.Builder { allowed += packageName; return builder }
    @Implementation fun addDisallowedApplication(packageName: String): VpnService.Builder { excluded += packageName; return builder }
    @Implementation fun allowBypass(): VpnService.Builder { bypass = true; return builder }
    @Implementation fun establish(): ParcelFileDescriptor {
        check(allowed.isEmpty() || excluded.isEmpty()) { "Android refuses a tunnel with both lists" }
        opening()
        return TestPhone(routes, allowed, excluded, bypass).descriptor
    }
}
