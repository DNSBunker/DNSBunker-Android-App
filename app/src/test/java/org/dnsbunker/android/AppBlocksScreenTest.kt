package org.dnsbunker.android

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.drawable.ColorDrawable
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import org.dnsbunker.android.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
class AppBlocksScreenTest {
    private val game = AskingApp("Game", "test.game")
    private val mail = AskingApp("Mail", "test.mail")

    private fun install(label: String, uid: Int, color: Int, system: Boolean = false, launcher: Boolean = true) {
        val pkg = "test." + label.lowercase()
        val app = ApplicationInfo().apply { packageName = pkg; nonLocalizedLabel = label; this.uid = uid; if (system) flags = ApplicationInfo.FLAG_SYSTEM }
        val main = ComponentName(pkg, "$pkg.Main")
        shadowOf(RuntimeEnvironment.getApplication().packageManager).run {
            installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = app; requestedPermissions = arrayOf(android.Manifest.permission.INTERNET) })
            if (!launcher) return
            addActivityIfNotPresent(main)
            addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
            setApplicationIcon(pkg, ColorDrawable(color))
        }
    }

    private fun screen(lang: String, prepare: (DnsSettings) -> DnsSettings = { it }, check: ScreenHarness.() -> Unit) {
        install("Game", 10_700, 0xffd9534f.toInt())
        install("Mail", 10_701, 0xff3f7fd0.toInt())
        install("Browser", 10_702, 0xff4caf50.toInt())
        ScreenHarness(lang) { prepare(it.copy(rememberBlocked = true)) }.use { screen ->
            try {
                screen.settle()
                AppState.update { RuntimeSnapshot(status = ProtectionStatus.ACTIVE, underlayAvailable = true, androidValidated = true) }
                screen.check()
            } finally {
                BlockedLog.enabled = false
            }
        }
    }

    private fun ScreenHarness.blocks() = UserSettings(activity).current().appBlocks

    private fun ScreenHarness.count(text: String) =
        nodes().count { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }

    @Test @Config(qualifiers = "de-rDE-w390dp-h844dp-night-xxhdpi")
    fun theStatisticsOfAnAppLeadToItsBlock() = screen("de") {
        repeat(3) { BlockedLog.record("ads.game.example", DnsWire.BlockCategory.PRO, app = game) }
        for (app in listOf(game, mail)) BlockedLog.record("tracker.example.net", DnsWire.BlockCategory.TIF, app = app)
        tap(R.string.nav_statistics)
        assertNotNull(find(R.string.blocked_by_app))
        assertEquals(1, count("ads.game.example"))
        capture("app-statistics")
        tap("Game")
        assertEquals(2, count("ads.game.example"))
        capture("app-statistics-open")
        tap(R.string.app_blocks_title)
        await("Game")
        assertNull("the search starts with the chosen app", find("Mail"))
        click(icon(activity.getString(R.string.app_block_mobile, "Game")))
        assertNotNull(find(R.string.app_blocked_mobile))
        capture("app-block")
        tap(R.string.apps_done)
        assertEquals(AppBlocks(mobile = setOf("test.game")), blocks())

        tap(R.string.nav_settings)
        tap(R.string.section_apps)
        assertNotNull(find(activity.getString(R.string.app_blocks_summary, 0, 1)))
        capture("settings-apps")
        tap(R.string.app_blocks_title)
        await("Browser")
        capture("app-blocks")
        click(icon(activity.getString(R.string.app_block_wifi, "Browser")))
        assertNotNull(find(R.string.app_blocked_wifi))
        tap(R.string.cancel)
        assertEquals(AppBlocks(mobile = setOf("test.game")), blocks())
    }

    @Test @Config(qualifiers = "de-rDE-w390dp-h844dp-notnight-xxhdpi")
    fun blockingASystemAppNeedsAConfirmation() = screen("de") {
        install("Dialer", 10_703, 0xff8e44ad.toInt(), system = true)
        install("Service", 10_704, 0xff8e44ad.toInt(), system = true, launcher = false)
        install("Keyboard", 10_705, 0xff8e44ad.toInt(), launcher = false)
        fun note(text: Int) = activity.getString(R.string.apps_system_tag) + " · " + activity.getString(text)
        fun toggle(action: Int, app: String) = click(icon(activity.getString(action, app)))
        tap(R.string.nav_settings)
        tap(R.string.section_apps)
        tap(R.string.app_blocks_title)
        await("Dialer")
        assertNotNull("an app without an icon may go online as well", find("Keyboard"))
        assertNotNull(find(activity.getString(R.string.apps_system_tag) + " · test.dialer"))
        assertNull(find("Service"))

        toggle(R.string.app_block_wifi, "Dialer")
        assertNotNull(find(activity.getString(R.string.app_block_system_body, "Dialer").replace("*", "")))
        capture("app-block-system")
        tap(R.string.cancel)
        assertNull(find(note(R.string.app_blocked_wifi)))
        toggle(R.string.app_block_wifi, "Dialer")
        confirm(R.string.app_block_system_confirm, seconds = 5)
        assertNotNull(find(note(R.string.app_blocked_wifi)))
        toggle(R.string.app_block_mobile, "Dialer")
        assertNotNull("the user already knows", find(note(R.string.app_blocked)))
        toggle(R.string.app_block_mobile, "Keyboard")
        assertNotNull("only system apps need the warning", find(R.string.app_blocked_mobile))

        tap(R.string.apps_show_system)
        await("Service")
        toggle(R.string.app_block_mobile, "Service")
        back()
        assertNull(find(R.string.app_block_system_title))
        tap(R.string.apps_done)
        assertEquals(AppBlocks(setOf("test.dialer"), setOf("test.dialer", "test.keyboard")), blocks())
    }

    @Test @Config(qualifiers = "fr-rFR-w390dp-h844dp-notnight-xxhdpi")
    fun aBlockedAppCanBeReleasedFromTheList() =
        screen("fr", { it.copy(appBlocks = AppBlocks(setOf("test.game"), setOf("test.game")), excludedApps = setOf("test.mail")) }) {
            BlockedLog.record("news.example", DnsWire.BlockCategory.APP, app = game)
            tap(R.string.nav_statistics)
            tap("news.example")
            assertNotNull(find(R.string.blocked_by_app_rule))
            assertNull("the domain itself is fine", find(R.string.rules_allow) ?: find(R.string.blocked_report))
            capture("app-block-domain")
            tap(R.string.app_blocks_title)
            await("Game")
            assertNotNull(find(R.string.app_blocked))
            type(R.string.apps_search, "mail")
            assertNotNull(find(R.string.app_excluded))
            assertTrue(icon(activity.getString(R.string.app_block_wifi, "Mail")).config.contains(SemanticsProperties.Disabled))
            type(R.string.apps_search, "")
            capture("app-blocks")
            for (action in listOf(R.string.app_block_wifi, R.string.app_block_mobile)) click(icon(activity.getString(action, "Game")))
            tap(R.string.apps_done)
            assertEquals(AppBlocks(), blocks())
        }
}
