package org.dnsbunker.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import java.io.File
import java.util.concurrent.TimeUnit
import org.dnsbunker.android.core.*
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], instrumentedPackages = ["org.dnsbunker.android.ui"], qualifiers = "de-rDE-w390dp-h844dp-mdpi")
class ProtectionRenderTest {
    @Test fun protectionScreenRendersDistinctStates() {
        val previous = AppState.snapshot.value
        val directory = File("build/screenshots").apply { mkdirs() }
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        UserSettings(controller.get()).update { it.copy(updateCheck = false) }
        controller.setup()
        val view = controller.get().window.decorView
        try {
            for (state in listOf(ProtectionStatus.ACTIVE, ProtectionStatus.OFF, ProtectionStatus.DEGRADED)) {
                val active = state == ProtectionStatus.ACTIVE
                AppState.update {
                    RuntimeSnapshot(
                        status = state,
                        androidValidated = active,
                        underlayAvailable = true,
                        transport = if (active) "DoH/2 · IP" else "—",
                        detail = controller.get().getString(if (active) R.string.active_detail else R.string.health_failed),
                    )
                }
                if (active) AppState.recordQuery(32, true)
                shadowOf(Looper.getMainLooper()).idleFor(1500, TimeUnit.MILLISECONDS)
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(390, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(844, View.MeasureSpec.EXACTLY),
                )
                view.layout(0, 0, 390, 844)
                val bitmap = Bitmap.createBitmap(390, 844, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                File(directory, "$state.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                val greenIndicator = (65..215).any { y ->
                    (130..260).any { x -> bitmap.getPixel(x, y) == 0xFF36D6A0.toInt() }
                }
                assertEquals("Protection indicator for $state", active, greenIndicator)
            }
        } finally {
            controller.pause().stop().destroy()
            AppState.update { previous }
        }
    }
}
