package org.dnsbunker.android

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import org.dnsbunker.android.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
class ScreenPreviewTest {
    @Test @Config(qualifiers = "en-rUS-w390dp-h844dp-night-xxhdpi")
    fun englishNavigation() = preview("en")

    @Test @Config(sdk = [29], qualifiers = "de-rDE-w390dp-h844dp-night-xxhdpi")
    fun germanNavigation() = preview("de")

    private fun preview(lang: String) = ScreenHarness(lang).use { screen ->
        with(screen) {
            val pulsePositions = mutableSetOf<Int>()
            settle()
            val counts = listOf(70L, 47, 105, 97, 72, 32, 54, 60, 117, 86, 51, 57, 78, 95, 92, 48, 41, 96, 80, 52, 30, 66, 104, 54)
            val blocked = counts.map { it / 6 }
            AppState.update {
                RuntimeSnapshot(status = ProtectionStatus.ACTIVE, underlayAvailable = true, transport = "DoH/2 · SNI",
                    androidValidated = true, queries = counts.sum(), blocked = blocked.sum(), blockedPro = blocked.sum() - 88, blockedTif = 78, blockedOther = 10,
                    recentActivity = counts, recentBlocked = blocked,
                    warmSamples = 910, warmTotalMillis = 18200, cacheHits = 561, lastActivity = DnsActivity.ANSWERED,
                    lastActivityMillis = System.currentTimeMillis())
            }
            settle()
            capture("home")
            assertNotNull(find(R.string.status_active))
            AppState.recordQuery(23, true)
            repeat(19) { index ->
                frame()
                if (lang == "de") capture("pulse-$index") { bitmap ->
                    (1000 downTo 100).firstOrNull {
                        val pixel = bitmap.getPixel(it, 381)
                        android.graphics.Color.green(pixel) > 160 && android.graphics.Color.red(pixel) < 70
                    }?.let(pulsePositions::add)
                }
            }
            if (lang == "de") assertTrue(pulsePositions.size >= 4)
            tap(R.string.activity_title)
            assertNotNull(find(R.string.statistics_title))
            capture("stats")
            tap(R.string.advanced_stats_title)
            assertNotNull(find(R.string.stats_persist_title))
            val scroll = nodes().firstNotNullOf { it.config.getOrNull(SemanticsActions.ScrollBy)?.action }
            scroll(0f, 1240f)
            settle()
            capture("storage")
            tap(R.string.nav_settings)
            assertNotNull(find(R.string.section_wifi))
            capture("settings")
            tap(R.string.section_protection)
            assertNotNull(find(R.string.watchdog))
            activity.onBackPressedDispatcher.onBackPressed()
            settle()
            assertNotNull(find(R.string.status_active))
            tap(R.string.nav_settings)
            assertNotNull(find(R.string.watchdog))
            tap(R.string.section_protection)
            tap(R.string.section_advanced)
            capture("advanced")
            tap(R.string.booster_title)
            assertFalse(UserSettings(activity).current().dnsBooster)
        }
    }
}
