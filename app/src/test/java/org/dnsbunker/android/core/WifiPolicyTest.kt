package org.dnsbunker.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class WifiPolicyTest {
    @Test fun ambiguousQuotesCannotMatchAnotherNetwork() {
        val rules = setOf("Home")
        for (ssid in listOf("\"Home", "Home\"", "\"\"Home\"\"", "\"\"Home\"", "\"Home\"\"")) {
            assertFalse(WifiPolicy.exempt(ssid, rules, false))
            assertFalse(WifiPolicy.allowLocal(ssid, rules, true))
        }
    }

    @Test fun paddedPlaceholdersAreUnavailable() {
        for (ssid in listOf(" <unknown SSID> ", "\"<UNKNOWN SSID> \"", "0X", " 0x ")) {
            assertNull(WifiPolicy.normalizeSsid(ssid))
        }
    }

    @Test fun spacesAndInteriorQuotesRemainSignificant() {
        val name = " My \"Network\" 1 "
        assertEquals(name, WifiPolicy.normalizeSsid("\"$name\""))
        assertFalse(WifiPolicy.exempt(name, setOf(name.trim()), false))
    }
}
