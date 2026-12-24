package com.example.math

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import com.example.model.BuiltinCalligraphyFont
import com.example.model.MathRegion
import com.example.model.SolveState
import com.example.model.Stroke
import com.example.model.include
import com.example.render.AnswerElement
import com.example.render.AnswerLayout
import com.example.render.ElementPainter
import com.example.render.InkPainter
import com.example.render.PageFonts
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the picture the AI reads. The equation is black with its equals sign in red; nearby working is blue, so the
 * model can use definitions written above without mistaking them for the question. Small writing is enlarged.
 */
object ContextBitmapRenderer {
    private const val PADDING = 24f
    private const val TARGET_RED = 0xFFE53935.toInt()
    private const val CONTEXT_BLUE = 0xFF27408B.toInt()

    /** @param equationStrokeIds strokes that belong to the equation; when empty everything close to it counts. */
    fun renderContextBitmap(
        context: Context,
        allStrokes: List<Stroke>,
        acceptedRegions: List<MathRegion>,
        equalsStrokeIds: Pair<String, String>,
        clusterBounds: RectF,
        lineHeight: Float,
        fullPageContext: Boolean = false,
        fastMode: Boolean = true,
        equationStrokeIds: Set<String> = emptySet(),
    ): Bitmap? {
        val ink = allStrokes.filter { !it.isHighlighter && it.points.isNotEmpty() }
        val equals = setOf(equalsStrokeIds.first, equalsStrokeIds.second)
        val line = lineHeight.coerceIn(8f, 420f)
        val near = RectF(clusterBounds).apply { inset(-line * 0.6f, -line * 0.6f) }
        val chosen = ink.filterTo(mutableListOf()) { it.id in equals || it.id in equationStrokeIds || touches(it.bounds, near) }
        if (chosen.isEmpty()) return null
        val content = RectF(clusterBounds).apply { chosen.forEach { include(it.bounds) } }

        val maxSide = if (fullPageContext || !fastMode) 1536 else 1024
        val room = maxSide - 2 * PADDING
        val wantedScale = (if (fastMode) 54f else 72f) / line
        // Add working from nearby, closest first, as long as the equation itself stays easy to read
        val smallestScale = (if (fullPageContext) 22f else 30f) / line
        val chosenIds = chosen.mapTo(HashSet()) { it.id }
        for (stroke in contextByDistance(ink, chosenIds, clusterBounds, line, fullPageContext)) {
            val grown = RectF(content).apply { include(stroke.bounds) }
            if (min(room / max(grown.width(), 1f), room / max(grown.height(), 1f)) >= smallestScale) {
                chosen += stroke
                content.set(grown)
            }
        }

        val fonts = PageFonts(BuiltinCalligraphyFont.CAVEAT.id, emptyList())
        val answers = acceptedRegions
            .filter { it.equalsStrokeIds != equalsStrokeIds && it.note == null && (it.state == SolveState.ACCEPTED || (it.state == SolveState.PREVIEW && it.checkedOnDevice)) }
            .map { region -> AnswerLayout.place(context, region, fonts.mathFontId, fonts.custom).let { AnswerElement(region, it, it.bounds) } }
            .filter { RectF.intersects(it.bounds, content) }
        answers.forEach { content.include(it.bounds) }

        val scale = min(wantedScale, min(room / max(content.width(), 1f), room / max(content.height(), 1f)))
        return draw(content, scale, maxSide) { canvas ->
            val painter = InkPainter()
            val thin = 3.2f / scale
            for (stroke in chosen) {
                if (stroke.id in equals) continue
                val belongs = equationStrokeIds.isEmpty() || stroke.id in equationStrokeIds
                painter.drawPlain(canvas, stroke, if (belongs) Color.BLACK else CONTEXT_BLUE, thin)
            }
            for (stroke in chosen) if (stroke.id in equals) painter.drawPlain(canvas, stroke, TARGET_RED, 4.8f / scale)
            val elements = ElementPainter(context)
            answers.forEach { elements.draw(canvas, it, fonts, forPrint = true) }
        }
    }

    private fun contextByDistance(
        ink: List<Stroke>, chosen: Set<String>, cluster: RectF, line: Float, wide: Boolean,
    ): List<Stroke> {
        val below = cluster.bottom + line * if (wide) 6f else 1.2f
        val above = cluster.top - line * if (wide) 26f else 14f
        val left = cluster.left - line * if (wide) 38f else 28f
        val right = cluster.right + line * if (wide) 24f else 12f
        return ink.filter { it.id !in chosen && it.bounds.top <= below && it.bounds.bottom >= above && it.bounds.right >= left && it.bounds.left <= right }
            .sortedBy { stroke ->
                val b = stroke.bounds
                val sameRow = b.right <= cluster.left && b.bottom >= cluster.top - line * 1.5f && b.top <= cluster.bottom + line * 1.8f
                max(0f, cluster.top - b.bottom) + max(0f, b.top - cluster.bottom) * 2.2f +
                    abs(b.centerX() - cluster.centerX()) * if (sameRow) 0.2f else 0.38f
            }
    }

    /** Black ink on white, cropped to the strokes: for reading words or graph equations. */
    fun renderStrokesForHandwriting(strokes: List<Stroke>, maxWidthPx: Int = 900, maxHeightPx: Int = 700): Bitmap? {
        val ink = strokes.filter { it.points.isNotEmpty() }
        val first = ink.firstOrNull() ?: return null
        val content = RectF(first.bounds).apply { ink.forEach { include(it.bounds) } }
        val tallest = ink.map { it.bounds.height() }.sorted().let { it[it.size * 3 / 4] }.coerceAtLeast(12f)
        val fit = min((maxWidthPx - 2 * PADDING) / max(content.width(), 1f), (maxHeightPx - 2 * PADDING) / max(content.height(), 1f))
        val scale = min(fit, 70f / tallest)
        return draw(content, scale, max(maxWidthPx, maxHeightPx)) { canvas ->
            val painter = InkPainter()
            ink.forEach { painter.drawPlain(canvas, it, Color.BLACK, 3.2f / scale) }
        }
    }

    private fun draw(content: RectF, scale: Float, maxSide: Int, body: (Canvas) -> Unit): Bitmap {
        val width = (content.width() * scale + 2 * PADDING).toInt().coerceIn(96, maxSide)
        val height = (content.height() * scale + 2 * PADDING).toInt().coerceIn(96, maxSide)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.translate((width - content.width() * scale) / 2f, (height - content.height() * scale) / 2f)
        canvas.scale(scale, scale)
        canvas.translate(-content.left, -content.top)
        body(canvas)
        return bitmap
    }

    private fun touches(a: RectF, b: RectF) = a.left <= b.right && a.right >= b.left && a.top <= b.bottom && a.bottom >= b.top
}
