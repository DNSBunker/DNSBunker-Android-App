package org.dnsbunker.android.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.Socket
import java.net.SocketTimeoutException

internal class DotSession(private val timeoutMillis: Long, private val connect: () -> Socket) : Closeable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var current: DotConnection? = null
    private var opening: Deferred<DotConnection>? = null
    @Volatile private var closed = false

    suspend fun exchange(message: ByteArray): DnsExchange {
        val start = System.nanoTime()
        var retried = false
        while (true) {
            var connection: DotConnection? = null
            try {
                connection = connection()
                val answer = connection.query(message)
                val cold = connection.born - start >= 0
                return DnsExchange(answer, QueryTiming(cold, if (cold) connection.setupMillis else 0, (System.nanoTime() - start) / 1_000_000))
            } catch (e: IOException) {
                if (closed || retried || connection?.broken == false) throw e
                retried = true
            }
        }
    }

    private suspend fun connection(): DotConnection {
        val next = synchronized(this) {
            if (closed) throw IOException("DoT closed")
            current?.takeUnless { it.broken }?.let { return it }
            opening ?: scope.async { open() }.also { opening = it }
        }
        return next.await()
    }

    private fun open(): DotConnection {
        val start = System.nanoTime()
        val socket = runCatching { connect() }
        val born = System.nanoTime()
        synchronized(this) {
            opening = null
            if (closed) {
                socket.getOrNull()?.close()
                throw IOException("DoT closed")
            }
            return DotConnection(socket.getOrThrow(), scope, timeoutMillis, born, (born - start) / 1_000_000).also { current = it }
        }
    }

    override fun close() {
        val active = synchronized(this) {
            closed = true
            current
        }
        active?.fail(IOException("DoT closed"))
    }
}

internal class DotConnection(
    private val socket: Socket,
    private val scope: CoroutineScope,
    private val timeoutMillis: Long,
    val born: Long,
    val setupMillis: Long,
) {
    private class Query(val message: ByteArray) {
        val sent = System.nanoTime()
        val answer = CompletableDeferred<ByteArray>()
        var timer: Job? = null
    }

    private val input = DataInputStream(socket.getInputStream().buffered(4096))
    private val writing = Mutex()
    private val open = HashMap<Int, Query>()
    private var lastId = 0
    private var lastAnswer = born
    private var reading = false
    @Volatile private var failure: IOException? = null
    val broken: Boolean get() = failure != null

    init {
        socket.soTimeout = 0
    }

    suspend fun query(message: ByteArray): ByteArray = writing.withLock { send(message) }.answer.await()

    private fun send(message: ByteArray): Query {
        val frame = DnsWire.framed(message)
        val query = Query(message)
        val id = register(query)
        frame[2] = (id ushr 8).toByte()
        frame[3] = id.toByte()
        try {
            socket.getOutputStream().apply { write(frame); flush() }
        } catch (e: Exception) {
            fail(e as? IOException ?: IOException(e))
        }
        return query
    }

    @Synchronized private fun register(query: Query): Int {
        failure?.let { throw it }
        do lastId = (lastId + 1) and 0xffff while (lastId in open)
        val id = lastId
        open[id] = query
        query.timer = scope.launch {
            delay(timeoutMillis)
            expire(id, query)
        }
        if (!reading) {
            reading = true
            scope.launch { read() }
        }
        return id
    }

    private fun read() {
        try {
            do {
                val size = input.readUnsignedShort()
                if (size < 12) throw IOException("DoT size")
                val answer = ByteArray(size)
                input.readFully(answer)
            } while (deliver(answer))
        } catch (e: Exception) {
            fail(e as? IOException ?: IOException(e))
        }
    }

    private fun deliver(answer: ByteArray): Boolean {
        val id = ((answer[0].toInt() and 255) shl 8) or (answer[1].toInt() and 255)
        val (query, more) = synchronized(this) {
            lastAnswer = System.nanoTime()
            val found = open.remove(id)
            reading = open.isNotEmpty()
            found to reading
        }
        if (query != null) {
            query.timer?.cancel()
            answer[0] = query.message[0]
            answer[1] = query.message[1]
            if (DnsWire.validResponse(query.message, answer)) query.answer.complete(answer)
            else query.answer.completeExceptionally(IOException("DoT answer"))
        }
        return more
    }

    private fun expire(id: Int, query: Query) {
        val error = SocketTimeoutException("DoT timeout")
        val alive = synchronized(this) {
            if (open[id] !== query) return
            val answered = lastAnswer - query.sent > 0
            if (answered) open.remove(id)
            answered
        }
        if (alive) query.answer.completeExceptionally(error) else fail(error)
    }

    fun fail(error: IOException) {
        val lost = synchronized(this) {
            if (failure != null) return
            failure = error
            open.values.toList().also { open.clear() }
        }
        for (query in lost) {
            query.timer?.cancel()
            query.answer.completeExceptionally(error)
        }
        runCatching { socket.close() }
    }
}
