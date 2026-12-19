package org.dnsbunker.android.core

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsIntegrationTest {
    @Test fun changingCompatibilityKeepsManualExclusionsAndOrbotSeparate() {
        val proxy = AppProxy(AppProxy.Kind.ORBOT, "127.0.0.1", 9050)
        val watch = "com.google.android.apps.wear.companion"
        val manual = setOf("test.manual", ANDROID_AUTO)
        val profile = DnsSettings(proxy = proxy, excludedApps = manual, compatibilityApps = setOf(watch, ANDROID_AUTO))
        assertEquals(manual + watch + AppProxy.ORBOT_PACKAGE, profile.tunnelExclusions)
        assertEquals(manual, profile.copy(compatibilityApps = emptySet()).appExclusions)
        assertEquals(setOf("test.manual", watch), profile.withAndroidAuto(false).appExclusions)
        val updated = profile.withExclusions(profile.appExclusions + "test.new")
        assertEquals(manual + "test.new", updated.excludedApps)
        assertFalse("com.google.android.gms" in companionPackages)
    }

    @Test fun selectionAndOptInRoundTripWithoutEnablingByDefault() {
        val context = RuntimeEnvironment.getApplication()
        val settings = UserSettings(context)
        assertFalse(settings.current().advancedStats)
        assertTrue(settings.current().compatibilityApps.isEmpty())
        assertEquals(TransportSelection(), settings.current().transportSelection)
        val choice = TransportSelection(setOf("DoT"), setOf("IP"))
        settings.update { it.copy(advancedStats = true, transportSelection = choice, compatibilityApps = setOf(ANDROID_AUTO)) }
        val saved = UserSettings(context).current()
        assertTrue(saved.advancedStats)
        assertEquals(choice, saved.transportSelection)
        assertEquals(setOf(ANDROID_AUTO), saved.tunnelExclusions)
        assertTrue(saved.excludedApps.isEmpty())
    }
}
