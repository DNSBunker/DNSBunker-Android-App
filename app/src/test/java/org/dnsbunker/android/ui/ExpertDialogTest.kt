package org.dnsbunker.android.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExpertDialogTest {
    @Test fun onlyMarkedPassagesAreRed() {
        val text = highlighted("*Careful:* “%1\$s” may *stop working*. Remove the block.", Color.Red, "5*Star %s")
        assertEquals("Careful: “5*Star %s” may stop working. Remove the block.", text.text)
        assertEquals(listOf("Careful:", "stop working"), text.spanStyles.map { text.text.substring(it.start, it.end) })
        assertEquals(setOf(Color.Red), text.spanStyles.map { it.item.color }.toSet())
    }
}
