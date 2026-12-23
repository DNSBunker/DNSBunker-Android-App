package org.dnsbunker.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.platform.compositionContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.descendants
import java.io.File
import java.util.concurrent.TimeUnit
import org.dnsbunker.android.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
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

    private fun preview(lang: String) {
        val previous = AppState.snapshot.value
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        val activity = controller.get()
        android.provider.Settings.Global.putFloat(activity.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        UserSettings(activity).update { it.copy(updateCheck = false) }
        val clock = BroadcastFrameClock()
        val context = Dispatchers.Main.immediate + clock
        val recomposer = Recomposer(context)
        val session = CoroutineScope(context).launch { recomposer.runRecomposeAndApplyChanges() }
        controller.create()
        activity.findViewById<View>(android.R.id.content).compositionContext = recomposer
        controller.start().resume().visible()
        var nanos = 1_000_000_000L
        fun frame() {
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
            clock.sendFrame(nanos)
            nanos += 50_000_000L
        }
        val view = activity.window.decorView as ViewGroup
        val directory = File("build/screenshots").apply { mkdirs() }
        fun settle() {
            repeat(3) {
                repeat(10) { frame() }
                view.measure(View.MeasureSpec.makeMeasureSpec(1170, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(2532, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, 1170, 2532)
            }
        }
        fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
        fun find(id: Int): SemanticsNode? {
            val root = view.descendants.filterIsInstance<RootForTest>().first()
            return nodes(root.semanticsOwner.rootSemanticsNode).firstOrNull {
                it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == activity.getString(id) } == true
            }
        }
        fun tap(id: Int) {
            val click = requireNotNull(find(id)).config[SemanticsActions.OnClick]
            assertTrue(click.action?.invoke() == true)
            settle()
        }
        val pulsePositions = mutableSetOf<Int>()
        fun capture(id: String) {
            view.requestLayout()
            view.measure(View.MeasureSpec.makeMeasureSpec(1170, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2532, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 1170, 2532)
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(directory, "$lang-$id.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (id.startsWith("pulse-")) {
                val y = 381
                val x = (1000 downTo 100).firstOrNull {
                    val pixel = bitmap.getPixel(it, y)
                    android.graphics.Color.green(pixel) > 160 && android.graphics.Color.red(pixel) < 70
                }
                if (x != null) pulsePositions.add(x)
            }
            bitmap.recycle()
        }
        try {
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
                if (lang == "de") capture("pulse-$index")
            }
            if (lang == "de") assertTrue(pulsePositions.size >= 4)
            tap(R.string.activity_title)
            assertNotNull(find(R.string.statistics_title))
            capture("stats")
            tap(R.string.advanced_stats_title)
            assertNotNull(find(R.string.stats_persist_title))
            val root = view.descendants.filterIsInstance<RootForTest>().first()
            val scroll = nodes(root.semanticsOwner.rootSemanticsNode).firstNotNullOf {
                it.config.getOrNull(SemanticsActions.ScrollBy)?.action
            }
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
        } finally {
            controller.pause().stop().destroy()
            recomposer.cancel()
            session.cancel()
            AppState.update { previous }
        }
    }
}
