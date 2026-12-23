package org.dnsbunker.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.compositionContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.view.descendants
import java.io.Closeable
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.dnsbunker.android.core.AppState
import org.dnsbunker.android.core.DnsSettings
import org.dnsbunker.android.core.UserSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

internal class ScreenHarness(private val lang: String, saved: Bundle? = null, prepare: (DnsSettings) -> DnsSettings = { it }) : Closeable {
    private val metrics = RuntimeEnvironment.getApplication().resources.displayMetrics
    private val width = metrics.widthPixels
    private val height = metrics.heightPixels
    private val previous = AppState.snapshot.value
    private val controller = Robolectric.buildActivity(MainActivity::class.java)
    val activity: MainActivity = controller.get()
    private val clock = BroadcastFrameClock()
    private val context = Dispatchers.Main.immediate + clock
    private val recomposer = Recomposer(context)
    private val session = CoroutineScope(context).launch { recomposer.runRecomposeAndApplyChanges() }
    private val directory = File("build/screenshots").apply { mkdirs() }
    private var nanos = 1_000_000_000L

    init {
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        UserSettings(activity).update { prepare(it.copy(updateCheck = false)) }
        controller.create(saved)
        activity.findViewById<View>(android.R.id.content).compositionContext = recomposer
        controller.start()
        if (saved != null) controller.restoreInstanceState(saved)
        controller.resume().visible()
    }

    fun save(): Bundle {
        val state = Bundle()
        controller.saveInstanceState(state)
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(state)
            parcel.setDataPosition(0)
            return requireNotNull(parcel.readBundle(javaClass.classLoader))
        } finally {
            parcel.recycle()
        }
    }

    private val screen = activity.window.decorView as ViewGroup
    private val window get() = ShadowDialog.getShownDialogs().lastOrNull { it.isShowing }
    private val dialog get() = window?.window?.decorView as? ViewGroup

    fun frame() {
        shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
        Snapshot.sendApplyNotifications()
        clock.sendFrame(nanos)
        nanos += 50_000_000L
    }

    private fun arrange() {
        screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        screen.layout(0, 0, width, height)
        dialog?.let {
            it.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST))
            it.layout(0, 0, it.measuredWidth, it.measuredHeight)
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    fun settle() = repeat(3) {
        repeat(10) { frame() }
        arrange()
        root.measureAndLayoutForTest()
    }

    private val root get() = (dialog ?: screen).descendants.filterIsInstance<RootForTest>().first()

    val dialogOpen get() = dialog != null

    fun nodes(): List<SemanticsNode> {
        fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
        return all(root.semanticsOwner.rootSemanticsNode)
    }

    fun cutTexts(): List<String> {
        fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
        return all(root.semanticsOwner.unmergedRootSemanticsNode).filterNot { it.config.contains(SemanticsActions.SetText) }.flatMap { node ->
            mutableListOf<TextLayoutResult>().also { node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }
        }.filter { result ->
            val lines = result.multiParagraph
            result.layoutInput.overflow != TextOverflow.Ellipsis && (lines.didExceedMaxLines || lines.height > result.size.height + 1 ||
                (0 until lines.lineCount).any { lines.getLineRight(it) - lines.getLineLeft(it) > result.size.width + 1 })
        }.map { it.layoutInput.text.text }
    }

    fun back() {
        val window = window
        if (window != null) window.onBackPressed()
        else if (activity.onBackPressedDispatcher.hasEnabledCallbacks()) activity.onBackPressedDispatcher.onBackPressed()
        settle()
    }

    fun find(text: String): SemanticsNode? = nodes().firstOrNull { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }
    fun find(id: Int): SemanticsNode? = find(activity.getString(id))

    fun await(text: String) {
        repeat(100) {
            settle()
            if (find(text) != null) return settle()
            Thread.sleep(20)
        }
        throw AssertionError("$text did not appear, only " + nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() })
    }

    fun tap(text: String) = click(requireNotNull(find(text)) { "$text is not on the screen" })
    fun tap(id: Int) = tap(activity.getString(id))

    fun icon(action: String): SemanticsNode = nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(action) == true }

    fun click(node: SemanticsNode) {
        assertFalse("a tap has no effect here", node.config.contains(SemanticsProperties.Disabled))
        assertTrue(node.config[SemanticsActions.OnClick].action?.invoke() == true)
        settle()
    }

    fun confirm(label: Int, seconds: Int) {
        val text = activity.getString(label)
        fun waiting() = nodes().firstOrNull { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith("$text (") } == true }
        val started = nanos
        while (true) {
            val button = waiting() ?: break
            assertTrue("$text has to wait", button.config.contains(SemanticsProperties.Disabled))
            assertTrue("$text waits too long", nanos - started < (seconds + 2) * 1_000_000_000L)
            settle()
        }
        assertTrue("$text comes too early", nanos - started > (seconds - 4) * 1_000_000_000L)
        tap(text)
    }

    private fun field(label: Int) = nodes().first { node ->
        node.config.contains(SemanticsActions.SetText) && node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == activity.getString(label) } == true
    }

    fun type(label: Int, text: String) {
        assertTrue(field(label).config[SemanticsActions.SetText].action?.invoke(AnnotatedString(text)) == true)
        settle()
    }

    fun typed(label: Int): String = field(label).config[SemanticsProperties.EditableText].text

    fun capture(id: String, inspect: (Bitmap) -> Unit = {}) {
        val view = dialog ?: screen
        view.requestLayout()
        arrange()
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File(directory, "$lang-$id.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        inspect(bitmap)
        bitmap.recycle()
    }

    override fun close() {
        controller.pause().stop().destroy()
        recomposer.cancel()
        session.cancel()
        AppState.update { previous }
    }
}
