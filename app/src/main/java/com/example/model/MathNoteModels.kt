package com.example.model

import android.graphics.PointF
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min

/**
 * Pages use one device-independent unit so a note looks the same on every screen:
 * 1 dp is always [REFERENCE_DENSITY] page units. Views multiply by [baseScale] to reach pixels.
 */
object PageSpace {
    const val REFERENCE_DENSITY: Float = 2.625f

    /** Width of a typical phone page (411 dp); also the narrowest page the PDF exporter lays out. */
    const val PHONE_PAGE_WIDTH: Float = 1080f

    /** Older builds stored raw screen pixels; everything saved from v8 on uses page units. */
    const val COORDS_LEGACY_PIXELS: Int = 0
    const val COORDS_PAGE_UNITS: Int = 1

    fun baseScale(deviceDensity: Float): Float =
        if (deviceDensity > 0f) deviceDensity / REFERENCE_DENSITY else 1f
}

/**
 * Grows this rect to contain [other]. Unlike [RectF.union], rects with zero width or height count,
 * so dots, decimal points and perfectly straight lines are never dropped.
 */
fun RectF.include(other: RectF) {
    left = min(left, other.left)
    top = min(top, other.top)
    right = max(right, other.right)
    bottom = max(bottom, other.bottom)
}

private fun RectF.scaled(factor: Float): RectF =
    RectF(left * factor, top * factor, right * factor, bottom * factor)

data class Point(
    val x: Float,
    val y: Float,
    val timestamp: Long,
    /** Stylus pressure in 0..1. Input without pressure (a finger) is always 1. */
    val pressure: Float = 1f,
)

data class Stroke(
    val id: String,
    val points: List<Point>,
    val color: Int,
    val width: Float,
    val bounds: RectF,
    val isSolvedInk: Boolean = false,
    val isHighlighter: Boolean = false,
    val isCalligraphy: Boolean = false,
) {
    fun translated(dx: Float, dy: Float): Stroke {
        val movedPoints = points.map { it.copy(x = it.x + dx, y = it.y + dy) }
        val movedBounds = RectF(
            bounds.left + dx,
            bounds.top + dy,
            bounds.right + dx,
            bounds.bottom + dy,
        )
        return copy(points = movedPoints, bounds = movedBounds)
    }

    fun scaled(factor: Float): Stroke = copy(
        points = points.map { it.copy(x = it.x * factor, y = it.y * factor) },
        width = width * factor,
        bounds = bounds.scaled(factor),
    )
}

enum class SolveState {
    /** Something like "a = 5", or an answer that was removed: nothing to show. */
    IDLE,

    /** The working was changed after it was answered; the next stroke on this line solves it again. */
    DETECTED,
    DEBOUNCING,
    SOLVING,
    PREVIEW,
    ACCEPTED,
    ERROR,
    ;

    /** A background job is expected to replace this state soon. */
    val isInFlight: Boolean
        get() = this == DEBOUNCING || this == SOLVING
}

/**
 * A full explanation written on the page: the statement and proof of a theorem, a definition, an answer that needs
 * more than one line. It keeps the place it was given, whatever is written around it later.
 */
data class AiNote(
    /** Plain text, one paragraph per line. A short line that ends with a colon is a heading. */
    val text: String,
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    /** Distance between two lines; the letters follow from it. */
    val lineStep: Float,
) {
    val bounds: RectF get() = RectF(left, top, left + width, top + height)

    fun translated(dx: Float, dy: Float) = copy(left = left + dx, top = top + dy)

    fun scaled(factor: Float) =
        copy(left = left * factor, top = top * factor, width = width * factor, height = height * factor, lineStep = lineStep * factor)
}

