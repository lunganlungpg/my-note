package com.example.ink

import com.example.math.EqualsSignDetector
import com.example.math.ShapeSnapper
import com.example.math.StrokeClusterer
import com.example.math.StrokeEraser
import com.example.model.EraserMode
import com.example.model.MathRegion
import com.example.model.Point
import com.example.model.SolveState
import com.example.model.Stroke
import com.example.model.computeBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private const val DENSITY = 2.625f

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HandwritingGeometryTest {
    private val random = Random(11)

    private fun stroke(id: String, vararg at: Pair<Float, Float>, width: Float = 6f): Stroke {
        val points = at.mapIndexed { i, (x, y) -> Point(x, y, i * 8L) }
        return Stroke(id, points, 0, width, computeBounds(points))
    }

    // --- Shapes ---

    private fun outline(vararg corners: Pair<Double, Double>): List<Point> {
        val out = ArrayList<Point>()
        for (i in corners.indices) {
            val (ax, ay) = corners[i]
            val (bx, by) = corners[(i + 1) % corners.size]
            for (k in 0 until 20) {
                val u = k / 20.0
                out += Point((ax + (bx - ax) * u + random.nextGaussian() * 3).toFloat(), (ay + (by - ay) * u + random.nextGaussian() * 3).toFloat(), out.size * 8L)
            }
        }
        out += Point((corners[0].first + 8).toFloat(), (corners[0].second + 8).toFloat(), out.size * 8L)
        return out
    }

    private fun oval(rx: Double, ry: Double) = (0..70).map { i ->
        val a = 2 * PI * i / 70 * 1.02 + 0.6
        Point((500 + rx * cos(a) + random.nextGaussian() * 4).toFloat(), (500 + ry * sin(a) + random.nextGaussian() * 4).toFloat(), i * 8L)
    }

    private fun assertRecognised(name: String, kind: String?, draw: () -> List<Point>) {
        val hits = (1..100).count { ShapeSnapper.trySnap(draw(), DENSITY)?.kind?.name == kind }
        assertTrue("$name was seen as ${kind ?: "writing"} only $hits times in 100", hits >= 95)
    }

    @Test
    fun `shaky shapes are recognised`() {
        assertRecognised("a circle", "CIRCLE") { oval(150.0, 150.0) }
        assertRecognised("an oval", "CIRCLE") { oval(220.0, 120.0) }
        assertRecognised("a square", "RECTANGLE") { outline(300.0 to 300.0, 600.0 to 303.0, 598.0 to 600.0, 302.0 to 597.0) }
        assertRecognised("a triangle", "TRIANGLE") { outline(300.0 to 600.0, 620.0 to 610.0, 440.0 to 300.0) }
        assertRecognised("a diamond", "QUADRILATERAL") { outline(500.0 to 300.0, 650.0 to 480.0, 500.0 to 660.0, 350.0 to 480.0) }
        assertRecognised("a line", "LINE") { (0..40).map { Point(100f + it * 10, 300f + it * 0.6f + (random.nextGaussian() * 2).toFloat(), it * 8L) } }
    }

    @Test
    fun `writing is never turned into shapes`() {
        assertRecognised("a bar of an equals sign", null) { (0..20).map { Point(100f + it * 3, 300f + random.nextGaussian().toFloat(), it * 8L) } }
        assertRecognised("an S curve", null) { (0..80).map { Point(300f + it * 4, 400f + 90 * sin(it / 9.0).toFloat(), it * 8L) } }
        assertRecognised("a letter e", null) {
            (0..60).map {
                val a = it / 60.0 * 5.2
                Point((400 + 90 * cos(a) * (1 - it / 140.0)).toFloat(), (400 - 90 * sin(a) * (1 - it / 140.0)).toFloat(), it * 8L)
            }
        }
    }

    // --- Eraser ---

    @Test
    fun `rubbing out cuts exactly under the eraser, even in a long two-point line`() {
        val line = stroke("line", 0f to 100f, 400f to 100f)
        val cut = StrokeEraser.erase(listOf(line), 200f, 60f, 200f, 140f, 10f, EraserMode.PARTIAL)!!.strokes
        assertEquals(2, cut.size)
        assertTrue(abs(cut[0].bounds.right - 187f) < 4f && abs(cut[1].bounds.left - 213f) < 4f)
        assertNull("a miss changes nothing", StrokeEraser.erase(listOf(line), 200f, 300f, 200f, 400f, 10f, EraserMode.PARTIAL))
    }

    @Test
    fun `a quick swipe catches every stroke on its way`() {
        val strokes = listOf("a" to 100f, "b" to 500f, "c" to 900f).map { (id, x) -> stroke(id, x to 0f, x to 200f) }
        val result = StrokeEraser.erase(strokes, 0f, 100f, 1000f, 100f, 6f, EraserMode.STROKE)!!
        assertEquals(setOf("a", "b", "c"), result.touched)
        assertTrue(result.strokes.isEmpty())
    }

    // --- Which writing belongs to which equals sign ---

    private fun digit(id: String, x: Float, y: Float, w: Float = 32f, h: Float = 60f) = stroke(id, x to y, x + w to y + h * 0.3f, x to y + h * 0.6f, x + w to y + h)
    private fun equals(p: String, x: Float, y: Float, w: Float = 50f, gap: Float = 22f) =
        listOf(stroke("$p=1", x to y - gap / 2, x + w to y - gap / 2 + 1), stroke("$p=2", x to y + gap / 2, x + w to y + gap / 2 + 1))

    /** "8 + 8 =" */
    private fun row(p: String, y: Float, x: Float = 60f, answered: Boolean = false): List<Stroke> {
        val middle = y + 30
        return listOf(
            digit("${p}a", x, y), stroke("${p}+1", x + 60 to middle, x + 95 to middle), stroke("${p}+2", x + 78 to middle - 18, x + 78 to middle + 18), digit("${p}b", x + 125, y),
        ) + equals(p, x + 185, middle) + if (answered) listOf(digit("${p}r", x + 265, y)) else emptyList()
    }

    private fun ids(strokes: List<Stroke>) = strokes.map { it.id }.toSet()

    private fun assertGroups(name: String, all: List<Stroke>, expected: List<Set<String>>, answered: List<Boolean> = expected.map { false }, known: Boolean = false) {
        for (zoom in listOf(1f, 2f, 4f)) {
            val page = all.map { it.scaled(1 / zoom) }
            val found = EqualsSignDetector.findAllEquals(page, DENSITY, zoom)
            val regions = if (!known) emptyList() else found.mapIndexed { i, f -> MathRegion("r$i", f.equalsStrokeIds, f.anchorPoint, f.estimatedLineHeight, SolveState.PREVIEW, "1") }
            val groups = found.map { StrokeClusterer.clusterEquation(it.equalsStrokeIds, it.estimatedLineHeight, page, regions, DENSITY) }
            assertEquals("$name at zoom $zoom", expected, groups.map { it.clusteredStrokeIds })
            assertEquals("$name at zoom $zoom, right side", answered, groups.map { it.hasRightHandSide })
        }
    }

    @Test
    fun `lines of working stay separate`() {
        val a = row("a", 100f)
        assertGroups("one row", a, listOf(ids(a)))
        for (pitch in listOf(150f, 120f, 100f)) {
            val b = row("b", 100f + pitch)
            assertGroups("two rows $pitch apart", a + b, listOf(ids(a), ids(b)))
        }
        val rows = listOf(row("a", 100f), row("b", 200f, answered = true), row("c", 300f))
        assertGroups("the middle row already has a right side", rows.flatten(), rows.map(::ids), listOf(false, true, false))
    }

    @Test
    fun `tall maths is kept together`() {
        val fraction = listOf(
            digit("n", 100f, 40f, 30f, 55f), stroke("bar", 85f to 112f, 150f to 113f), digit("d", 100f, 128f, 30f, 55f),
            stroke("+1", 180f to 113f, 215f to 113f), stroke("+2", 197f to 95f, 197f to 131f), digit("o", 245f, 85f),
        ) + equals("f", 310f, 113f)
        assertGroups("a fraction", fraction, listOf(ids(fraction)))
        val below = row("u", 240f)
        assertGroups("a fraction with a row below", fraction + below, listOf(ids(fraction), ids(below)))

        val integral = listOf(
            stroke("∫", 110f to 40f, 85f to 60f, 95f to 130f, 75f to 190f), digit("upper", 118f, 20f, 18f, 28f), digit("lower", 100f, 185f, 18f, 28f), digit("x", 150f, 85f), digit("dx", 200f, 80f, 45f, 62f),
        ) + equals("i", 280f, 115f)
        assertGroups("an integral with limits", integral, listOf(ids(integral)))

        val matrix = listOf(stroke("[", 90f to 20f, 70f to 22f, 70f to 260f, 90f to 262f), stroke("]", 250f to 20f, 270f to 22f, 270f to 260f, 250f to 262f)) +
            (0..2).flatMap { r -> (0..2).map { c -> digit("m$r$c", 90f + c * 52, 32f + r * 80, 28f, 55f) } } + equals("m", 300f, 140f)
        assertGroups("a 3 by 3 matrix", matrix, listOf(ids(matrix)))

        val column = listOf(digit("c1", 140f, 60f), digit("c2", 180f, 60f), stroke("+1", 80f to 165f, 110f to 165f), stroke("+2", 95f to 150f, 95f to 180f), digit("c3", 140f, 135f), digit("c4", 180f, 135f)) + equals("k", 80f, 225f, 150f, 20f)
        assertGroups("a column sum", column, listOf(ids(column)))
    }

    @Test
    fun `neighbours are left out`() {
        val left = row("a", 100f, 60f)
        val right = row("b", 100f, 700f)
        assertGroups("two columns on a tablet", left + stroke("divider", 560f to 0f, 561f to 900f) + right, listOf(ids(left), ids(right)))
        val definitions = listOf(digit("a", 60f, 100f)) + equals("a", 110f, 130f) + digit("five", 180f, 100f) + digit("b", 400f, 100f) + equals("b", 450f, 130f) + digit("seven", 520f, 100f)
        assertGroups("two definitions on one line", definitions, listOf(setOf("a", "a=1", "a=2", "five"), setOf("b", "b=1", "b=2", "seven")), listOf(true, true), known = true)
        val notEqual = listOf(digit("x", 60f, 100f)) + equals("q", 120f, 130f) + stroke("slash", 160f to 100f, 128f to 160f) + digit("y", 200f, 100f)
        assertGroups("a not-equal sign", notEqual, emptyList())
    }

    // --- What only looks like an equals sign ---

    /** Writes stroke by stroke, as the app sees it. @return the pairs taken for an equals sign on the way. */
    private fun write(strokes: List<Stroke>, page: MutableList<Stroke> = ArrayList()): List<Pair<String, String>> {
        val found = ArrayList<Pair<String, String>>()
        for (stroke in strokes) {
            page += stroke
            EqualsSignDetector.detect(page, DENSITY, 1f, found.flatMapTo(HashSet()) { listOf(it.first, it.second) })?.let { found += it.equalsStrokeIds }
        }
        return found
    }

    private fun plus(id: String, x: Float, middle: Float) = listOf(stroke("$id-", x to middle, x + 36f to middle), stroke("$id|", x + 18f to middle - 19f, x + 18f to middle + 19f))
    private fun one(id: String, x: Float, y: Float, h: Float = 60f) = stroke(id, x to y, x + 2f to y + h)

    @Test
    fun `digits under a sum are not an equals sign`() {
        val top = row("a", 100f)
        val expected = listOf("a=1" to "a=2")
        assertEquals("11", expected, write(top + listOf(one("i", 70f, 200f), one("j", 96f, 201f))))
        assertEquals("1 + 1", expected, write(top + one("i", 70f, 200f) + plus("p", 92f, 230f) + one("j", 150f, 200f)))
        // A two made of separate strokes, with an upright side
        val two = listOf(stroke("2a", 100f to 206f, 136f to 200f), stroke("2b", 136f to 200f, 137f to 228f), stroke("2c", 136f to 228f, 100f to 260f), stroke("2d", 100f to 260f, 142f to 261f))
        assertEquals("12", expected, write(top + listOf(one("i", 76f, 200f)) + two))
        val list = listOf(digit("n1", 70f, 40f), digit("n2", 70f, 130f), one("i", 72f, 220f), one("j", 98f, 220f))
        assertEquals("a list of numbers", emptyList<Any>(), write(list))
    }

    @Test
    fun `letters, tables and underlines are not equals signs`() {
        val stem = stroke("stem", 60f to 100f, 60f to 160f)
        val bars = listOf(stroke("top", 60f to 100f, 96f to 100f), stroke("mid", 60f to 128f, 88f to 128f))
        assertEquals("F", emptyList<Any>(), write(listOf(digit("m", 10f, 100f), stem) + bars))
        assertEquals("E", emptyList<Any>(), write(listOf(digit("m", 10f, 100f), stem) + bars + stroke("low", 60f to 160f, 96f to 160f)))
        // With the stem last, the bars look like "=" for a moment
        val late = bars + stem
        assertFalse(EqualsSignDetector.isStillEquals("top" to "mid", late, DENSITY))
        // A quick, slanted F: its bars begin left of the stem
        val slanted = listOf(stroke("fs", 82f to 100f, 60f to 170f), stroke("ft", 68f to 101f, 118f to 97f), stroke("fm", 66f to 130f, 100f to 129f))
        assertFalse(EqualsSignDetector.isStillEquals("ft" to "fm", slanted, DENSITY))
        assertTrue("1 = is one", write(listOf(one("i", 60f, 100f)) + equals("e", 74f, 130f)).isNotEmpty())

        val heading = listOf(digit("h1", 80f, 40f), digit("h2", 130f, 40f))
        val table = listOf(stroke("line1", 60f to 120f, 460f to 121f), stroke("line2", 60f to 200f, 460f to 201f), stroke("line3", 60f to 280f, 460f to 281f))
        assertEquals("table lines", emptyList<Any>(), write(heading + table))

        val result = row("a", 100f, answered = true)
        val underline = listOf(stroke("u1", 60f to 185f, 360f to 186f), stroke("u2", 60f to 200f, 360f to 201f))
        assertEquals("a double underline under a finished line", listOf("a=1" to "a=2"), write(result + underline))
    }

    @Test
    fun `sideways and column sums still work`() {
        val column = listOf(digit("two", 100f, 60f)) + plus("p", 98f, 165f) + digit("three", 100f, 205f)
        val sideways = listOf(stroke("l", 106f to 290f, 107f to 340f), stroke("r", 128f to 291f, 129f to 341f))
        assertEquals("2, +, 3, ‖", listOf("l" to "r"), write(column + sideways))
        val sum = listOf(digit("c1", 140f, 60f), digit("c2", 180f, 60f)) + plus("p", 80f, 165f) + listOf(digit("c3", 140f, 135f), digit("c4", 180f, 135f)) + equals("k", 80f, 225f, 150f, 20f)
        assertEquals("a column sum", listOf("k=1" to "k=2"), write(sum))
    }

    @Test
    fun `a question that fills the whole line is read from its beginning`() {
        val words = (0 until 24).map { digit("w$it", 40f + it * 110f, 100f) }
        val page = words + equals("q", 40f + 24 * 110f, 130f)
        val found = StrokeClusterer.clusterEquation("q=1" to "q=2", 69f, page, emptyList(), DENSITY)
        assertEquals(page.mapTo(HashSet()) { it.id }, found.clusteredStrokeIds)
    }

    @Test
    fun `a tap takes the whole word and nothing around it`() {
        val first = (0 until 4).map { digit("a$it", 60f + it * 44f, 100f) } + stroke("dot", 116f to 84f, 118f to 86f)
        val second = (0 until 3).map { digit("b$it", 300f + it * 44f, 100f) }
        val below = (0 until 5).map { digit("c$it", 60f + it * 44f, 215f) }
        val box = stroke("box", 40f to 60f, 460f to 60f, 460f to 300f, 40f to 300f, 40f to 60f)
        val page = first + second + below + box
        for (tapped in first) assertEquals("from ${tapped.id}", first.mapTo(HashSet()) { it.id }, StrokeClusterer.wordAt(tapped.id, page))
        for (tapped in second) assertEquals("from ${tapped.id}", second.mapTo(HashSet()) { it.id }, StrokeClusterer.wordAt(tapped.id, page))
        assertEquals("a box around it stands for itself", setOf("box"), StrokeClusterer.wordAt("box", page))
    }

    @Test
    fun `a page written stroke by stroke has one equals sign per line`() {
        val page = ArrayList<Stroke>()
        val found = write((0..5).flatMap { row("r$it", 60f + it * 110f, answered = it % 2 == 1) }, page)
        assertEquals((0..5).map { "r$it=1" to "r$it=2" }, found)
    }
}
