package com.example.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import java.util.IdentityHashMap
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Keeps the finished parts of a page as small bitmaps. Adding a stroke touches one or two tiles, so writing stays
 * just as smooth on a page with thousands of strokes. Tiles are filled a few milliseconds at a time; until a tile
 * is ready its strokes are drawn directly, so nothing is ever missing on screen.
 *
 * Must be used from one thread.
 */
class InkTileCache(
    private val painter: ElementPainter,
    private val clock: () -> Long = System::nanoTime,
) {
    private class Tile(var bitmap: Bitmap?, var stale: Boolean, var lastUsed: Long)

    private val tiles = HashMap<Long, Tile>()
    private var elements: List<PageElement> = emptyList()
    private var fonts: PageFonts? = null
    private var scale = 0f
    private var frame = 0L
    private val bitmapPaint = Paint()
    private val stretchPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val spare = ArrayDeque<Bitmap>()

    val currentScale: Float get() = scale

    /** Forget every tile, for example after the colours changed or another page was opened. */
    fun clear() {
        tiles.values.forEach { recycleLater(it.bitmap) }
        tiles.clear()
        elements = emptyList()
    }

    fun release() {
        clear()
        spare.forEach { it.recycle() }
        spare.clear()
    }

    /** Tells the cache what the page looks like now. Only tiles under something that changed are redrawn. */
    fun update(next: List<PageElement>, nextFonts: PageFonts) {
        if (fonts != null && fonts != nextFonts) clear()
        fonts = nextFonts
        val previous = elements
        if (next === previous) return
        elements = next

        val before = IdentityHashMap<PageElement, Unit>(previous.size)
        previous.forEach { before[it] = Unit }
        val added = next.filter { before.remove(it) == null }
        for (gone in before.keys) markStale(gone.bounds)
        // The usual case while writing: one new stroke on top of everything else
        val newest = added.singleOrNull()
        if (newest != null && before.isEmpty() && next.last { it.layer == newest.layer } === newest && nothingAbove(newest, next)) {
            stamp(newest)
        } else {
            added.forEach { markStale(it.bounds) }
        }
    }

    private fun nothingAbove(element: PageElement, all: List<PageElement>): Boolean =
        all.none { it.layer > element.layer && RectF.intersects(it.bounds, element.bounds) }

    private fun forEachTile(area: RectF, action: (Tile, Int, Int) -> Unit) {
        if (scale <= 0f || tiles.isEmpty()) return
        val size = TILE / scale
        for (col in floor(area.left / size).toInt()..floor(area.right / size).toInt()) {
            for (row in floor(area.top / size).toInt()..floor(area.bottom / size).toInt()) {
                tiles[key(col, row)]?.let { action(it, col, row) }
            }
        }
    }

    private fun markStale(area: RectF) = forEachTile(area) { tile, _, _ -> tile.stale = true }

    private fun stamp(element: PageElement) = forEachTile(element.bounds) { tile, col, row ->
        if (!tile.stale) {
            val bitmap = tile.bitmap ?: newBitmap().also { tile.bitmap = it }
            withPageTransform(Canvas(bitmap), col, row) { painter.draw(it, element, fonts!!) }
        }
    }

    private inline fun withPageTransform(canvas: Canvas, col: Int, row: Int, draw: (Canvas) -> Unit) {
        canvas.translate(-col * TILE.toFloat(), -row * TILE.toFloat())
        canvas.scale(scale, scale)
        draw(canvas)
    }

    /**
     * Draws the page at rest or while scrolling.
     * @return true when some tiles still have to be filled, so another frame is needed.
     */
    fun draw(canvas: Canvas, width: Int, height: Int, atScale: Float, panX: Float, panY: Float, budgetNanos: Long): Boolean {
        val fonts = fonts ?: return false
        if (atScale != scale) {
            tiles.values.forEach { recycleLater(it.bitmap) }
            tiles.clear()
            scale = atScale
        }
        frame++
        val started = clock()
        var pending = false
        val left = floor(-panX / TILE).toInt()
        val right = floor((width - panX) / TILE).toInt()
        val top = floor(-panY / TILE).toInt()
        val bottom = floor((height - panY) / TILE).toInt()
        val offsetX = Math.round(panX).toFloat()
        val offsetY = Math.round(panY).toFloat()
        for (row in top..bottom) for (col in left..right) {
            val id = key(col, row)
            var tile = tiles[id]
            if ((tile == null || tile.stale) && clock() - started < budgetNanos) tile = fill(col, row, tile, fonts)
            if (tile != null) {
                tile.lastUsed = frame
                if (tile.stale) pending = true
                tile.bitmap?.let { canvas.drawBitmap(it, offsetX + col * TILE, offsetY + row * TILE, bitmapPaint) }
            } else {
                pending = true
                drawDirectly(canvas, col, row, offsetX, offsetY, fonts)
            }
        }
        trim((right - left + 1) * (bottom - top + 1))
        return pending
    }

    /** Draws what is cached, stretched to another zoom level. Used while two fingers are pinching. */
    fun drawStretched(canvas: Canvas, width: Int, height: Int, atScale: Float, panX: Float, panY: Float) {
        val fonts = fonts ?: return
        if (scale <= 0f) return
        val visible = RectF(-panX / atScale, -panY / atScale, (width - panX) / atScale, (height - panY) / atScale)
        val onScreen = elements.count { RectF.intersects(it.bounds, visible) }
        canvas.save()
        canvas.translate(panX, panY)
        canvas.scale(atScale, atScale)
        if (onScreen <= DIRECT_LIMIT) {
            for (element in elements) if (RectF.intersects(element.bounds, visible)) painter.draw(canvas, element, fonts)
        } else {
            canvas.scale(1f / scale, 1f / scale)
            for ((id, tile) in tiles) {
                val bitmap = tile.bitmap ?: continue
                canvas.drawBitmap(bitmap, column(id) * TILE.toFloat(), row(id) * TILE.toFloat(), stretchPaint)
            }
        }
        canvas.restore()
    }

    private fun fill(col: Int, row: Int, old: Tile?, fonts: PageFonts): Tile {
        val size = TILE / scale
        val area = RectF(col * size, row * size, (col + 1) * size, (row + 1) * size)
        val inside = elements.filter { RectF.intersects(it.bounds, area) }
        val tile = old ?: Tile(null, stale = false, lastUsed = frame).also { tiles[key(col, row)] = it }
        tile.stale = false
        if (inside.isEmpty()) {
            recycleLater(tile.bitmap)
            tile.bitmap = null
            return tile
        }
        val bitmap = tile.bitmap?.also { it.eraseColor(0) } ?: newBitmap().also { tile.bitmap = it }
        withPageTransform(Canvas(bitmap), col, row) { canvas -> inside.forEach { painter.draw(canvas, it, fonts) } }
        return tile
    }

    private fun drawDirectly(canvas: Canvas, col: Int, row: Int, offsetX: Float, offsetY: Float, fonts: PageFonts) {
        val size = TILE / scale
        val area = RectF(col * size, row * size, (col + 1) * size, (row + 1) * size)
        val x = offsetX + col * TILE
        val y = offsetY + row * TILE
        canvas.save()
        canvas.clipRect(Rect(x.toInt(), y.toInt(), x.toInt() + TILE, y.toInt() + TILE))
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        for (element in elements) if (RectF.intersects(element.bounds, area)) painter.draw(canvas, element, fonts)
        canvas.restore()
    }

    private fun trim(visible: Int) {
        val limit = visible * 2 + 4
        if (tiles.size <= limit) return
        tiles.entries.sortedBy { it.value.lastUsed }.take(tiles.size - limit).forEach { (id, tile) ->
            recycleLater(tile.bitmap)
            tiles.remove(id)
        }
    }

    private fun newBitmap(): Bitmap =
        spare.removeLastOrNull()?.also { it.eraseColor(0) } ?: Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888)

    private fun recycleLater(bitmap: Bitmap?) {
        // Not recycled at once: the last frame may still be drawing it on the render thread
        if (bitmap != null && spare.size < 8) spare.addLast(bitmap)
    }

    val filledTiles: Int get() = tiles.values.count { !it.stale }

    companion object {
        const val TILE = 512
        private const val DIRECT_LIMIT = 450

        private fun key(col: Int, row: Int): Long = (col.toLong() shl 32) or (row.toLong() and 0xFFFFFFFFL)
        private fun column(key: Long): Int = (key shr 32).toInt()
        private fun row(key: Long): Int = key.toInt()

        /** Tiles needed to cover a screen of this size, wherever it is scrolled to. */
        fun tilesFor(width: Int, height: Int): Int =
            (ceil(width / TILE.toFloat()).toInt() + 1) * (ceil(height / TILE.toFloat()).toInt() + 1)
    }
}
