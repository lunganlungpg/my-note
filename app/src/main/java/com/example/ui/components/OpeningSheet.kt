package com.example.ui.components

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize

/** Where the sheet of each note lies on the desk, so that it can grow into the page and shrink back to its place. */
@Stable
class SheetPlaces {
    private val places = mutableStateMapOf<String, Rect>()

    operator fun get(noteId: String?): Rect? = noteId?.let { places[it] }

    internal fun put(noteId: String, place: Rect) {
        if (places[noteId] != place) places[noteId] = place
    }

    internal fun forget(noteId: String) {
        places.remove(noteId)
    }
}

/** Marks the picture of a note's first page. */
fun Modifier.sheetOf(noteId: String, places: SheetPlaces): Modifier = composed {
    DisposableEffect(noteId) { onDispose { places.forget(noteId) } }
    onGloballyPositioned { places.put(noteId, Rect(it.positionInRoot(), it.size.toSize())) }
}

private fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t

/** Only the upper part of the page shows in its picture, so the sheet also gets longer while it grows. */
private class SheetShape(private val height: Float, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(0f, 0f, size.width, height, CornerRadius(radius)))
}

/**
 * The page grows out of its sheet on the desk.
 *
 * @param open 0 is the sheet, 1 the whole screen.
 * @param from the place of the sheet; without one the page simply comes up.
 */
fun Modifier.growingSheet(open: () -> Float, from: () -> Rect?): Modifier = graphicsLayer {
    val t = open()
    if (t >= 0.9995f) return@graphicsLayer
    val sheet = from()
    if (sheet == null || sheet.width < 1f || size.width < 1f) {
        alpha = t.coerceIn(0f, 1f)
        translationY = (1f - t) * size.height * 0.06f
        return@graphicsLayer
    }
    val small = sheet.width / size.width
    val scale = lerp(small, 1f, t)
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = scale
    scaleY = scale
    translationX = sheet.left * (1f - t)
    translationY = sheet.top * (1f - t)
    // On the way back the picture on the desk takes over at the very end
    alpha = (t * 9f).coerceIn(0f, 1f)
    clip = true
    shape = SheetShape(lerp(sheet.height / small, size.height, t.coerceIn(0f, 1f)), 8.dp.toPx() / scale * (1f - t).coerceIn(0f, 1f))
}
