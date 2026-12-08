package com.example.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Renders crisp 1200x900 publication-grade vector diagrams, mathematical illustrations,
 * architectural infographics, and study posters from structured AI-generated JSON.
 *
 * Powers the 100% Free-Tier AI Vector & Diagram Studio fallback so Image Studio works
 * reliably on EVERY free API key (Gemini, Groq, OpenRouter :free, OpenAI, Claude, Grok)
 * even when paid raster image quotas are 0.
 */
object VectorDiagramRenderer {

    private const val CANVAS_W = 1200
    private const val CANVAS_H = 900

    const val VECTOR_SYSTEM_PROMPT: String = """You are a world-class scientific illustrator and vector graphic designer.
Your job is to design a crisp, visually stunning 1200x900 vector illustration or diagram for the user's request and output ONLY valid JSON (no markdown prose outside the JSON).

Use a coordinate system from x=0..1200, y=0..900. Reserve y=0..110 for a clean title/subtitle header, and place rich visual elements across x=60..1140, y=130..850 with balanced spacing and zero overlapping text.

Output STRICTLY this JSON schema:
{
  "title": "Short Crisp Title",
  "subtitle": "Concise 1-line subtitle or formula",
  "caption": "1-sentence description of the generated illustration",
  "bg_top": "#F8FAFC",
  "bg_bottom": "#EEF2FF",
  "show_grid": true,
  "shapes": [
    {"type": "rounded_rect", "x": 80, "y": 150, "w": 320, "h": 140, "rx": 20, "fill": "#DBEAFE", "stroke": "#2563EB", "stroke_width": 3},
    {"type": "circle", "cx": 600, "cy": 460, "r": 160, "fill": "#EFF6FF", "stroke": "#1D4ED8", "stroke_width": 4},
    {"type": "ellipse", "cx": 600, "cy": 460, "rx": 240, "ry": 90, "fill": "none", "stroke": "#6366F1", "stroke_width": 3, "dashed": true},
    {"type": "line", "x1": 160, "y1": 740, "x2": 1040, "y2": 740, "stroke": "#334155", "stroke_width": 3, "dashed": false},
    {"type": "arrow", "x1": 400, "y1": 220, "x2": 520, "y2": 320, "stroke": "#0F766E", "stroke_width": 4},
    {"type": "polygon", "points": [[500,620],[700,620],[600,450]], "fill": "#FEF3C7", "stroke": "#D97706", "stroke_width": 3},
    {"type": "curve", "points": [[180,680],[360,360],[600,480],[840,260],[1020,380]], "stroke": "#DC2626", "stroke_width": 5, "fill": "none"},
    {"type": "text", "x": 600, "y": 465, "text": "f(x) = sin(x)", "size": 28, "color": "#0F172A", "bold": true, "align": "center"}
  ]
}

Design Rules:
- Include 14 to 42 thoughtfully composed shapes for high visual richness (axes, curves, arrows, callout boxes, planets/orbits, nodes, badges, legends, mathematical labels).
- Use harmonious modern hex colors (deep slate #0F172A, cobalt #2563EB, teal #0D9488, amber #D97706, violet #7C3AED, rose #E11D48, soft tinted fills).
- Never let labels overlap shapes or run off-canvas (keep x in 80..1120, y in 140..860).
- Return ONLY the JSON object."""

    data class RenderOutput(
        val bitmap: Bitmap,
        val caption: String,
    )

