package org.dnsbunker.android.core

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AppBlocksTest {
    private val blocks = AppBlocks(wifi = setOf("test.mail", "test.game"), mobile = setOf("test.mail"))

    @Test fun everyNetworkHasItsOwnList() {
        assertEquals(blocks, AppBlocks().withWifi("test.mail", true).withMobile("test.mail", true).withWifi("test.game", true))
        assertEquals(blocks.wifi, blocks.on(mobileData = false))
        assertEquals(blocks.mobile, blocks.on(mobileData = true))
        assertEquals(setOf("test.mail", "test.game"), blocks.all)
        assertEquals(AppBlocks(wifi = setOf("test.game")), blocks.withWifi("test.mail", false).withMobile("test.mail", false))
    }

    @Test fun blocksSurviveARestart() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals(AppBlocks(), UserSettings(context).current().appBlocks)
        for (saved in listOf(blocks, blocks.copy(local = false))) {
            UserSettings(context).update { it.copy(appBlocks = saved) }
            assertEquals(saved, UserSettings(context).current().appBlocks)
        }
    }

    @Test fun anExcludedAppIsNotBlockedButKeepsItsEntry() {
        val settings = DnsSettings(excludedApps = setOf("test.mail"), appBlocks = blocks)
        assertEquals(AppBlocks(wifi = setOf("test.game")), settings.activeAppBlocks)
        assertEquals(blocks, settings.copy(excludedApps = emptySet()).activeAppBlocks)
        assertFalse(settings.copy(appBlocks = blocks.copy(local = false)).activeAppBlocks.local)
        val orbot = DnsSettings(proxy = AppProxy(AppProxy.Kind.ORBOT, "127.0.0.1", 9050), appBlocks = AppBlocks(wifi = setOf(AppProxy.ORBOT_PACKAGE)))
        assertEquals(AppBlocks(), orbot.activeAppBlocks)
    }
}
