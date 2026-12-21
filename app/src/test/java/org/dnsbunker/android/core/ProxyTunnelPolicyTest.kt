package org.dnsbunker.android.core

import org.dnsbunker.android.vpn.PortalPolicy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ProxyTunnelPolicyTest {
    private val saved = DnsSettings(
        exemptSsids = setOf("Home"),
        trustedLocalDnsSsids = setOf("Home"),
        allowLocalPlaintext = true,
        splitDnsSuffixes = "office.example",
        allowBypass = true,
        excludedApps = setOf("test.manual"),
        compatibilityApps = setOf(ANDROID_AUTO),
        fallbackMode = FallbackMode.SYSTEM,
    )

    @Test fun everyProxySuspendsDirectRoutesAndKeepsExplicitExceptions() {
        for (kind in AppProxy.Kind.entries) {
            val configured = saved.copy(proxy = AppProxy(kind, "127.0.0.1", 9050))
            val profile = configured.forTunnel()
            assertFalse(WifiPolicy.exempt("Home", profile.exemptSsids, false))
            assertFalse(WifiPolicy.allowLocal("Home", profile.trustedLocalDnsSsids, profile.allowLocalPlaintext))
            assertFalse(profile.allowBypass)
            assertFalse(profile.splitDnsEnabled)
            assertEquals(saved.splitDnsSuffixes, profile.splitDnsSuffixes)
            assertEquals(FallbackMode.KILLSWITCH, profile.fallbackMode)
            val exclusions = setOf("test.manual", ANDROID_AUTO)
            assertEquals(if (kind == AppProxy.Kind.ORBOT) exclusions + AppProxy.ORBOT_PACKAGE else exclusions, profile.tunnelExclusions)
            assertEquals(configured.proxy, PortalPolicy.restrict(profile).proxy)
            assertEquals(saved, configured.copy(proxy = null).forTunnel())
        }
    }

    @Test fun staleEditorCannotSilentlyDisableProxyAndProxyChangesInvalidateOldProfiles() {
        val app = RuntimeEnvironment.getApplication()
        val editor = UserSettings(app)
        editor.update { saved }
        val other = UserSettings(app)
        val proxy = AppProxy(AppProxy.Kind.ORBOT, "127.0.0.1", 9050)
        editor.update { it.copy(proxy = proxy) }
        assertFalse(other.matchesProxy(saved))
        other.update { it.copy(advancedStats = true) }
        val active = editor.current().forTunnel()
        assertTrue(editor.matchesProxy(active))
        assertEquals(proxy, active.proxy)
        assertTrue(active.exemptSsids.isEmpty())
        other.update { it.copy(proxy = proxy.copy(port = 9150)) }
        assertFalse(editor.matchesProxy(active))
        other.update { it.copy(proxy = null) }
        assertEquals(saved.copy(advancedStats = true), editor.current().forTunnel())
    }
}
