package org.dnsbunker.android.core

import java.net.InetAddress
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
}
