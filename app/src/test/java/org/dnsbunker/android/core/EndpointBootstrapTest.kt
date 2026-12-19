package org.dnsbunker.android.core

import java.net.InetAddress
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndpointBootstrapTest {
    private fun ip(text: String): InetAddress = InetAddress.getByName(text)
    private fun current() = DnsEndpoint.addresses.map { it.hostAddress }

    @After fun reset() {
        DnsEndpoint::class.java.getDeclaredField("addresses").apply { isAccessible = true }.set(null, DnsEndpoint.fallback)
    }

    @Test fun `unverified addresses from the network never replace known servers`() {
        reset()
        val before = current()
        val checked = mutableListOf<String>()
        val bogus = listOf("151.101.1.1", "151.101.2.2", "2a04:4e42::1", "2a04:4e42::2").map(::ip)
        assertFalse(DnsEndpoint.adopt(bogus) { checked += it.hostAddress!!; false })
        assertEquals(before, current())
        assertEquals(4, checked.size)
    }

    @Test fun `verified new address is adopted first and known ones skip verification`() {
        reset()
        val checked = mutableListOf<String>()
        val found = listOf(ip("185.250.250.61"), ip("10.0.0.7"), ip("185.250.250.99"))
        assertTrue(DnsEndpoint.adopt(found) { checked += it.hostAddress!!; true })
        assertEquals(listOf("185.250.250.99"), checked)
        assertEquals("185.250.250.61", current().first())
        assertTrue("185.250.250.99" in current())
        assertFalse("10.0.0.7" in current())
    }

    @Test fun `verification is limited to four new candidates`() {
        reset()
        var calls = 0
        DnsEndpoint.adopt((1..10).map { ip("151.101.0.$it") }) { calls++; false }
        assertEquals(4, calls)
    }

    @Test fun staleBootstrapDoesNotOpenAnyConnection() {
        reset()
        val before = current()
        assertFalse(DnsEndpoint.adopt(listOf(ip("151.101.1.1")), { false }) { error("stale connection") })
        assertEquals(before, current())
    }

    @Test fun switchingRoutesStopsFurtherVerificationAndDiscardsResults() {
        for (size in 1..2) {
            reset()
            val before = current()
            var checks = 0
            val found = (1..size).map { ip("151.101.1.$it") }
            assertFalse(DnsEndpoint.adopt(found, { checks == 0 }) { checks++; true })
            assertEquals(1, checks)
            assertEquals(before, current())
        }
    }

    @Test fun cancellingDiagnosisClosesBlockingResourcesImmediately() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val closed = CountDownLatch(1)
        val check = launch {
            ServerCheck.cancellableCheck { pending ->
                pending.track(Closeable { closed.countDown() })
                started.complete(Unit)
                closed.await(5, TimeUnit.SECONDS)
            }
        }
        withTimeout(3_000) { started.await() }
        check.cancel()
        assertTrue(closed.await(2, TimeUnit.SECONDS))
        check.join()
    }
}
