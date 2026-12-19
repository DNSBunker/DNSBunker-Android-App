package org.dnsbunker.android.core

import android.os.SystemClock
import java.util.Locale

object DnsCache {
    const val MAX_ENTRIES = 2048
    const val MAX_TTL = 3600L
    const val STALE_SECONDS = 120L
    const val STALE_TTL = 30L
    private const val MAX_SIZE = 4096

    class Hit(val response: ByteArray, val fresh: Boolean, val category: DnsWire.BlockCategory)
    private class Entry(val response: ByteArray, val storedAt: Long, val ttl: Long, val category: DnsWire.BlockCategory)

    private val entries = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > MAX_ENTRIES
    }

    private fun u16(data: ByteArray, at: Int) = ((data[at].toInt() and 255) shl 8) or (data[at + 1].toInt() and 255)

    private fun skipName(data: ByteArray, start: Int): Int {
        var at = start
        repeat(128) {
            val length = data[at].toInt() and 255
            when {
                length == 0 -> return at + 1
                length and 0xc0 == 0xc0 -> { require(at + 1 < data.size); return at + 2 }
                length and 0xc0 != 0 -> throw IllegalArgumentException("label type")
                else -> at += 1 + length
            }
            require(at < data.size)
        }
        throw IllegalArgumentException("name too long")
    }

    private fun questionEnd(message: ByteArray): Int = skipName(message, 12) + 4

    private fun ednsProfile(message: ByteArray, start: Int, response: Boolean): Int {
        var at = start
        var profile = 0
        repeat(u16(message, 10)) {
            val owner = at
            at = skipName(message, at)
            val end = at + 10 + u16(message, at + 8)
            require(end <= message.size)
            if (u16(message, at) == 41) {
                require(profile == 0 && message[owner].toInt() == 0 && u16(message, at + 4) == 0)
                val flags = u16(message, at + 6)
                require(flags and 0x7fff == 0)
                profile = (u16(message, at + 2) shl 1) + (flags ushr 15) + 1
                at += 10
                while (at < end) {
                    require(at + 4 <= end)
                    val code = u16(message, at)
                    require(code == 12 || response && code == 15)
                    at += 4 + u16(message, at + 2)
                    require(at <= end)
                }
            } else {
                require(response && u16(message, at) != 250 && u16(message, at) != 24)
            }
            at = end
        }
        require(at == message.size)
        return profile
    }

    fun key(query: ByteArray): String? = runCatching {
        if (query.size < 17 || u16(query, 4) != 1 || (query[2].toInt() and 0xf8) != 0) return@runCatching null
        val end = questionEnd(query)
        require(end <= query.size && u16(query, 6) == 0 && u16(query, 8) == 0)
        val name = DnsWire.firstQuestionName(query).trimEnd('.').lowercase(Locale.ROOT)
        val type = u16(query, end - 4)
        val klass = u16(query, end - 2)
        val queryFlags = u16(query, 2) and 0x0130
        "$name|$type|$klass|$queryFlags|${ednsProfile(query, end, false)}"
    }.getOrNull()

    private fun ttlOf(response: ByteArray): Long? = runCatching {
        val rcode = response[3].toInt() and 15
        if ((response[2].toInt() and 0x02) != 0 || (rcode != 0 && rcode != 3) || response.size > MAX_SIZE) return@runCatching null
        var at = questionEnd(response)
        val answers = u16(response, 6)
        val authority = u16(response, 8)
        var minimum = Long.MAX_VALUE
        var soa: Long? = null
        repeat(answers + authority) { index ->
            at = skipName(response, at)
            require(at + 10 <= response.size)
            val type = u16(response, at)
            val ttl = ((u16(response, at + 4).toLong() shl 16) or u16(response, at + 6).toLong())
            val length = u16(response, at + 8)
            val data = at + 10
            require(data + length <= response.size)
            if (index < answers) minimum = minOf(minimum, ttl)
            if (index >= answers && type == 6 && length >= 22) {
                val tail = data + length - 4
                val soaMinimum = (u16(response, tail).toLong() shl 16) or u16(response, tail + 2).toLong()
                soa = minOf(soa ?: Long.MAX_VALUE, ttl, soaMinimum)
            }
            at = data + length
        }
        ednsProfile(response, at, true)
        if ((answers == 0 || rcode == 3) && soa == null) return@runCatching null
        val ttl = minOf(minimum, soa ?: Long.MAX_VALUE)
        ttl.coerceAtMost(MAX_TTL).takeIf { it > 0 }
    }.getOrNull()

    fun store(query: ByteArray, response: ByteArray, nowMillis: Long = SystemClock.elapsedRealtime()) {
        val key = key(query) ?: return
        val ttl = ttlOf(response) ?: return
        val entry = Entry(response.copyOf(), nowMillis, ttl, DnsWire.blockCategory(response))
        synchronized(entries) { entries[key] = entry }
    }

    fun lookup(query: ByteArray, nowMillis: Long = SystemClock.elapsedRealtime()): Hit? {
        val key = key(query) ?: return null
        val entry = synchronized(entries) { entries[key] } ?: return null
        val age = ((nowMillis - entry.storedAt) / 1000).coerceAtLeast(0)
        val fresh = age < entry.ttl
        if (!fresh && age >= entry.ttl + STALE_SECONDS) {
            synchronized(entries) { if (entries[key] === entry) entries.remove(key) }
            return null
        }
        val ttlLimit = if (fresh) entry.ttl - age else minOf(STALE_TTL, entry.ttl + STALE_SECONDS - age)
        val adjusted = adjust(entry.response, query, if (fresh) age else -1, ttlLimit) ?: return null
        return Hit(adjusted, fresh, entry.category)
    }

    private fun adjust(cached: ByteArray, query: ByteArray, age: Long, ttlLimit: Long): ByteArray? = runCatching {
        val response = cached.copyOf()
        response[0] = query[0]; response[1] = query[1]
        val clientEnd = questionEnd(query)
        val cachedEnd = questionEnd(response)
        require(clientEnd == cachedEnd)
        query.copyInto(response, 12, 12, clientEnd)
        var at = cachedEnd
        repeat(u16(response, 6) + u16(response, 8) + u16(response, 10)) {
            at = skipName(response, at)
            require(at + 10 <= response.size)
            if (u16(response, at) != 41) {
                val old = (u16(response, at + 4).toLong() shl 16) or u16(response, at + 6).toLong()
                val next = if (age < 0) ttlLimit else (old - age).coerceIn(0L, ttlLimit)
                response[at + 4] = (next ushr 24).toByte(); response[at + 5] = (next ushr 16).toByte()
                response[at + 6] = (next ushr 8).toByte(); response[at + 7] = next.toByte()
            }
            at += 10 + u16(response, at + 8)
            require(at <= response.size)
        }
        response
    }.getOrNull()

    fun clear() = synchronized(entries) { entries.clear() }
}
