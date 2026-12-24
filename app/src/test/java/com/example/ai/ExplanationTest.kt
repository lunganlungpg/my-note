package com.example.ai

import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PageJsonSerializer
import com.example.model.AiNote
import com.example.model.BuiltinCalligraphyFont
import com.example.model.MathRegion
import com.example.model.PaperStyle
import com.example.model.SolveState
import com.example.render.NoteLayout
import com.example.render.PaperPattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What happens between "Pythagoras theorem =" and a proof on the page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ExplanationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val font = BuiltinCalligraphyFont.CAVEAT.id

    private val proof = """
        Statement:
        In a right-angled triangle with legs a, b and hypotenuse c, a² + b² = c².
        Proof:
        The altitude to the hypotenuse cuts c into two parts, p and q.
        a/c = p/a ⇒ a² = cp
        b/c = q/b ⇒ b² = cq
        • Adding both gives a² + b² = c(p + q) = c² ∎
    """.trimIndent()

    @Test
    fun `whatever a model sends becomes clean lines`() {
        val raw = """
            ## Statement
            For a **right-angled** triangle, ${'$'}a^2 + b^2 = c^2${'$'}.

            **Proof:** Drop the altitude.
            - Similar triangles give \frac{a}{c} = \frac{p}{a}
            * So a_1^2 = c \cdot p
            ---
            ```
            Q.E.D.
        """.trimIndent()
        assertEquals(
            """
            Statement:
            For a right-angled triangle, a² + b² = c².

            Proof:
            Drop the altitude.
            • Similar triangles give a/c = p/a
            • So a₁² = c · p
            Q.E.D.
            """.trimIndent(),
            ExplanationContract.tidy(raw),
        )
        assertNull(ExplanationContract.tidy(" \n```\n---\n"))
        assertEquals("one line stays one line", "Paris", ExplanationContract.tidy("Paris"))
    }

    @Test
    fun `headings are told apart from sentences`() {
        for (heading in listOf("Statement:", "Proof:", "Idea of the proof:", "Beweis:")) assertTrue(heading, ExplanationContract.isHeading(heading))
        for (line in listOf("a = b:", "Then we get three cases to look at:", "Proof", "x² + 1:", ":")) assertFalse(line, ExplanationContract.isHeading(line))
    }

    private fun region(y: Float) = MathRegion("r", "a" to "b", PointF(700f, y), 66f, SolveState.SOLVING, frameLeft = 21f, frameRight = 1059f)

    private fun write(text: String = proof, taken: List<RectF> = emptyList(), paper: PaperStyle = PaperStyle.GRID) =
        NoteLayout.write(context, text, region(260f), RectF(80f, 220f, 690f, 300f), taken, paper, font, emptyList())

    @Test
    fun `an explanation stands on the lines of the paper, under its question and inside the page`() {
        for ((paper, step) in listOf(PaperStyle.GRID to PaperPattern.GRID_STEP, PaperStyle.RULED to PaperPattern.RULE_STEP)) {
            val note = write(paper = paper)
            assertTrue("below the question", note.top >= 300f)
            assertTrue("and close to it", note.top <= 300f + 2 * step)
            val placed = NoteLayout.place(context, note, font, emptyList())
            for (line in placed.lines) {
                val square = line.baseline / step
                assertEquals("${line.text} stands on a line", Math.round(square).toFloat(), square, 0.01f)
                assertTrue("${line.text} ends at ${line.x + line.width}", line.x >= 80f && line.x + line.width <= 1059f)
            }
            assertEquals(listOf("Statement", "Proof"), placed.lines.filter { it.isHeading }.map { it.text })
            assertEquals("nothing is lost", proof.filterNot { it.isWhitespace() || it == ':' }, placed.lines.joinToString("") { it.text }.filterNot { it.isWhitespace() || it == ':' })
        }
    }

    @Test
    fun `nothing is ever written over`() {
        val free = write()
        val below = RectF(100f, free.top + 100f, 500f, free.top + 180f)
        val moved = write(taken = listOf(below, RectF(80f, 240f, 300f, 290f)))
        assertTrue("it moves below what is in the way", moved.top >= below.bottom)
        val far = RectF(100f, free.bounds.bottom + 200f, 500f, free.bounds.bottom + 300f)
        assertEquals("what is further down doesn't matter", free.top, write(taken = listOf(far)).top, 0.01f)
        val beside = RectF(free.bounds.right + 10f, free.top, free.bounds.right + 60f, free.top + 200f)
        assertEquals("neither does what is beside it", free.top, write(taken = listOf(beside)).top, 0.01f)
    }

    @Test
    fun `a formula without spaces is broken instead of running off the page`() {
        val note = write("x" + "+abcdefgh".repeat(20))
        val placed = NoteLayout.place(context, note, font, emptyList())
        assertTrue(placed.lines.size > 1)
        assertTrue(placed.lines.all { it.x + it.width <= 1059f })
    }

    @Test
    fun `explanations are stored with the page`() {
        val note = AiNote(proof, 80f, 378f, 900f, 640f, 63f)
        val kept = region(260f).copy(state = SolveState.ACCEPTED, expression = "Pythagoras theorem", note = note)
        val storage = PageJsonSerializer()
        val again = storage.decodeRegions(storage.encodeRegions(listOf(kept, kept.copy(id = "s", state = SolveState.SOLVING)))).associateBy { it.id }
        assertEquals(note, again.getValue("r").note)
        assertEquals("Pythagoras theorem", again.getValue("r").expression)
        assertEquals("one that was being rewritten keeps its last version", SolveState.ACCEPTED to note, again.getValue("s").let { it.state to it.note })
    }
}
