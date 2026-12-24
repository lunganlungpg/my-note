package com.example.calligraphy

import android.content.Context
import android.graphics.PointF
import androidx.test.core.app.ApplicationProvider
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CustomHandwritingFont
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Someone who has drawn only a few letters gets the others from a bundled font. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PersonalFontTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val font = CustomHandwritingFont("t", "Mine", glyphs = mapOf("A" to listOf(listOf(PointF(0f, 0.7f), PointF(0.3f, 0.15f), PointF(0.6f, 0.7f)))))

    private fun width(text: String) = CalligraphyFontRenderer.measureStyledTextBounds(context, text, 0f, 0f, 100f, font.fontId, listOf(font)).width()

    @Test
    fun `words without drawn letters keep the spacing of their font`() {
        for (words in listOf("the triple title", "with it", "x² + 5x")) {
            val bundled = CalligraphyFontRenderer.measureStyledTextBounds(context, words, 0f, 0f, 96f, BuiltinCalligraphyFont.CAVEAT.id, emptyList()).width()
            assertEquals(words, bundled, width(words), 0.6f)
        }
    }

    @Test
    fun `a drawn letter takes its own room in the middle of a word`() {
        assertEquals(width("with") + width("AA") / 2f + width("title"), width("withAtitle"), 0.6f)
    }
}
