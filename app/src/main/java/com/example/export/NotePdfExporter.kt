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
import com.example.ui.canvas.MathRegionRenderLayout
import com.example.ui.canvas.MatrixRenderMetrics
import com.example.ui.canvas.PageViewportLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

data class PdfExportOptions(
    val currentPageOnly: Boolean = false,
    val currentPageIndex: Int = 0,
    val includePaperPattern: Boolean = true,
    val includePendingPreviews: Boolean = true,
    val viewportWidthPx: Float = 0f,
    val viewportHeightPx: Float = 0f,
    val viewportDensity: Float = 2f,
)

object NotePdfExporter {

    // Crisp A4 portrait canvas at 144 DPI (2x standard 72pt) for sharp handwriting, calligraphy & matrices
    private const val PAGE_WIDTH = 1190
    private const val PAGE_HEIGHT = 1684
    private const val MARGIN_X = 64f
    private const val HEADER_HEIGHT = 86f
    private const val FOOTER_HEIGHT = 56f

    fun buildSuggestedFileName(
        title: String,
        currentPageOnly: Boolean = false,
        currentPageIndex: Int = 0,
        totalPages: Int = 1,
    ): String {
        val sanitized = title
            .trim()
            .replace(Regex("[^a-zA-Z0-9._-]+"), "_")
            .trim('_')
            .ifEmpty { "LiveMaths_Note" }
        val pageSuffix = if (currentPageOnly && totalPages > 1) {
            "_Page${currentPageIndex + 1}"
        } else {
            ""
        }
        return "$sanitized$pageSuffix.pdf"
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
            val pdfFile = File(
                exportDir,
                buildSuggestedFileName(
                    title = document.title,
                    currentPageOnly = options.currentPageOnly,
                    currentPageIndex = options.currentPageIndex,
                    totalPages = document.pages.size.coerceAtLeast(1),
                ),
            )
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
            val totalNotePages = document.pages.size.coerceAtLeast(1)
            val totalExported = pages.size.coerceAtLeast(1)
            pages.forEachIndexed { idx, pageData ->
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, idx + 1).create()
                val pdfPage = pdfDocument.startPage(pageInfo)
                val displayPageNumber = if (options.currentPageOnly) {
                    (pageData.pageIndex + 1).coerceIn(1, totalNotePages)
                } else {
                    idx + 1
                }
                val displayTotalPages = if (options.currentPageOnly) totalNotePages else totalExported

                drawPdfPage(
                    context = context,
                    canvas = pdfPage.canvas,
                    document = document,
                    pageData = pageData,
                    pageNumber = displayPageNumber,
                    totalPages = displayTotalPages,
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

        val hasViewportFrame = options.viewportWidthPx > 64f && options.viewportHeightPx > 64f
        val density = options.viewportDensity.coerceIn(1f, 5f)

        // 2. Subtle Studio Header (Note Title + Date)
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

        // 3. Filter eligible math regions and compute exact PageViewportLayout matching the live canvas
        val regionsToDraw = pageData.mathRegions.filter { region ->
            region.state == SolveState.ACCEPTED ||
                (options.includePendingPreviews && region.state == SolveState.PREVIEW)
        }

        val regionLayouts = regionsToDraw.associate { region ->
            region.id to PageViewportLayout.computeMathRegionLayout(
                context = context,
                region = region,
                mathFontId = mathFontId,
                customFonts = customFonts,
                pageWidthPx = options.viewportWidthPx,
                pageHeightPx = options.viewportHeightPx,
                density = density,
            )
        }
        val calligraphyLayouts = pageData.calligraphyItems.associate { item ->
            item.id to PageViewportLayout.computeCalligraphyLayout(
                context = context,
                item = item,
                customFonts = customFonts,
                pageWidthPx = options.viewportWidthPx,
                pageHeightPx = options.viewportHeightPx,
                density = density,
            )
        }

        // 4. Determine source coordinate frame:
        //    When exported from the live 100% canvas, map the EXACT page viewport frame (0..W, 0..H)
        //    so handwritten strokes, equations, and rendered matrix results keep their exact on-screen
        //    positions, proportions, and grid alignment.
        val hasContent = pageData.strokes.isNotEmpty() || regionsToDraw.isNotEmpty() || pageData.calligraphyItems.isNotEmpty()
        if (hasViewportFrame) {
            val sourceFrame = RectF(0f, 0f, options.viewportWidthPx, options.viewportHeightPx)
            if (hasContent) {
                val contentBounds = computeRenderedContentBounds(
                    strokes = pageData.strokes,
                    regionLayouts = regionLayouts.values,
                    calligraphyLayouts = calligraphyLayouts.values,
                )
                // Expand gently only if legacy content sits outside the 100% frame so nothing is clipped
                if (!contentBounds.isEmpty) {
                    val margin = 12f * density
                    sourceFrame.union(
                        RectF(
                            contentBounds.left - margin,
                            contentBounds.top - margin,
                            contentBounds.right + margin,
                            contentBounds.bottom + margin,
                        ),
                    )
                }
            }

            val scale = min(contentW / sourceFrame.width(), contentH / sourceFrame.height())
            val drawnW = sourceFrame.width() * scale
            val drawnH = sourceFrame.height() * scale
            val sheetLeft = contentLeft + (contentW - drawnW) / 2f
            val sheetTop = contentTop + (contentH - drawnH) / 2f
            val sheetRight = sheetLeft + drawnW
            val sheetBottom = sheetTop + drawnH

            val tx = sheetLeft - sourceFrame.left * scale
            val ty = sheetTop - sourceFrame.top * scale

            canvas.save()
            canvas.clipRect(sheetLeft, sheetTop, sheetRight, sheetBottom)
            canvas.translate(tx, ty)
            canvas.scale(scale, scale)

            // Draw paper pattern in exact canvas coordinate space so ink & matrices align to the same grid lines
            if (options.includePaperPattern) {
                drawViewportAlignedPaperPattern(
                    canvas = canvas,
                    style = document.paperStyle,
                    frame = sourceFrame,
                    density = density,
                )
            }

            drawPageInkAndResults(
                context = context,
                canvas = canvas,
                strokes = pageData.strokes,
                calligraphyItems = pageData.calligraphyItems,
                calligraphyLayouts = calligraphyLayouts,
                regionsToDraw = regionsToDraw,
                regionLayouts = regionLayouts,
                mathFontId = mathFontId,
                customFonts = customFonts,
            )

            canvas.restore()

            // Crisp hairline border around the preserved page sheet
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFE2E8F0.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 1.2f
            }
            canvas.drawRect(sheetLeft, sheetTop, sheetRight, sheetBottom, borderPaint)
        } else {
            // Library / headless fallback when no active canvas viewport dimensions are available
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

            if (hasContent) {
                val bounds = computeRenderedContentBounds(
                    strokes = pageData.strokes,
                    regionLayouts = regionLayouts.values,
                    calligraphyLayouts = calligraphyLayouts.values,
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

                drawPageInkAndResults(
                    context = context,
                    canvas = canvas,
                    strokes = pageData.strokes,
                    calligraphyItems = pageData.calligraphyItems,
                    calligraphyLayouts = calligraphyLayouts,
                    regionsToDraw = regionsToDraw,
                    regionLayouts = regionLayouts,
                    mathFontId = mathFontId,
                    customFonts = customFonts,
                )

                canvas.restore()
            }
        }

        // 5. Subtle Footer (LiveMaths Note · Page X / Y)
        canvas.drawLine(MARGIN_X, contentBottom + 10f, PAGE_WIDTH - MARGIN_X, contentBottom + 10f, dividerPaint)
        canvas.drawText("LiveMaths Note", MARGIN_X, PAGE_HEIGHT - 20f, metaPaint)
        val pageLabel = "Page $pageNumber / $totalPages"
        val labelW = metaPaint.measureText(pageLabel)
        canvas.drawText(pageLabel, PAGE_WIDTH - MARGIN_X - labelW, PAGE_HEIGHT - 20f, metaPaint)
    }

    private fun drawPageInkAndResults(
        context: Context,
        canvas: Canvas,
        strokes: List<Stroke>,
        calligraphyItems: List<CalligraphyItem>,
        calligraphyLayouts: Map<String, com.example.ui.canvas.CalligraphyRenderLayout>,
        regionsToDraw: List<MathRegion>,
        regionLayouts: Map<String, MathRegionRenderLayout>,
        mathFontId: String,
        customFonts: List<CustomHandwritingFont>,
    ) {
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        // Draw highlighters beneath crisp dark ink
        for (stroke in strokes) {
            if (!stroke.isHighlighter) continue
            strokePaint.color = stroke.color
            strokePaint.strokeWidth = stroke.width
            drawBezierStroke(canvas, stroke, strokePaint)
        }
        for (stroke in strokes) {
            if (stroke.isHighlighter) continue
            strokePaint.color = stroke.color
            strokePaint.strokeWidth = stroke.width
            drawBezierStroke(canvas, stroke, strokePaint)
        }

        // Draw converted Calligraphy & Custom Handwriting text items using exact wrapped layout
        for (item in calligraphyItems) {
            val layout = calligraphyLayouts[item.id]
            CalligraphyFontRenderer.drawStyledText(
                canvas = canvas,
                context = context,
                text = item.text,
                anchorX = layout?.anchorX ?: item.anchorPoint.x,
                anchorY = layout?.anchorY ?: item.anchorPoint.y,
                fontSizePx = item.fontSizePx,
                colorArgb = item.colorArgb,
                fontId = item.fontId,
                customFonts = customFonts,
                maxWidthPx = layout?.maxWidthPx,
                autoShrinkMinScale = layout?.autoShrinkMinScale ?: 1.0f,
            )
        }

        // Draw inline handwritten math answers & rendered matrices in exact layout
        for (region in regionsToDraw) {
            val layout = regionLayouts[region.id] ?: continue
            drawMathRegionPdf(
                context = context,
                canvas = canvas,
                region = region,
                layout = layout,
                mathFontId = mathFontId,
                customFonts = customFonts,
            )
        }
    }

    private fun drawViewportAlignedPaperPattern(
        canvas: Canvas,
        style: PaperStyle,
        frame: RectF,
        density: Float,
    ) {
        if (style == PaperStyle.BLANK) return

        val minorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE8EDF5.toInt()
            strokeWidth = 1.0f
        }
        val majorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFD9E1EC.toInt()
            strokeWidth = 1.4f
        }