data class MathRegion(
    val id: String,
    val equalsStrokeIds: Pair<String, String>,
    val anchorPoint: PointF,
    val lineHeight: Float,
    val state: SolveState,
    val answerText: String? = null,
    val isMatrix: Boolean = false,
    val matrixRows: List<List<String>> = emptyList(),
    val strokeHash: String = "",
    val clusteredStrokeIds: Set<String> = emptySet(),
    val errorMessage: String? = null,
    val hasRightHandSide: Boolean = false,
    val solveLatencyMs: Long? = null,
    val solvedByProvider: String? = null,
    /** Left and right edge of the area that was visible when this was solved; answers wrap inside it. */
    val frameLeft: Float? = null,
    val frameRight: Float? = null,
    /** What the model read: calculator syntax for plain arithmetic, otherwise the words. */
    val expression: String? = null,
    /** True when the device recomputed [expression] itself and agrees with the answer. */
    val checkedOnDevice: Boolean = false,
    /** Set instead of [answerText] when the answer is an explanation. */
    val note: AiNote? = null,
) {
    fun translated(dx: Float, dy: Float): MathRegion = copy(
        anchorPoint = PointF(anchorPoint.x + dx, anchorPoint.y + dy),
        frameLeft = frameLeft?.plus(dx),
        frameRight = frameRight?.plus(dx),
        note = note?.translated(dx, dy),
    )

    fun scaled(factor: Float): MathRegion = copy(
        anchorPoint = PointF(anchorPoint.x * factor, anchorPoint.y * factor),
        lineHeight = lineHeight * factor,
        frameLeft = frameLeft?.times(factor),
        frameRight = frameRight?.times(factor),
        note = note?.scaled(factor),
    )

    fun formattedAnswerText(): String {
        val raw = answerText.orEmpty().trim()
        if (raw.isEmpty()) return ""
        return if (hasRightHandSide && !raw.startsWith("⇒") && !raw.startsWith("→")) {
            "⇒ $raw"
        } else {
            raw
        }
    }

    /** Roughly where the answer is, without measuring text; good enough for selecting. */
    fun estimatedAnswerBounds(): RectF {
        note?.let { return it.bounds }
        val safeLine = lineHeight.coerceIn(32f, 120f)
        return if (isMatrix && matrixRows.isNotEmpty()) {
            val cols = matrixRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
            val rows = matrixRows.size.coerceAtLeast(1)
            val maxChars = matrixRows.flatten().maxOfOrNull { it.length }?.coerceAtLeast(1) ?: 1
            val cellW = (safeLine * 0.55f * maxChars.coerceAtMost(6)).coerceAtLeast(safeLine * 0.7f)
            val cellH = safeLine * 0.72f
            val totalW = cols * cellW + safeLine * 0.9f
            val totalH = rows * cellH + safeLine * 0.35f
            RectF(
                anchorPoint.x,
                anchorPoint.y - totalH / 2f,
                anchorPoint.x + totalW,
                anchorPoint.y + totalH / 2f,
            )
        } else {
            val display = formattedAnswerText()
            val textLen = display.length.coerceAtLeast(2)
            val width = (textLen * safeLine * 0.48f + safeLine * 0.45f).coerceAtLeast(safeLine * 1.2f)
            val halfH = safeLine * 0.58f
            RectF(
                anchorPoint.x,
                anchorPoint.y - halfH,
                anchorPoint.x + width,
                anchorPoint.y + halfH,
            )
        }
    }
}

/** Text on the page: typed, or converted from handwriting. */
data class CalligraphyItem(
    val id: String,
    val text: String,
    val anchorPoint: PointF, // Left-center anchor
    val fontSizePx: Float,
    val colorArgb: Int,
    val fontId: String, // "builtin:<style>", "drawn:<fontId>", or "ttf:<fontId>"
    val bounds: RectF,
    /** Text wraps at this width; null keeps it on one line. */
    val wrapWidth: Float? = null,
) {
    fun translated(dx: Float, dy: Float): CalligraphyItem = copy(
        anchorPoint = PointF(anchorPoint.x + dx, anchorPoint.y + dy),
        bounds = RectF(bounds.left + dx, bounds.top + dy, bounds.right + dx, bounds.bottom + dy),
    )

    fun scaled(factor: Float): CalligraphyItem = copy(
        anchorPoint = PointF(anchorPoint.x * factor, anchorPoint.y * factor),
        fontSizePx = fontSizePx * factor,
        bounds = bounds.scaled(factor),
        wrapWidth = wrapWidth?.times(factor),
    )

    fun estimatedBounds(): RectF {
        if (bounds.width() > 8f && bounds.height() > 8f) return bounds
        val safeSize = fontSizePx.coerceIn(28f, 160f)
        val estW = (text.length.coerceAtLeast(1) * safeSize * 0.54f).coerceAtLeast(safeSize)
        val halfH = safeSize * 0.62f
        return RectF(
            anchorPoint.x,
            anchorPoint.y - halfH,
            anchorPoint.x + estW,
            anchorPoint.y + halfH,
        )
    }
}

