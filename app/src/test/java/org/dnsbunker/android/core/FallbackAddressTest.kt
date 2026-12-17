package org.dnsbunker.android.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FallbackAddressTest {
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