        when (style) {
            PaperStyle.GRID -> {
                val spacing = 24f * density
                val startCol = floor(frame.left / spacing).toInt()
                val endCol = ceil(frame.right / spacing).toInt()
                for (c in startCol..endCol) {
                    val x = c * spacing
                    canvas.drawLine(x, frame.top, x, frame.bottom, if (c % 5 == 0) majorPaint else minorPaint)
                }
                val startRow = floor(frame.top / spacing).toInt()
                val endRow = ceil(frame.bottom / spacing).toInt()
                for (r in startRow..endRow) {
                    val y = r * spacing
                    canvas.drawLine(frame.left, y, frame.right, y, if (r % 5 == 0) majorPaint else minorPaint)
                }
            }

            PaperStyle.DOTTED -> {
                val spacing = 24f * density
                val dotRadius = (1.35f * density).coerceIn(1.2f, 3.2f)
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFCBD5E1.toInt()
                    this.style = Paint.Style.FILL
                }
                val startCol = floor(frame.left / spacing).toInt()
                val endCol = ceil(frame.right / spacing).toInt()
                val startRow = floor(frame.top / spacing).toInt()
                val endRow = ceil(frame.bottom / spacing).toInt()
                for (r in startRow..endRow) {
                    val y = r * spacing
                    for (c in startCol..endCol) {
                        val x = c * spacing
                        canvas.drawCircle(x, y, dotRadius, dotPaint)
                    }
                }
            }

