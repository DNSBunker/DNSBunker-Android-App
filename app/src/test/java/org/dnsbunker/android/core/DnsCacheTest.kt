package org.dnsbunker.android.core

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsCacheTest {
    @After fun reset() = DnsCache.clear()

    private fun query(id: Int, name: String = "example.com", type: Int = 1, flags: Int = 0x0100): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf((id ushr 8).toByte(), id.toByte(), (flags ushr 8).toByte(), flags.toByte(), 0, 1, 0, 0, 0, 0, 0, 0))
        name.split('.').forEach { out.write(it.length); out.write(it.toByteArray()) }
        out.write(byteArrayOf(0, 0, type.toByte(), 0, 1))
        return out.toByteArray()
    }

    @Test fun cacheAcceptsFullLengthWireNamesAndRejectsOverflow() {
        val name = listOf(63, 63, 63, 61).joinToString(".") { "a".repeat(it) }
        assertEquals(name, DnsWire.firstQuestionName(query(1, name)))
        assertNotNull(DnsCache.key(query(1, name)))
        assertNull(DnsCache.key(query(1, name + "a")))
    }

    private fun answer(q: ByteArray, ttl: Int, rcode: Int = 0, truncated: Boolean = false): ByteArray {
        val r = q.copyOf()
        r[2] = (0x81 or if (truncated) 0x02 else 0).toByte(); r[3] = (0x80 or rcode).toByte(); r[7] = 1
        return r + byteArrayOf(0xc0.toByte(), 12, 0, 1, 0, 1, (ttl ushr 24).toByte(), (ttl ushr 16).toByte(), (ttl ushr 8).toByte(), ttl.toByte(), 0, 4, 93, 184.toByte(), 216.toByte(), 34)
    }

    private fun nxdomain(q: ByteArray, soaTtl: Int, minimum: Int): ByteArray {
        val r = q.copyOf()
        r[2] = 0x81.toByte(); r[3] = 0x83.toByte(); r[9] = 1
        val mname = byteArrayOf(2, 'n'.code.toByte(), 's'.code.toByte(), 0)
        val rname = byteArrayOf(1, 'h'.code.toByte(), 0)
        val numbers = java.nio.ByteBuffer.allocate(20).putInt(1).putInt(2).putInt(3).putInt(4).putInt(minimum).array()
        val rdata = mname + rname + numbers
        return r + byteArrayOf(0xc0.toByte(), 12, 0, 6, 0, 1, (soaTtl ushr 24).toByte(), (soaTtl ushr 16).toByte(), (soaTtl ushr 8).toByte(), soaTtl.toByte(),
            0, rdata.size.toByte()) + rdata
    }

    private fun ttl(response: ByteArray): Long {
        val at = response.size - 10
        return java.nio.ByteBuffer.wrap(response, at, 4).int.toLong()
    }

    @Test fun `fresh hits get the client id, the client question and an aged ttl`() {
        val q1 = query(0x1111)
        DnsCache.store(q1, answer(q1, 300), nowMillis = 0)
        val q2 = query(0x2222, "Example.COM")
        val hit = DnsCache.lookup(q2, nowMillis = 100_000)
        assertNotNull(hit); hit!!
        assertTrue(hit.fresh)
        assertEquals(0x22, hit.response[0].toInt() and 255)
        assertTrue(DnsWire.validResponse(q2, hit.response))
        assertEquals(200, ttl(hit.response))
    }

    @Test fun `expired answers are served stale only for a short window`() {
        val q = query(1)
        DnsCache.store(q, answer(q, 60), nowMillis = 0)
        val stale = DnsCache.lookup(q, nowMillis = 100_000)
        assertNotNull(stale); assertFalse(stale!!.fresh)
        assertEquals(DnsCache.STALE_TTL, ttl(stale.response))
        assertNull(DnsCache.lookup(q, nowMillis = (60 + DnsCache.STALE_SECONDS + 1) * 1000))
    }

    @Test fun `negative answers use the SOA minimum and failures are never cached`() {
        val q = query(1, "missing.example")
        DnsCache.store(q, nxdomain(q, 900, 120), nowMillis = 0)
        assertTrue(DnsCache.lookup(q, nowMillis = 100_000)!!.fresh)
        assertFalse(DnsCache.lookup(q, nowMillis = 130_000)!!.fresh)
        val failing = query(2, "servfail.example")
        DnsCache.store(failing, answer(failing, 300, rcode = 2), nowMillis = 0)
        assertNull(DnsCache.lookup(failing, nowMillis = 0))
        val truncated = query(3, "tc.example")
        DnsCache.store(truncated, answer(truncated, 300, truncated = true), nowMillis = 0)
        assertNull(DnsCache.lookup(truncated, nowMillis = 0))
        val zero = query(4, "zero.example")
        DnsCache.store(zero, answer(zero, 0), nowMillis = 0)
        assertNull(DnsCache.lookup(zero, nowMillis = 0))
    }

    @Test fun `type and checking-disabled flag are part of the key and the cache is bounded`() {
        val a = query(1, type = 1)
        DnsCache.store(a, answer(a, 300), nowMillis = 0)
        assertNull(DnsCache.lookup(query(2, type = 28), nowMillis = 0))
        assertNull(DnsCache.lookup(query(3, flags = 0x0110), nowMillis = 0))
        repeat(DnsCache.MAX_ENTRIES + 10) { i -> val q = query(i, "n$i.example"); DnsCache.store(q, answer(q, 300), nowMillis = 0) }
        assertNull(DnsCache.lookup(query(9, "n0.example"), nowMillis = 0))
        assertNotNull(DnsCache.lookup(query(9, "n${DnsCache.MAX_ENTRIES + 9}.example"), nowMillis = 0))
    }

    @Test fun `cached TTLs respect the remaining fresh and stale windows`() {
        val q = query(1)
        DnsCache.store(q, answer(q, 86400), nowMillis = 0)
        val expiry = DnsCache.MAX_TTL * 1000
        assertEquals(1L, ttl(DnsCache.lookup(q, expiry - 1000)!!.response))
        val staleExpiry = expiry + DnsCache.STALE_SECONDS * 1000
        assertEquals(1L, ttl(DnsCache.lookup(q, staleExpiry - 1000)!!.response))
        assertNull(DnsCache.lookup(q, staleExpiry))
    }

    @Test fun `negative cache hits expose the aged SOA minimum`() {
        val q = query(1)
        DnsCache.store(q, nxdomain(q, 900, 120), nowMillis = 0)
        val response = DnsCache.lookup(q, nowMillis = 100_000)!!.response
        assertEquals(20, java.nio.ByteBuffer.wrap(response, q.size + 6, 4).int)
    }

    @Test fun `recursion and authenticated data preferences separate cache entries`() {
        val q = query(1)
        DnsCache.store(q, answer(q, 300), nowMillis = 0)
        assertNull(DnsCache.lookup(query(2, flags = 0), nowMillis = 0))
        assertNull(DnsCache.lookup(query(3, flags = 0x0120), nowMillis = 0))
    }

    @Test fun `cached bytes are copies`() {
        val q = query(1)
        val original = answer(q, 300)
        DnsCache.store(q, original, nowMillis = 0)
        original[original.size - 1] = 0
        val hit = DnsCache.lookup(q, nowMillis = 0)!!
        assertArrayEquals(byteArrayOf(93, 184.toByte(), 216.toByte(), 34), hit.response.copyOfRange(hit.response.size - 4, hit.response.size))
    }

    private fun opt(packet: ByteArray, code: Int, size: Int = 1232): ByteArray =
        packet.copyOf().apply { this[11] = 1 } + byteArrayOf(
            0, 0, 41, (size ushr 8).toByte(), size.toByte(), 0, 0, 0, 0, 0, 12, 0, code.toByte(), 0, 8
        ) + ByteArray(8)

    @Test fun clientSpecificOptionsAreNeverSharedAcrossQueries() {
        val q = query(10)
        for (code in listOf(8, 10, 3)) {
            val scoped = opt(q, code)
            assertTrue(DnsWire.validQuery(scoped))
            assertNull(DnsCache.key(scoped))
            DnsCache.store(q, opt(answer(q, 60), code), 0)
            assertNull(DnsCache.lookup(q, 1000))
        }
        val padded = opt(q, 12)
        DnsCache.store(padded, opt(answer(q, 60), 12), 0)
        assertNotNull(DnsCache.lookup(padded, 1000))
        assertNull(DnsCache.lookup(opt(q, 12, 512), 1000))
        assertNull(DnsCache.lookup(q, 1000))
    }

    @Test fun negativeAnswersExpireWithShorterAliasLifetime() {
        val q = query(1)
        val negative = nxdomain(q, 900, 120)
        val alias = byteArrayOf(-64, 12, 0, 5, 0, 1, 0, 0, 0, 5, 0, 4, 1, 97, -64, 12)
        val packet = negative.copyOf(q.size).apply { this[7] = 1 } + alias + negative.copyOfRange(q.size, negative.size)
        DnsCache.store(q, packet, 0)
        assertTrue(DnsCache.lookup(q, 4000)!!.fresh)
        assertFalse(DnsCache.lookup(q, 5000)!!.fresh)
    }

    @Test fun noDataAfterAliasRespectsShorterNegativeSoaMinimum() {
        val q = query(1, type = 28)
        val negative = nxdomain(q, 900, 5)
        val alias = byteArrayOf(-64, 12, 0, 5, 0, 1, 0, 0, 0, 60, 0, 4, 1, 97, -64, 12)
        val header = negative.copyOf(q.size).apply {
            this[3] = 0x80.toByte()
            this[7] = 1
        }
        DnsCache.store(q, header + alias + negative.copyOfRange(q.size, negative.size), 0)
        assertTrue(DnsCache.lookup(q, 4000)!!.fresh)
        assertFalse(DnsCache.lookup(q, 5000)!!.fresh)
    }
}
