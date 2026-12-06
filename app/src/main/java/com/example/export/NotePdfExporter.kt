package com.example.export

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.data.local.NoteRepository
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CalligraphyItem
import com.example.model.CustomHandwritingFont
import com.example.model.MathRegion
import com.example.model.NoteDocument
import com.example.model.NotePageData
import com.example.model.PaperStyle
import com.example.model.SolveState
import com.example.model.Stroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

data class PdfExportOptions(
    val currentPageOnly: Boolean = false,
    val currentPageIndex: Int = 0,
    val includePaperPattern: Boolean = true,
    val includePendingPreviews: Boolean = true,
)

object NotePdfExporter {

    // Crisp A4 portrait canvas at 144 DPI (2x standard 72pt) for sharp handwriting, calligraphy & math
    private const val PAGE_WIDTH = 1190
    private const val PAGE_HEIGHT = 1684
    private const val MARGIN_X = 64f
    private const val HEADER_HEIGHT = 86f
    private const val FOOTER_HEIGHT = 56f

    fun buildSuggestedFileName(title: String): String {
        val sanitized = title
            .trim()
            .replace(Regex("[^a-zA-Z0-9._-]+"), "_")
            .trim('_')
            .ifEmpty { "LiveMaths_Note" }
        return "$sanitized.pdf"
    }