    fun renderFromAiText(rawAiText: String, fallbackPrompt: String): RenderOutput? {
        val json = extractJsonObject(rawAiText) ?: return null
        val bitmap = Bitmap.createBitmap(CANVAS_W, CANVAS_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgTop = parseColorSafe(json.optString("bg_top", "#F8FAFC"), Color.parseColor("#F8FAFC"))
        val bgBottom = parseColorSafe(json.optString("bg_bottom", "#EEF2FF"), Color.parseColor("#EEF2FF"))
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                0f,
                CANVAS_H.toFloat(),
                bgTop,
                bgBottom,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, CANVAS_W.toFloat(), CANVAS_H.toFloat(), bgPaint)

        // Subtle studio grid if requested
        if (json.optBoolean("show_grid", true)) {
            val isDarkBg = isDarkColor(bgTop)
            val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDarkBg) Color.argb(26, 255, 255, 255) else Color.argb(24, 30, 64, 175)
                strokeWidth = 1.2f
            }
            val step = 40f
            var x = step
            while (x < CANVAS_W) {
                canvas.drawLine(x, 0f, x, CANVAS_H.toFloat(), gridPaint)
                x += step
            }
            var y = step
            while (y < CANVAS_H) {
                canvas.drawLine(0f, y, CANVAS_W.toFloat(), y, gridPaint)
                y += step
            }
        }

        // Subtle outer border frame
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = if (isDarkColor(bgTop)) Color.argb(50, 255, 255, 255) else Color.argb(45, 37, 99, 235)
        }
        canvas.drawRoundRect(RectF(18f, 18f, CANVAS_W - 18f, CANVAS_H - 18f), 26f, 26f, framePaint)

        // Header title & subtitle
        val title = json.optString("title", "").trim().ifBlank { fallbackPrompt.take(46) }
        val subtitle = json.optString("subtitle", "").trim()
        val headerColor = if (isDarkColor(bgTop)) Color.WHITE else Color.parseColor("#0F172A")
        val subColor = if (isDarkColor(bgTop)) Color.parseColor("#CBD5E1") else Color.parseColor("#475569")

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = headerColor
            textSize = 36f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText(title.take(64), 52f, 68f, titlePaint)

        if (subtitle.isNotBlank()) {
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = subColor
                textSize = 21f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                textAlign = Paint.Align.LEFT
            }
            canvas.drawText(subtitle.take(92), 52f, 100f, subPaint)
        }

        // Header accent divider
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2563EB")
            strokeWidth = 3f
        }
        canvas.drawLine(52f, 116f, CANVAS_W - 52f, 116f, accentPaint)

        // Draw AI vector shapes
        val shapes = json.optJSONArray("shapes") ?: JSONArray()
        var drawnCount = 0
        for (i in 0 until shapes.length()) {
            val shape = shapes.optJSONObject(i) ?: continue
            if (drawShape(canvas, shape, headerColor)) {
                drawnCount++
            }
        }

        if (drawnCount == 0) {
            bitmap.recycle()
            return null
        }

        // Subtle studio watermark
        val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subColor
            alpha = 140
            textSize = 15f
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("LiveMaths AI Vector Studio", CANVAS_W - 44f, CANVAS_H - 32f, wmPaint)

        val caption = json.optString("caption", "").trim()
            .ifBlank { "Vector illustration: $title" }
        return RenderOutput(bitmap = bitmap, caption = caption)
    }

    private fun drawShape(canvas: Canvas, obj: JSONObject, defaultTextColor: Int): Boolean {
        val type = obj.optString("type", "").lowercase().trim()
        val fillStr = obj.optString("fill", "none").trim()
        val strokeStr = obj.optString("stroke", "none").trim()
        val strokeWidth = obj.optDouble("stroke_width", 3.0).toFloat().coerceIn(1f, 24f)
        val dashed = obj.optBoolean("dashed", false)

        val fillColor = if (fillStr.equals("none", true) || fillStr.isEmpty()) null else parseColorNullable(fillStr)
        val strokeColor = if (strokeStr.equals("none", true) || strokeStr.isEmpty()) null else parseColorNullable(strokeStr)

        fun makeFillPaint(): Paint? = fillColor?.let { c ->
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = c
            }
        }

        fun makeStrokePaint(fallback: Int? = null): Paint? = (strokeColor ?: fallback)?.let { c ->
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = c
                this.strokeWidth = strokeWidth
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                if (dashed) {
                    pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
                }
            }
        }

        return when (type) {
            "rect", "rounded_rect", "box", "badge" -> {
                val x = obj.optDouble("x", 100.0).toFloat()
                val y = obj.optDouble("y", 150.0).toFloat()
                val w = obj.optDouble("w", obj.optDouble("width", 180.0)).toFloat().coerceAtLeast(4f)
                val h = obj.optDouble("h", obj.optDouble("height", 80.0)).toFloat().coerceAtLeast(4f)
                val rx = obj.optDouble("rx", if (type == "rect") 4.0 else 18.0).toFloat().coerceAtLeast(0f)
                val rect = RectF(x, y, x + w, y + h)
                makeFillPaint()?.let { canvas.drawRoundRect(rect, rx, rx, it) }
                makeStrokePaint()?.let { canvas.drawRoundRect(rect, rx, rx, it) }
                val label = obj.optString("label", obj.optString("text", "")).trim()
                if (label.isNotEmpty()) {
                    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = parseColorSafe(obj.optString("text_color", ""), defaultTextColor)
                        textSize = obj.optDouble("size", 22.0).toFloat().coerceIn(13f, 44f)
                        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                        textAlign = Paint.Align.CENTER
                    }
                    val fm = tp.fontMetrics
                    val cy = rect.centerY() - (fm.ascent + fm.descent) / 2f
                    canvas.drawText(label, rect.centerX(), cy, tp)
                }
                true
            }
            "circle" -> {
                val cx = obj.optDouble("cx", obj.optDouble("x", 600.0)).toFloat()
                val cy = obj.optDouble("cy", obj.optDouble("y", 450.0)).toFloat()
                val r = obj.optDouble("r", obj.optDouble("radius", 60.0)).toFloat().coerceAtLeast(2f)
                makeFillPaint()?.let { canvas.drawCircle(cx, cy, r, it) }
                makeStrokePaint()?.let { canvas.drawCircle(cx, cy, r, it) }
                true
            }
            "ellipse", "oval" -> {
                val cx = obj.optDouble("cx", 600.0).toFloat()
                val cy = obj.optDouble("cy", 450.0).toFloat()
                val rx = obj.optDouble("rx", 120.0).toFloat().coerceAtLeast(2f)
                val ry = obj.optDouble("ry", 60.0).toFloat().coerceAtLeast(2f)
                val rect = RectF(cx - rx, cy - ry, cx + rx, cy + ry)
                makeFillPaint()?.let { canvas.drawOval(rect, it) }
                makeStrokePaint()?.let { canvas.drawOval(rect, it) }
                true
            }
            "line" -> {
                val x1 = obj.optDouble("x1", 100.0).toFloat()
                val y1 = obj.optDouble("y1", 450.0).toFloat()
                val x2 = obj.optDouble("x2", 1100.0).toFloat()
                val y2 = obj.optDouble("y2", 450.0).toFloat()
                makeStrokePaint(Color.parseColor("#334155"))?.let {
                    canvas.drawLine(x1, y1, x2, y2, it)
                }
                true
            }
            "arrow" -> {
                val x1 = obj.optDouble("x1", 100.0).toFloat()
                val y1 = obj.optDouble("y1", 450.0).toFloat()
                val x2 = obj.optDouble("x2", 400.0).toFloat()
                val y2 = obj.optDouble("y2", 450.0).toFloat()
                val paint = makeStrokePaint(Color.parseColor("#2563EB")) ?: return false
                canvas.drawLine(x1, y1, x2, y2, paint)
                val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
                val headLen = (14f + strokeWidth * 1.6f).coerceIn(14f, 28f)
                val headAngle = Math.toRadians(28.0)
                val hx1 = x2 - headLen * cos(angle - headAngle).toFloat()
                val hy1 = y2 - headLen * sin(angle - headAngle).toFloat()
                val hx2 = x2 - headLen * cos(angle + headAngle).toFloat()
                val hy2 = y2 - headLen * sin(angle + headAngle).toFloat()
                val headPath = Path().apply {
                    moveTo(x2, y2)
                    lineTo(hx1, hy1)
                    lineTo(hx2, hy2)
                    close()
                }
                val headFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = paint.color
                }
                canvas.drawPath(headPath, headFill)
                true
            }
            "polygon", "polyline", "curve", "path" -> {
                val pts = parsePointList(obj.optJSONArray("points"))
                if (pts.size < 2) return false
                val path = Path()
                path.moveTo(pts[0].first, pts[0].second)
                if (type == "curve" && pts.size >= 3) {
                    for (i in 1 until pts.size - 1) {
                        val curr = pts[i]
                        val next = pts[i + 1]
                        path.quadTo(curr.first, curr.second, (curr.first + next.first) / 2f, (curr.second + next.second) / 2f)
                    }
                    val last = pts.last()
                    path.lineTo(last.first, last.second)
                } else {
                    for (i in 1 until pts.size) {
                        path.lineTo(pts[i].first, pts[i].second)
                    }
                }
                if (type == "polygon") path.close()
                makeFillPaint()?.let { canvas.drawPath(path, it) }
                makeStrokePaint(if (fillColor == null) Color.parseColor("#2563EB") else null)?.let {
                    canvas.drawPath(path, it)
                }
                true
            }
            "arc" -> {
                val cx = obj.optDouble("cx", 600.0).toFloat()
                val cy = obj.optDouble("cy", 450.0).toFloat()
                val r = obj.optDouble("r", 100.0).toFloat().coerceAtLeast(4f)
                val startAngle = obj.optDouble("start_angle", 0.0).toFloat()
                val sweepAngle = obj.optDouble("sweep_angle", 90.0).toFloat()
                val rect = RectF(cx - r, cy - r, cx + r, cy + r)
                makeStrokePaint(Color.parseColor("#2563EB"))?.let {
                    canvas.drawArc(rect, startAngle, sweepAngle, false, it)
                }
                true
            }
            "text", "label" -> {
                val text = obj.optString("text", "").trim()
                if (text.isEmpty()) return false
                val x = obj.optDouble("x", 600.0).toFloat().coerceIn(36f, CANVAS_W - 36f)
                val y = obj.optDouble("y", 450.0).toFloat().coerceIn(135f, CANVAS_H - 36f)
                val size = obj.optDouble("size", 22.0).toFloat().coerceIn(13f, 52f)
                val bold = obj.optBoolean("bold", false)
                val align = when (obj.optString("align", "left").lowercase()) {
                    "center" -> Paint.Align.CENTER
                    "right" -> Paint.Align.RIGHT
                    else -> Paint.Align.LEFT
                }
                val color = parseColorSafe(obj.optString("color", ""), defaultTextColor)
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    textSize = size
                    typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
                    textAlign = align
                }
                val lines = text.split("\n")
                val lineHeight = size * 1.28f
                lines.forEachIndexed { idx, line ->
                    canvas.drawText(line, x, y + idx * lineHeight, tp)
                }
                true
            }
            else -> false
        }
    }

    private fun parsePointList(arr: JSONArray?): List<Pair<Float, Float>> {
        if (arr == null) return emptyList()
        val list = mutableListOf<Pair<Float, Float>>()
        for (i in 0 until arr.length()) {
            val pair = arr.optJSONArray(i)
            if (pair != null && pair.length() >= 2) {
                list.add(pair.optDouble(0, 0.0).toFloat() to pair.optDouble(1, 0.0).toFloat())
            } else {
                val ptObj = arr.optJSONObject(i)
                if (ptObj != null) {
                    list.add(ptObj.optDouble("x", 0.0).toFloat() to ptObj.optDouble("y", 0.0).toFloat())
                }
            }
        }
        return list
    }

    private fun extractJsonObject(raw: String): JSONObject? {
        val trimmed = raw.trim()
        runCatching { return JSONObject(trimmed) }
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) {
            runCatching { return JSONObject(trimmed.substring(start, end + 1)) }
        }
        return null
    }

    private fun parseColorNullable(raw: String): Int? {
        val clean = raw.trim()
        if (clean.isEmpty() || clean.equals("none", true) || clean.equals("transparent", true)) return null
        return runCatching { Color.parseColor(clean) }.getOrNull()
    }

    private fun parseColorSafe(raw: String, fallback: Int): Int =
        parseColorNullable(raw) ?: fallback

    private fun isDarkColor(color: Int): Boolean {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val luminance = (0.299 * r + 0.587 * g + 0.114 * b)
        return luminance < 128.0
    }
}
