package com.example.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import com.example.model.NotePageData
import com.example.model.PageSpace
import com.example.model.PaperStyle
import kotlin.math.max
import kotlin.math.min

/** Small pictures of a page for the library, the page list and the AI assistant. */
object PagePreview {

    /** The top of the page the way it looks when opened, on paper of [width] × [height] pixels. */
    fun thumbnail(
        context: Context, page: NotePageData, style: PaperStyle, fonts: PageFonts, palette: InkPalette, width: Int, height: Int,
    ): Bitmap {
        val elements = PageScene(context, fonts).elements(page)
        val content = PageScene.contentBounds(elements) ?: RectF()
        val margin = 10f * PageSpace.REFERENCE_DENSITY
        val left = min(0f, content.left - margin)
        val top = min(0f, content.top - margin)
        // Wide notes are scaled down to fit, but never so far that they turn into dust
        val visibleWidth = (max(content.right + margin, PageSpace.PHONE_PAGE_WIDTH) - left).coerceAtMost(PageSpace.PHONE_PAGE_WIDTH * 2.6f)
        val scale = width / visibleWidth
        val bitmap = Bitmap.createBitmap(max(width, 1), max(height, 1), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(palette.paper)
        PaperPattern(palette).draw(canvas, style, width.toFloat(), height.toFloat(), scale, -left * scale, -top * scale, 0.7f)
        canvas.scale(scale, scale)
        canvas.translate(-left, -top)
        val painter = ElementPainter(context, palette)
        val bottom = top + height / scale
        for (element in elements) if (element.bounds.top < bottom) painter.draw(canvas, element, fonts, forPrint = true)
        return bitmap
    }

    /** Everything on the page, cropped, black on white. Null for a blank page. */
    fun snapshot(context: Context, page: NotePageData, fonts: PageFonts, maxSide: Int = 1400): Bitmap? {
        val elements = PageScene(context, fonts).elements(page)
        val content = PageScene.contentBounds(elements) ?: return null
        content.inset(-30f, -30f)
        val scale = min(1.2f, maxSide / max(content.width(), content.height()))
        val bitmap = Bitmap.createBitmap(max(1, (content.width() * scale).toInt()), max(1, (content.height() * scale).toInt()), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.scale(scale, scale)
        canvas.translate(-content.left, -content.top)
        val painter = ElementPainter(context)
        elements.forEach { painter.draw(canvas, it, fonts, forPrint = true) }
        return bitmap
    }
}
