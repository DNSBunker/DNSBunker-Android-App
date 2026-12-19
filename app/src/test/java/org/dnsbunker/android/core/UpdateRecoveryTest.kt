package org.dnsbunker.android.core

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class UpdateRecoveryTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val original = AppState.snapshot.value

    @Before fun reset() {
        AppState.update { it.copy(updateState = UpdateState.IDLE, updateVersion = null, updateNotes = null) }
    }

    @After fun cleanup() {
        runBlocking { Updater.check(UserSettings(context), force = true) { null } }
        AppState.update { original }
    }

    @Test fun recentUpdateIsRestoredWithoutFetchingAfterProcessRestart() = runBlocking {
        UserSettings(context).recordUpdateCheck(System.currentTimeMillis(), "v99.1.2", "New features")
        val restored = Updater.check(UserSettings(context)) { error("Unexpected request") }
        val url = "https://github.com/DNSBunker/DNSBunker-Android-App/releases/download/v99.1.2"
        assertEquals(Release("99.1.2", "DNSBunker-99.1.2.apk", "$url/DNSBunker-99.1.2.apk", "$url/SHA256SUMS", "New features"), restored)
        assertEquals(restored, Updater.available)
        assertEquals(UpdateState.AVAILABLE, AppState.snapshot.value.updateState)
        assertEquals("99.1.2", AppState.snapshot.value.updateVersion)
        assertEquals("New features", AppState.snapshot.value.updateNotes)
    }

    @Test fun neverRestoresInvalidOrInstalledTags() = runBlocking {
        val settings = UserSettings(context)
        for (tag in listOf("v99.1.2/../../evil", "v${Updater.currentVersion()}", "v0.0.0")) {
            settings.recordUpdateCheck(System.currentTimeMillis(), tag, "Ignored")
            assertNull(Updater.check(settings) { error("Unexpected request") })
            assertNull(Updater.available)
            assertEquals(UpdateState.IDLE, AppState.snapshot.value.updateState)
        }
    }

    @Test fun automaticFailuresBackOffAcrossProcessRestartButManualChecksAreImmediate() = runBlocking {
        val settings = UserSettings(context)
        var calls = 0
        Updater.check(settings) { calls++; throw IOException("offline") }
        Updater.check(UserSettings(context)) { calls++; null }
        assertEquals(1, calls)
        assertFalse(Updater.retryDue(100L, 900099L))
        assertTrue(Updater.retryDue(100L, 900100L))
        assertTrue(Updater.retryDue(100L, 99L))
        Updater.check(settings, force = true) { calls++; null }
        assertEquals(2, calls)
        assertEquals(0L, settings.lastUpdateFailure())
    }

    @Test fun disabledChecksNeverFetchAutomatically() = runBlocking {
        val settings = UserSettings(context)
        settings.update { it.copy(updateCheck = false) }
        var calls = 0
        Updater.check(UserSettings(context)) { calls++; null }
        assertEquals(0, calls)
        assertEquals(UpdateState.IDLE, AppState.snapshot.value.updateState)
    }
}
