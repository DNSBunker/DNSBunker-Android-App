package org.dnsbunker.android.vpn

import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import org.dnsbunker.android.core.DnsSettings
import org.dnsbunker.android.core.DomainRules
import org.dnsbunker.android.core.FallbackMode
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PortalPolicyTest {
    private fun handler(name: String, system: Boolean = true) = ActivityInfo().apply {
        enabled = true
        exported = true
        applicationInfo = ApplicationInfo().apply {
            packageName = name
            enabled = true
            uid = 10234
            flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0
        }
    }

    @Test fun onlyAnUnambiguousSystemLoginAppWithItsOwnUidCanBypass() {
        val login = handler("system.login")
        val fake = handler("fake.login", false)
        fun select(vararg handlers: ActivityInfo) = PortalPolicy.select(handlers.toList()) { arrayOf("system.login") }
        assertEquals("system.login", select(login, fake))
        assertEquals("system.login", select(login, login))
        assertNull(select(fake))
        assertNull(select(login, handler("other.system")))
        assertNull(PortalPolicy.select(listOf(login)) { arrayOf("system.login", "other") })
        assertNull(PortalPolicy.select(listOf(login)) { null })
        login.exported = false
        assertNull(select(login))
    }

    @Test fun exceptionRequiresCaptiveWifiAndPermissionWithinTheTimeLimit() {
        for (mask in 0..31) {
            assertEquals(mask == 11, PortalPolicy.permit(mask and 1 != 0, mask and 2 != 0,
                mask and 4 != 0, mask and 8 != 0, mask and 16 != 0))
        }
    }

    @Test fun spoofedWifiNameCannotEnableRouterDnsOrSystemFallbackDuringSignIn() {
        val saved = DnsSettings(exemptSsids = setOf("Home"), trustedLocalDnsSsids = setOf("Home"),
            allowLocalPlaintext = true, allowBypass = true, fallbackMode = FallbackMode.SYSTEM,
            domainRules = DomainRules(setOf("allowed.example"), setOf("blocked.example"), "tls://dns.example"))
        val restricted = PortalPolicy.restrict(saved)
        assertTrue(restricted.exemptSsids.isEmpty())
        assertFalse(restricted.allowLocalPlaintext)
        assertFalse(restricted.allowBypass)
        assertEquals(FallbackMode.KILLSWITCH, restricted.effectiveFallbackMode)
        assertNull(restricted.exceptionServer)
        val network = saved.copy(domainRules = saved.domainRules.copy(server = DomainRules.NETWORK))
        assertTrue(network.answersExceptions)
        assertFalse(PortalPolicy.restrict(network).answersExceptions)
        assertEquals(saved.domainRules.blocked, restricted.domainRules.blocked)
        assertEquals(FallbackMode.SYSTEM, saved.effectiveFallbackMode)
        assertTrue(saved.allowLocalPlaintext)
    }
}