enum class BuiltinCalligraphyFont(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val sample: String,
) {
    GREAT_VIBES("builtin:great_vibes", "Great Vibes", "Copperplate", "Elegant Script"),
    DANCING_SCRIPT("builtin:dancing_script", "Dancing Script", "Modern Brush", "Flowing Ink"),
    ALEX_BRUSH("builtin:alex_brush", "Alex Brush", "Swash Flourish", "Classic Quill"),
    SACRAMENTO("builtin:sacramento", "Sacramento", "Monoline", "Clean Cursive"),
    UNIFRAKTUR("builtin:unifraktur", "Blackletter", "Gothic Nib", "Old Calligraphy"),
    KALAM("builtin:kalam", "Kalam", "Fountain Pen", "Neat Journal"),
    CAVEAT("builtin:caveat", "Caveat", "Natural Hand", "Quick Notes"),
    ;

    companion object {
        fun fromId(id: String): BuiltinCalligraphyFont? = entries.firstOrNull { it.id == id }
    }
}

/**
 * User-created personal handwriting font (either drawn stroke-by-stroke in Font Studio
 * or imported from a .ttf/.otf font file).
 */
data class CustomHandwritingFont(
    val id: String,
    val name: String,
    val isImportedTtf: Boolean = false,
    val ttfFilePath: String? = null,
    // Map of single-character string (e.g. "A", "a", "5") to normalized [0..1] vector strokes
    val glyphs: Map<String, List<List<PointF>>> = emptyMap(),
    val strokeWeightScale: Float = 1.0f,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val fontId: String
        get() = if (isImportedTtf) "ttf:$id" else "drawn:$id"

    /** Leftmost and rightmost ink of each letter, so a narrow i takes less room than a wide m. */
    val glyphEdges: Map<String, ClosedFloatingPointRange<Float>> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        glyphs.mapNotNull { (key, strokes) ->
            val xs = strokes.flatMap { stroke -> stroke.map { it.x } }
            if (xs.isEmpty()) null else key to (xs.min()..xs.max())
        }.toMap()
    }
}

enum class PaperStyle(val label: String) {
    GRID("Grid"),
    DOTTED("Dots"),
    RULED("Lines"),
    BLANK("Plain"),
}

enum class DrawingTool {
    PEN,
    CALLIGRAPHY,
    HIGHLIGHTER,
    ERASER,
    LASSO,
    TEXT,
}

enum class EraserMode(val label: String) {
    PARTIAL("Rub out"),
    STROKE("Whole strokes"),
}

data class NotePageData(
    val id: String,
    val noteId: String,
    val pageIndex: Int,
    val strokes: List<Stroke> = emptyList(),
    val mathRegions: List<MathRegion> = emptyList(),
    val calligraphyItems: List<CalligraphyItem> = emptyList(),
    /** The stored ink could not be decoded; a copy of the original bytes was kept in the recovery folder. */
    val isUnreadable: Boolean = false,
) {
    val isBlank: Boolean
        get() = strokes.isEmpty() && mathRegions.isEmpty() && calligraphyItems.isEmpty()
}

data class NoteDocument(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val paperStyle: PaperStyle,
    val pages: List<NotePageData>,
    val dailyDateKey: String? = null,
    val lastPageIndex: Int = 0,
)

/** One notebook in the library. Ink is loaded separately, only for the cards on screen. */
data class NoteLibraryCardData(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val paperStyle: PaperStyle,
    val pageCount: Int,
    val dailyDateKey: String? = null,
    val isPinned: Boolean = false,
    val deletedAt: Long? = null,
)

/** Grows or shrinks around a fixed point. */
fun Stroke.scaledAbout(factor: Float, x: Float, y: Float): Stroke = translated(-x, -y).scaled(factor).translated(x, y)
fun MathRegion.scaledAbout(factor: Float, x: Float, y: Float): MathRegion = translated(-x, -y).scaled(factor).translated(x, y)
fun CalligraphyItem.scaledAbout(factor: Float, x: Float, y: Float): CalligraphyItem = translated(-x, -y).scaled(factor).translated(x, y)

fun computeBounds(points: List<Point>): RectF {
    if (points.isEmpty()) return RectF(0f, 0f, 0f, 0f)
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    for (p in points) {
        if (p.x < minX) minX = p.x
        if (p.y < minY) minY = p.y
        if (p.x > maxX) maxX = p.x
        if (p.y > maxY) maxY = p.y
    }
    return RectF(minX, minY, maxX, maxY)
}