    suspend fun exportToUri(
        context: Context,
        uri: Uri,
        document: NoteDocument,
        options: PdfExportOptions,
        customFonts: List<CustomHandwritingFont> = emptyList(),
        useCalligraphyFontForMath: Boolean = false,
        activeCalligraphyFontId: String = BuiltinCalligraphyFont.CAVEAT.id,
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val pagesToExport = selectPages(document, options)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                renderPdfDocument(
                    context = context,
                    document = document,
                    pages = pagesToExport,
                    options = options,
                    customFonts = customFonts,
                    mathFontId = if (useCalligraphyFontForMath) activeCalligraphyFontId else BuiltinCalligraphyFont.CAVEAT.id,
                    outputStream = out,
                )
            } ?: error("Unable to open destination file for writing")
            pagesToExport.size
        }
    }

    suspend fun exportToShareUri(
        context: Context,
        document: NoteDocument,
        options: PdfExportOptions,
        customFonts: List<CustomHandwritingFont> = emptyList(),
        useCalligraphyFontForMath: Boolean = false,
        activeCalligraphyFontId: String = BuiltinCalligraphyFont.CAVEAT.id,
    ): Result<Pair<Uri, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            val pagesToExport = selectPages(document, options)
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val pdfFile = File(exportDir, buildSuggestedFileName(document.title))
            FileOutputStream(pdfFile).use { out ->
                renderPdfDocument(
                    context = context,
                    document = document,
                    pages = pagesToExport,
                    options = options,
                    customFonts = customFonts,
                    mathFontId = if (useCalligraphyFontForMath) activeCalligraphyFontId else BuiltinCalligraphyFont.CAVEAT.id,
                    outputStream = out,
                )
            }
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                pdfFile,
            )
            contentUri to pagesToExport.size
        }
    }

    private fun selectPages(document: NoteDocument, options: PdfExportOptions): List<NotePageData> {
        if (document.pages.isEmpty()) return emptyList()
        return if (options.currentPageOnly) {
            listOf(document.pages.getOrElse(options.currentPageIndex) { document.pages.first() })
        } else {
            document.pages
        }
    }

    private fun renderPdfDocument(
        context: Context,
        document: NoteDocument,
        pages: List<NotePageData>,
        options: PdfExportOptions,
        customFonts: List<CustomHandwritingFont>,
        mathFontId: String,
        outputStream: OutputStream,
    ) {
        val pdfDocument = PdfDocument()
        val uiTypeface = runCatching {
            ResourcesCompat.getFont(context, R.font.plus_jakarta_sans)
        }.getOrNull() ?: Typeface.SANS_SERIF

        try {
            val totalPages = pages.size.coerceAtLeast(1)
            pages.forEachIndexed { idx, pageData ->
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, idx + 1).create()
                val pdfPage = pdfDocument.startPage(pageInfo)
                drawPdfPage(
                    context = context,
                    canvas = pdfPage.canvas,
                    document = document,
                    pageData = pageData,
                    pageNumber = idx + 1,
                    totalPages = totalPages,
                    options = options,
                    uiTypeface = uiTypeface,
                    mathFontId = mathFontId,
                    customFonts = customFonts,
                )
                pdfDocument.finishPage(pdfPage)
            }
            pdfDocument.writeTo(outputStream)
            outputStream.flush()
        } finally {
            pdfDocument.close()
        }
    }

    private fun drawPdfPage(
        context: Context,
        canvas: Canvas,
        document: NoteDocument,
        pageData: NotePageData,
        pageNumber: Int,
        totalPages: Int,
        options: PdfExportOptions,
        uiTypeface: Typeface,
        mathFontId: String,
        customFonts: List<CustomHandwritingFont>,
    ) {
        // 1. Crisp Studio White background
        canvas.drawColor(Color.WHITE)

        val contentLeft = MARGIN_X
        val contentTop = HEADER_HEIGHT
        val contentRight = PAGE_WIDTH - MARGIN_X
        val contentBottom = PAGE_HEIGHT - FOOTER_HEIGHT
        val contentW = contentRight - contentLeft
        val contentH = contentBottom - contentTop

        // 2. Optional Paper Pattern inside printable sheet
        if (options.includePaperPattern) {
            drawPaperPattern(
                canvas = canvas,
                style = document.paperStyle,
                left = contentLeft,
                top = contentTop,
                right = contentRight,
                bottom = contentBottom,
            )
        }

        // 3. Subtle Studio Header (Note Title + Date)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1A1D23.toInt()
            textSize = 26f
            typeface = Typeface.create(uiTypeface, Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF64748B.toInt()
            textSize = 18f
            typeface = uiTypeface
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE2E8F0.toInt()
            strokeWidth = 1.5f
        }
        canvas.drawText(document.title, MARGIN_X, 48f, titlePaint)
        val dateText = NoteRepository.formatShortDate(document.updatedAt)
        val dateW = metaPaint.measureText(dateText)
        canvas.drawText(dateText, PAGE_WIDTH - MARGIN_X - dateW, 48f, metaPaint)
        canvas.drawLine(MARGIN_X, HEADER_HEIGHT - 16f, PAGE_WIDTH - MARGIN_X, HEADER_HEIGHT - 16f, dividerPaint)

        // 4. Filter eligible math regions
        val regionsToDraw = pageData.mathRegions.filter { region ->
            region.state == SolveState.ACCEPTED ||
                (options.includePendingPreviews && region.state == SolveState.PREVIEW)
        }

        // 5. Fit strokes + calligraphy + math answers cleanly onto the PDF page preserving aspect ratio
        if (pageData.strokes.isNotEmpty() || regionsToDraw.isNotEmpty() || pageData.calligraphyItems.isNotEmpty()) {
            val bounds = computePageContentBounds(
                strokes = pageData.strokes,
                regions = regionsToDraw,
                calligraphyItems = pageData.calligraphyItems,
            )
            val pad = 36f
            val srcW = max(bounds.width(), 320f)
            val srcH = max(bounds.height(), 320f)
            val availW = contentW - pad * 2f
            val availH = contentH - pad * 2f
            val scale = min(availW / srcW, availH / srcH).coerceAtMost(1.35f)

            val tx = contentLeft + pad - bounds.left * scale
            val ty = contentTop + pad - bounds.top * scale

            canvas.save()
            canvas.clipRect(contentLeft, contentTop, contentRight, contentBottom)
            canvas.translate(tx, ty)
            canvas.scale(scale, scale)

            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }

            // Draw highlighters beneath dark ink
            for (stroke in pageData.strokes) {
                if (!stroke.isHighlighter) continue
                strokePaint.color = stroke.color
                strokePaint.strokeWidth = stroke.width
                drawBezierStroke(canvas, stroke, strokePaint)
            }
            for (stroke in pageData.strokes) {
                if (stroke.isHighlighter) continue
                strokePaint.color = stroke.color
                strokePaint.strokeWidth = stroke.width
                drawBezierStroke(canvas, stroke, strokePaint)
            }

            // Draw converted Calligraphy & Custom Handwriting text items
            for (item in pageData.calligraphyItems) {
                CalligraphyFontRenderer.drawStyledText(
                    canvas = canvas,
                    context = context,
                    text = item.text,
                    anchorX = item.anchorPoint.x,
                    anchorY = item.anchorPoint.y,
                    fontSizePx = item.fontSizePx,
                    colorArgb = item.colorArgb,
                    fontId = item.fontId,
                    customFonts = customFonts,
                )
            }

            // Draw inline handwritten math answers & matrices
            for (region in regionsToDraw) {
                drawMathRegionPdf(context, canvas, region, mathFontId, customFonts)
            }

            canvas.restore()
        }

        // 6. Subtle Footer (LiveMaths Note · Page X / Y)
        canvas.drawLine(MARGIN_X, contentBottom + 10f, PAGE_WIDTH - MARGIN_X, contentBottom + 10f, dividerPaint)
        canvas.drawText("LiveMaths Note", MARGIN_X, PAGE_HEIGHT - 20f, metaPaint)
        val pageLabel = "Page $pageNumber / $totalPages"
        val labelW = metaPaint.measureText(pageLabel)
        canvas.drawText(pageLabel, PAGE_WIDTH - MARGIN_X - labelW, PAGE_HEIGHT - 20f, metaPaint)
    }

    private fun drawPaperPattern(
        canvas: Canvas,
        style: PaperStyle,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
    ) {
        if (style == PaperStyle.BLANK) return

        val minorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE8EDF5.toInt()
            strokeWidth = 1f
        }
        val majorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFD9E1EC.toInt()
            strokeWidth = 1.4f
        }

        when (style) {
            PaperStyle.GRID -> {
                val step = 34f
                var col = 0
                var x = left
                while (x <= right) {
                    canvas.drawLine(x, top, x, bottom, if (col % 5 == 0) majorPaint else minorPaint)
                    x += step
                    col++
                }
                var row = 0
                var y = top
                while (y <= bottom) {
                    canvas.drawLine(left, y, right, y, if (row % 5 == 0) majorPaint else minorPaint)
                    y += step
                    row++
                }
            }

            PaperStyle.RULED -> {
                val step = 46f
                var y = top + step
                while (y <= bottom) {
                    canvas.drawLine(left, y, right, y, minorPaint)
                    y += step
                }
                val marginPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0x66FCA5A5
                    strokeWidth = 1.6f
                }
                canvas.drawLine(left + 76f, top, left + 76f, bottom, marginPaint)
            }

            PaperStyle.BLANK -> Unit
        }
    }

    private fun computePageContentBounds(
        strokes: List<Stroke>,
        regions: List<MathRegion>,
        calligraphyItems: List<CalligraphyItem>,
    ): RectF {
        val rect = RectF()
        var initialized = false
        for (s in strokes) {
            if (!initialized) {
                rect.set(s.bounds)
                initialized = true
            } else {
                rect.union(s.bounds)
            }
        }
        for (r in regions) {
            val b = r.estimatedAnswerBounds()
            if (!initialized) {
                rect.set(b)
                initialized = true
            } else {
                rect.union(b)
            }
        }
        for (c in calligraphyItems) {
            val b = c.estimatedBounds()
            if (!initialized) {
                rect.set(b)
                initialized = true
            } else {
                rect.union(b)
            }
        }
        return rect
    }

    private fun drawBezierStroke(canvas: Canvas, stroke: Stroke, paint: Paint) {
        val pts = stroke.points
        if (pts.isEmpty()) return
        if (pts.size == 1) {
            canvas.drawPoint(pts[0].x, pts[0].y, paint)
            return
        }
        val path = Path()
        path.moveTo(pts[0].x, pts[0].y)
        for (i in 1 until pts.size) {
            val prev = pts[i - 1]
            val curr = pts[i]
            val midX = (prev.x + curr.x) / 2f
            val midY = (prev.y + curr.y) / 2f
            path.quadTo(prev.x, prev.y, midX, midY)
        }
        val last = pts.last()
        path.lineTo(last.x, last.y)
        canvas.drawPath(path, paint)
    }

    private fun drawMathRegionPdf(
        context: Context,
        canvas: Canvas,
        region: MathRegion,
        mathFontId: String,
        customFonts: List<CustomHandwritingFont>,
    ) {
        val safeLine = region.lineHeight.coerceIn(32f, 115f)
        val inkColor = if (region.state == SolveState.ACCEPTED) 0xFF1A1A1A.toInt() else 0xFF888888.toInt()

        if (region.isMatrix && region.matrixRows.isNotEmpty()) {
            val tf = CalligraphyFontRenderer.resolveTypeface(context, mathFontId, customFonts)
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = inkColor
                typeface = tf
                style = Paint.Style.FILL
                textSize = safeLine * 0.65f
                textAlign = Paint.Align.CENTER
            }

            val rows = region.matrixRows.size
            val cols = region.matrixRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
            val maxCellW = region.matrixRows.flatten().maxOfOrNull { textPaint.measureText(it) } ?: safeLine
            val cellW = max(maxCellW + safeLine * 0.38f, safeLine * 0.72f)
            val cellH = safeLine * 0.72f
            val innerPadX = safeLine * 0.26f
            val innerPadY = safeLine * 0.14f
            val totalW = cols * cellW + innerPadX * 2f
            val totalH = rows * cellH + innerPadY * 2f

            val left = region.anchorPoint.x
            val top = region.anchorPoint.y - totalH / 2f
            val right = left + totalW
            val bottom = top + totalH
            val hook = safeLine * 0.22f

            val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = inkColor
                style = Paint.Style.STROKE
                strokeWidth = (safeLine * 0.055f).coerceIn(2.2f, 4.5f)
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawLine(left + hook, top, left, top, bracketPaint)
            canvas.drawLine(left, top, left, bottom, bracketPaint)
            canvas.drawLine(left, bottom, left + hook, bottom, bracketPaint)
            canvas.drawLine(right - hook, top, right, top, bracketPaint)
            canvas.drawLine(right, top, right, bottom, bracketPaint)
            canvas.drawLine(right, bottom, right - hook, bottom, bracketPaint)

            val fm = textPaint.fontMetrics
            val adjust = -(fm.ascent + fm.descent) / 2f
            for (r in 0 until rows) {
                val row = region.matrixRows[r]
                val cy = top + innerPadY + (r + 0.5f) * cellH
                for (c in row.indices) {
                    val cx = left + innerPadX + (c + 0.5f) * cellW
                    canvas.drawText(row[c], cx, cy + adjust, textPaint)
                }
            }
        } else {
            val display = region.formattedAnswerText()
            if (display.isNotBlank()) {
                CalligraphyFontRenderer.drawStyledText(
                    canvas = canvas,
                    context = context,
                    text = display,
                    anchorX = region.anchorPoint.x,
                    anchorY = region.anchorPoint.y,
                    fontSizePx = safeLine * 0.88f,
                    colorArgb = inkColor,
                    fontId = mathFontId,
                    customFonts = customFonts,
                )
            }
        }
    }
}
