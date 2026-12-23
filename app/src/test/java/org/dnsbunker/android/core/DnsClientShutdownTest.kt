package org.dnsbunker.android.core

import java.io.IOException
import kotlinx.coroutines.*
import org.dnsbunker.android.vpn.DnsVpnService
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class DnsClientShutdownTest {
    @Test fun closingClientReleasesPendingQueries() = checkShutdown(false)
    @Test fun closingClientCannotServeStaleCache() = checkShutdown(true)

    @Test fun onlyRealQueriesReportWhetherTheConnectionWorks() = runBlocking {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        var online = true
        var records = true
        val transport = object : DnsTransport {
            override val name = "DoH/2 · IP"
            override suspend fun query(message: ByteArray): ByteArray {
                if (!online) throw IOException("offline")
                val empty = DnsWire.servfail(message).apply { this[3] = 0x80.toByte() }
                if (!records) return empty
                return empty.apply { this[7] = 1 } +
                    byteArrayOf(0xc0.toByte(), 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 93, 184.toByte(), 216.toByte(), 34)
            }
        }
        val reports = mutableListOf<Boolean>()
        val client = DnsClient(controller.get(), null, DnsSettings(), transportOverride = listOf(transport), onResult = { reports += it })
        val before = System.nanoTime()
        try {
            DnsCache.clear()
            client.resolve(DnsWire.healthQuery(), false)
            assertEquals(emptyList<Boolean>(), reports)
            assertFalse(client.resolvedSince(before))
            records = false
            client.resolve(DnsWire.addressQuery("empty.example.org", 1))
            assertEquals(emptyList<Boolean>(), reports)
            assertFalse(client.resolvedSince(before))
            records = true
            client.resolve(DnsWire.addressQuery("example.org", 1))
            assertEquals(listOf(true), reports)
            assertTrue(client.resolvedSince(before))
            val later = System.nanoTime()
            client.resolve(DnsWire.addressQuery("example.org", 1))
            assertEquals("cached answers prove nothing", listOf(true), reports)
            assertFalse(client.resolvedSince(later))
            online = false
            assertTrue(runCatching { client.resolve(DnsWire.healthQuery(), false) }.isFailure)
            assertEquals(listOf(true), reports)
            assertTrue(runCatching { client.resolve(DnsWire.addressQuery("example.net", 1)) }.isFailure)
            assertEquals(listOf(true, false), reports)
            client.close()
            assertTrue(runCatching { client.resolve(DnsWire.addressQuery("example.com", 1)) }.isFailure)
            assertEquals("a closed client says nothing about the network", listOf(true, false), reports)
        } finally {
            client.close()
            DnsCache.clear()
            controller.destroy()
        }
    }

    private fun checkShutdown(stale: Boolean) = runBlocking {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        val started = CompletableDeferred<Unit>()
        val transport = object : DnsTransport {
            override val name = "DoH/2 · IP"
            override suspend fun query(message: ByteArray): ByteArray {
                started.complete(Unit)
                awaitCancellation()
            }
            override fun close() = Unit
        }
        val client = DnsClient(controller.get(), null, DnsSettings(dnsBooster = false), transportOverride = listOf(transport))
        try {
            DnsCache.clear()
            val query = DnsWire.healthQuery()
            if (stale) {
                val answer = DnsWire.servfail(query).apply { this[3] = 0x80.toByte(); this[7] = 1 } +
                    byteArrayOf(0xc0.toByte(), 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 93, 184.toByte(), 216.toByte(), 34)
                DnsCache.store(query, answer, android.os.SystemClock.elapsedRealtime() - 90_000)
                assertFalse(requireNotNull(DnsCache.lookup(query)).fresh)
            }
            val failures = AppState.snapshot.value.failures
            val pending = async { runCatching { client.resolve(query) } }
            withTimeout(3_000) { started.await() }
            client.close()
            val result = withTimeout(1_000) { pending.await() }
            assertTrue(result.exceptionOrNull() is IOException)
            assertEquals(failures, AppState.snapshot.value.failures)
        } finally {
            client.close()
            DnsCache.clear()
            controller.destroy()
        }
    }
}
