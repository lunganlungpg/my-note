package com.example.data

import com.example.data.local.InkCodec
import com.example.data.local.InkDecodeException
import com.example.model.Point
import com.example.model.Stroke
import com.example.model.computeBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Random
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InkCodecTest {
    private val random = Random(5)

    private fun page(strokes: Int, points: Int = 60, pressure: Boolean = true) = List(strokes) { s ->
        var x = random.nextFloat() * 1000
        var y = random.nextFloat() * 4000 - 500
        val at = List(points) { i ->
            x += random.nextFloat() * 12 - 5
            y += random.nextFloat() * 12 - 6
            Point(x, y, 1_700_000_000_000L + s * 900L + i * 8L, if (pressure) random.nextInt(255) / 255f else 1f)
        }
        Stroke("stroke-$s-é", at, random.nextInt(), 3f + random.nextFloat() * 20, computeBounds(at), isHighlighter = s % 5 == 0, isCalligraphy = s % 7 == 0)
    }

    @Test
    fun `ink survives a round trip`() {
        for (strokes in listOf(emptyList(), page(1, 1), page(40), page(25, pressure = false))) {
            val back = InkCodec.decode(InkCodec.encode(strokes))
            assertEquals(strokes.size, back.size)
            for ((a, b) in strokes.zip(back)) {
                assertEquals(listOf(a.id, a.color, a.width, a.isHighlighter, a.isCalligraphy, a.points.size), listOf(b.id, b.color, b.width, b.isHighlighter, b.isCalligraphy, b.points.size))
                for ((p, q) in a.points.zip(b.points)) {
                    assertTrue(abs(p.x - q.x) <= 1f / 32 + 1e-3 && abs(p.y - q.y) <= 1f / 32 + 1e-3)
                    assertTrue(p.timestamp == q.timestamp && abs(p.pressure - q.pressure) < 0.003f)
                }
            }
        }
    }

    @Test
    fun `a full page stays far below the 2 MB row limit`() {
        val size = InkCodec.encode(page(1500, 80)).size
        assertTrue("$size bytes", size < 900_000)
    }

    @Test
    fun `damaged ink is noticed`() {
        val good = InkCodec.encode(page(12))
        repeat(1500) {
            val bad = good.copyOf()
            val at = random.nextInt(bad.size)
            bad[at] = (bad[at].toInt() xor (1 + random.nextInt(255))).toByte()
            assertThrows(InkDecodeException::class.java) { InkCodec.decode(bad) }
        }
        for (length in 0 until good.size step 97) assertThrows(InkDecodeException::class.java) { InkCodec.decode(good.copyOf(length)) }
    }
}
