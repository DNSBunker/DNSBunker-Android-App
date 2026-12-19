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
        val client = DnsClient(controller.get(), null, DnsSettings(), transportOverride = listOf(transport))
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
