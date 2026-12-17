package org.dnsbunker.android.core

import org.junit.Assert.*
import org.junit.Test

class FallbackAddressTest {
    @Test fun presetsAreOptionalEncryptedAndOrdered() {
        assertEquals(FallbackMode.KILLSWITCH, DnsSettings().fallbackMode)
        assertTrue(DnsSettings().fallbackServers.isEmpty())
        var list = listOf("tls://dns.example")
        for (preset in FallbackPreset.entries) {
            val parsed = requireNotNull(FallbackServer.parse(preset.spec))
            assertEquals(FallbackKind.DOH, parsed.kind)
            assertEquals(443, parsed.port)
            assertEquals("/dns-query", parsed.path)
            list = preset.toggle(list)
        }
        assertEquals(listOf("dns.example", "root.hagezi.org", "wurzn.hagezi.org", "juuri.hagezi.org", "dns.rbn.gr"),
            list.map { FallbackServer.parse(it)?.host })
        val full = List(FallbackServer.LIMIT) { "tls://dns$it.example" }
        assertEquals(full, FallbackPreset.ROOT.toggle(full))
        assertEquals(list.dropLast(1), FallbackPreset.ROBIN_GROPPE.toggle(list))
    }

    @Test fun updateAssetsMustMatchRepositoryTagAndFilename() {
        val url = "https://github.com/DNSBunker/DNSBunker-Android-App/releases/download/v1.2.3/SHA256SUMS"
        assertTrue(Updater.matchesAsset(url, "v1.2.3", "SHA256SUMS"))
        assertFalse(Updater.matchesAsset(url.replace("DNSBunker/", "Other/"), "v1.2.3", "SHA256SUMS"))
        assertFalse(Updater.matchesAsset(url, "v1.2.2", "SHA256SUMS"))
        assertFalse(Updater.matchesAsset(null, "v1.2.3", "SHA256SUMS"))
    }

    @Test fun ambiguousNumericNamesAreNotServerAddresses() {
        for (host in listOf("127.1", "1234", "010.0.0.1", "192.168.01.2", "1.2.3.256")) {
            assertNull(host, FallbackServer.parse("tls://$host"))
        }
    }

    @Test fun hexLookingHostnamesStillUseNetworkBoundResolution() {
        val server = requireNotNull(FallbackServer.parse("tls://dead.beef"))
        assertNull(server.literal)
    }

    @Test fun explicitPrivateAddressesRemainSupported() {
        val server = requireNotNull(FallbackServer.parse("tls://192.168.1.2"))
        assertArrayEquals(byteArrayOf(-64, -88, 1, 2), server.literal?.address)
        assertNotNull(FallbackServer.parse("https://[fd00::1]/dns-query")?.literal)
        assertNull(FallbackServer.parse("tls://[::1]"))
    }
}