            PaperStyle.RULED -> {
                val spacing = 32f * density
                val startRow = floor(frame.top / spacing).toInt()
                val endRow = ceil(frame.bottom / spacing).toInt()
                for (r in startRow..endRow) {
                    val y = r * spacing
                    canvas.drawLine(frame.left, y, frame.right, y, minorPaint)
                }
                val marginX = 56f * density
                if (marginX in frame.left..frame.right) {
                    val marginPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0x66FCA5A5
                        strokeWidth = 1.6f
                    }
                    canvas.drawLine(marginX, frame.top, marginX, frame.bottom, marginPaint)
                }
            }

            PaperStyle.BLANK -> Unit
        }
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

            PaperStyle.DOTTED -> {
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFCBD5E1.toInt()
                    this.style = Paint.Style.FILL
                }
                val step = 34f
                var y = top + step * 0.5f
                while (y <= bottom) {
                    var x = left + step * 0.5f
                    while (x <= right) {
                        canvas.drawCircle(x, y, 1.5f, dotPaint)
                        x += step
                    }
                    y += step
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

    private fun computeRenderedContentBounds(
        strokes: List<Stroke>,
        regionLayouts: Collection<MathRegionRenderLayout>,
        calligraphyLayouts: Collection<com.example.ui.canvas.CalligraphyRenderLayout>,
    ): RectF {
        val rect = RectF()
        var initialized = false
        fun include(box: RectF) {
            if (!initialized) {
                rect.set(box)
                initialized = true
            } else {
                rect.union(box)
            }
        }
        for (s in strokes) {
            include(s.bounds)
        }
        for (r in regionLayouts) {
            include(r.answerBounds)
        }
        for (c in calligraphyLayouts) {
            include(c.bounds)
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
        layout: MathRegionRenderLayout,
        mathFontId: String,
        customFonts: List<CustomHandwritingFont>,
    ) {
        val inkColor = if (region.state == SolveState.ACCEPTED) 0xFF1A1A1A.toInt() else 0xFF888888.toInt()

        if (region.isMatrix && region.matrixRows.isNotEmpty() && layout.matrixMetrics != null) {
            drawMatrixPdf(
                context = context,
                canvas = canvas,
                region = region,
                metrics = layout.matrixMetrics,
                inkColor = inkColor,
                mathFontId = mathFontId,
                customFonts = customFonts,
            )
        } else {
            val display = region.formattedAnswerText()
            if (display.isNotBlank()) {
                CalligraphyFontRenderer.drawStyledText(
                    canvas = canvas,
                    context = context,
                    text = display,
                    anchorX = layout.anchorX,
                    anchorY = layout.anchorY,
                    fontSizePx = layout.fontSizePx,
                    colorArgb = inkColor,
                    fontId = mathFontId,
                    customFonts = customFonts,
                    maxWidthPx = layout.maxWidthPx,
                    autoShrinkMinScale = layout.autoShrinkMinScale,
                )
            }
        }
    }

    private fun drawMatrixPdf(
        context: Context,
        canvas: Canvas,
        region: MathRegion,
        metrics: MatrixRenderMetrics,
        inkColor: Int,
        mathFontId: String,
        customFonts: List<CustomHandwritingFont>,
    ) {
        val tf = CalligraphyFontRenderer.resolveTypeface(context, mathFontId, customFonts)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            typeface = tf
            style = Paint.Style.FILL
            textSize = metrics.textSizePx
            textAlign = Paint.Align.CENTER
        }

        val left = metrics.left
        val top = metrics.top
        val right = metrics.right
        val bottom = metrics.bottom
        val hook = metrics.hook

        val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            style = Paint.Style.STROKE
            strokeWidth = metrics.strokeWidthPx
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawLine(left + hook, top, left, top, bracketPaint)
        canvas.drawLine(left, top, left, bottom, bracketPaint)
        canvas.drawLine(left, bottom, left + hook, bottom, bracketPaint)
        canvas.drawLine(right - hook, top, right, top, bracketPaint)
        canvas.drawLine(right, top, right, bottom, bracketPaint)
        canvas.drawLine(right, bottom, right - hook, bottom, bracketPaint)

        val fm = textPaint.fontMetrics
        val adjust = -(fm.ascent + fm.descent) / 2f
        for (r in region.matrixRows.indices) {
            val row = region.matrixRows[r]
            val cy = top + metrics.innerPadY + (r + 0.5f) * metrics.cellH
            for (c in row.indices) {
                val cx = left + metrics.innerPadX + (c + 0.5f) * metrics.cellW
                canvas.drawText(row[c], cx, cy + adjust, textPaint)
            }
        }
    }
}
