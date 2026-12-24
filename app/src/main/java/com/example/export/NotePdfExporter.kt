package com.example.export

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.local.NoteRepository
import com.example.model.NoteDocument
import com.example.model.NotePageData
import com.example.model.PageSpace
import com.example.render.ElementPainter
import com.example.render.InkPalette
import com.example.render.PageElement
import com.example.render.PageFonts
import com.example.render.PageScene
import com.example.render.PaperPattern
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

/** @param pageIndex the only page to export, or null for the whole note. */
data class PdfExportOptions(val pageIndex: Int? = null, val includePaper: Boolean = true)

/** Writes notes as A4 pages with vector ink, so they stay sharp in print. */
object NotePdfExporter {
    /** A4 in points (1/72 inch). */
    const val SHEET_WIDTH = 595
    const val SHEET_HEIGHT = 842
    private const val SIDE = 34f
    private const val HEADER = 48f
    private const val FOOTER = 32f
    private const val BODY_HEIGHT = SHEET_HEIGHT - HEADER - FOOTER

    /** Points per dp of the page at most, so a page with little on it isn't blown up. */
    private const val LARGEST_SCALE = 1.15f

    fun fileName(title: String, options: PdfExportOptions, pageCount: Int): String {
        val clean = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+"), " ").replace(Regex("\\s+"), " ").trim(' ', '.').take(80).ifEmpty { "Note" }
        return if (options.pageIndex != null && pageCount > 1) "$clean - page ${options.pageIndex + 1}.pdf" else "$clean.pdf"
    }

    /** @return the number of sheets written. */
    suspend fun saveTo(context: Context, uri: Uri, document: NoteDocument, options: PdfExportOptions, fonts: PageFonts): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("Android could not open that location")
                stream.use { write(context, document, options, fonts, it) }
            }
        }

    /** Writes to a private file that other apps can read through the returned address. */
    suspend fun shareable(context: Context, document: NoteDocument, options: PdfExportOptions, fonts: PageFonts): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val folder = File(context.cacheDir, "exports").apply { mkdirs() }
                folder.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 60 * 60 * 1000L }?.forEach { it.delete() }
                val file = File(folder, fileName(document.title, options, document.pages.size))
                FileOutputStream(file).use { write(context, document, options, fonts, it) }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
        }

    fun write(context: Context, document: NoteDocument, options: PdfExportOptions, fonts: PageFonts, output: OutputStream): Int {
        val pages = options.pageIndex?.let { listOfNotNull(document.pages.getOrNull(it)) } ?: document.pages
        val pdf = PdfDocument()
        val writer = Writer(context, document, options, fonts)
        try {
            var sheet = 0
            for (page in pages) {
                sheet = writer.addPage(pdf, page, sheet)
            }
            pdf.writeTo(output)
            output.flush()
            return sheet
        } finally {
            pdf.close()
        }
    }

    /**
     * Where a page taller than one sheet is cut, starting with [top]. Cuts go between lines of writing whenever
     * there is a gap in the last part of the sheet; otherwise where they cross the fewest strokes.
     */
    internal fun cuts(areas: List<RectF>, top: Float, bottom: Float, sheetHeight: Float): List<Float> {
        val out = mutableListOf(top)
        var from = top
        while (bottom - from > sheetHeight) {
            var best = from + sheetHeight
            var fewest = Int.MAX_VALUE
            for (step in 0..80) {
                val y = from + sheetHeight * (1f - 0.4f * step / 80f)
                val crossed = areas.count { it.top < y && it.bottom > y }
                if (crossed < fewest) {
                    fewest = crossed
                    best = y
                }
                if (crossed == 0) break
            }
            out += best
            from = best
        }
        return out
    }

    private class Writer(private val context: Context, private val document: NoteDocument, private val options: PdfExportOptions, private val fonts: PageFonts) {
        private val scene = PageScene(context, fonts)
        private val painter = ElementPainter(context, InkPalette.LIGHT)
        private val pattern = PaperPattern(InkPalette.LIGHT)
        private val font = runCatching { ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) }.getOrNull() ?: Typeface.SANS_SERIF
        private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = font; textSize = 12f; color = 0xFF1B1D22.toInt() }
        private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = font; textSize = 8.5f; color = 0xFF64748B.toInt() }

        /** @return the number of the last sheet written. */
        fun addPage(pdf: PdfDocument, page: NotePageData, sheetsBefore: Int): Int {
            val elements = scene.elements(page)
            val unit = 1f / PageSpace.REFERENCE_DENSITY // dp per page unit
            val pad = 6f * PageSpace.REFERENCE_DENSITY
            val content = PageScene.contentBounds(elements)?.apply { inset(-pad, -pad) }
            val left = min(content?.left ?: 0f, 0f)
            val right = max(content?.right ?: 0f, PageSpace.PHONE_PAGE_WIDTH)
            val scale = min((SHEET_WIDTH - 2 * SIDE) / (right - left), LARGEST_SCALE * unit)
            val top = min(content?.top ?: 0f, 0f)
            val bottom = max(content?.bottom ?: 0f, top + 1f)
            val cuts = cuts(elements.map { it.bounds }, top, bottom, BODY_HEIGHT / scale)
            var number = sheetsBefore
            cuts.forEachIndexed { i, from ->
                number++
                val sheet = pdf.startPage(PdfDocument.PageInfo.Builder(SHEET_WIDTH, SHEET_HEIGHT, number).create())
                drawSheet(sheet.canvas, page, elements, left, from, cuts.getOrNull(i + 1), scale, number, isFirst = i == 0)
                pdf.finishPage(sheet)
            }
            return number
        }

        private fun drawSheet(
            canvas: Canvas, page: NotePageData, elements: List<PageElement>, left: Float, from: Float, to: Float?, scale: Float, number: Int, isFirst: Boolean,
        ) {
            val panX = SIDE - left * scale
            val panY = HEADER - from * scale
            canvas.drawColor(android.graphics.Color.WHITE)
            canvas.save()
            canvas.clipRect(0f, HEADER, SHEET_WIDTH.toFloat(), SHEET_HEIGHT - FOOTER)
            if (options.includePaper) pattern.draw(canvas, document.paperStyle, SHEET_WIDTH.toFloat(), SHEET_HEIGHT.toFloat(), scale, panX, panY, 0.8f)
            val end = to ?: (from + BODY_HEIGHT / scale)
            canvas.clipRect(0f, HEADER, SHEET_WIDTH.toFloat(), HEADER + (end - from) * scale)
            canvas.translate(panX, panY)
            canvas.scale(scale, scale)
            for (element in elements) {
                if (element.bounds.bottom >= from && element.bounds.top <= end) painter.draw(canvas, element, fonts, forPrint = true)
            }
            canvas.restore()

            val room = SHEET_WIDTH - 2 * SIDE
            val pageLabel = if (document.pages.size > 1) "Page ${page.pageIndex + 1} of ${document.pages.size}" + (if (isFirst) "" else ", continued") else NoteRepository.formatShortDate(document.createdAt)
            val labelWidth = small.measureText(pageLabel)
            canvas.drawText(pageLabel, SHEET_WIDTH - SIDE - labelWidth, 30f, small)
            canvas.drawText(TextUtils.ellipsize(document.title, title, room - labelWidth - 16f, TextUtils.TruncateAt.END).toString(), SIDE, 30f, title)
            val sheetLabel = number.toString()
            canvas.drawText(sheetLabel, (SHEET_WIDTH - small.measureText(sheetLabel)) / 2f, SHEET_HEIGHT - 14f, small)
        }
    }
}
