package com.example.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.toPath

/** Tools drawn as things from a pencil case. */
enum class DrawnTool { PEN, CALLIGRAPHY, HIGHLIGHTER, ERASER, LASSO }

/** Which way the tip of a tool points: always towards the page. */
enum class Pointing { UP, DOWN, LEFT, RIGHT }

/**
 * A plain white tool standing in its case. Only the tip and one thin ring show the [ink].
 *
 * It is drawn on a strip 40 units wide with the tip near the end, as long as the space it gets.
 */
@Composable
fun ToolDrawing(tool: DrawnTool, ink: Color, pointing: Pointing, modifier: Modifier = Modifier) {
    Spacer(
        modifier.drawWithCache {
            val upright = pointing == Pointing.UP || pointing == Pointing.DOWN
            val across = if (upright) size.width else size.height
            val along = if (upright) size.height else size.width
            val unit = across / WIDTH
            val art = ToolArt(tool, ink)
            if (com.example.Probe.without("art")) return@drawWithCache onDrawBehind { }
            if (com.example.Probe.without("live")) {
                val image = androidx.compose.ui.graphics.ImageBitmap(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))
                androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(image), size) {
                    withTransform({
                        translate(size.width / 2, size.height / 2)
                        rotate(when (pointing) { Pointing.UP -> 0f; Pointing.RIGHT -> 90f; Pointing.DOWN -> 180f; Pointing.LEFT -> 270f }, pivot = Offset.Zero)
                        translate(-across / 2, -along / 2)
                        scale(unit, unit, pivot = Offset.Zero)
                    }) { with(art) { draw(length = along / unit) } }
                }
                return@drawWithCache onDrawBehind { drawImage(image) }
            }
            onDrawBehind {
                withTransform({
                    // Drawn pointing up, then turned around the middle of the strip
                    translate(size.width / 2, size.height / 2)
                    rotate(when (pointing) { Pointing.UP -> 0f; Pointing.RIGHT -> 90f; Pointing.DOWN -> 180f; Pointing.LEFT -> 270f }, pivot = Offset.Zero)
                    translate(-across / 2, -along / 2)
                    scale(unit, unit, pivot = Offset.Zero)
                }) { with(art) { draw(length = along / unit) } }
            }
        },
    )
}

private const val WIDTH = 40f

private fun path(data: String): Path = addPathNodes(data).toPath()

private val EDGE = Color(0xFFB9BEC9)
private val STONE = Color(0xFF5C6270)

/** Light falls on the tools from the left. */
private fun body(left: Float, right: Float) = Brush.horizontalGradient(
    0f to Color(0xFFDFE2E8), 0.3f to Color.White, 0.6f to Color(0xFFFAFBFC), 1f to Color(0xFFC9CDD6), startX = left, endX = right,
)

private fun shade(left: Float, right: Float, strength: Float) = Brush.horizontalGradient(
    0f to Color.Black.copy(alpha = 0.18f * strength), 0.32f to Color.White.copy(alpha = 0.25f * strength), 0.62f to Color.Transparent,
    1f to Color.Black.copy(alpha = 0.2f * strength), startX = left, endX = right,
)

private class ToolArt(private val tool: DrawnTool, private val ink: Color) {
    private class Piece(val path: Path, val brush: Brush, val outlined: Boolean = false)

    private val pieces: List<Piece> = when (tool) {
        DrawnTool.PEN -> {
            val tip = path("M16.4 17.6 L17.6 12 Q18 9.6 18.8 6 Q20 2 21.2 6 Q22 9.6 22.4 12 L23.6 17.6 Z")
            listOf(
                Piece(path("M12 38 L17.6 12 Q18 9.6 20 9.6 Q22 9.6 22.4 12 L28 38 Z"), body(12f, 28f), outlined = true),
                Piece(tip, plain()), Piece(tip, shade(16f, 24f, 0.6f)),
            )
        }
        DrawnTool.CALLIGRAPHY -> {
            val nib = path("M20 2.5 L25.6 19 Q26 21 24.6 24 L23.4 27 H16.6 L15.4 24 Q14 21 14.4 19 Z")
            listOf(
                Piece(nib, plain()), Piece(nib, shade(14f, 26f, 0.8f)),
                Piece(path("M12 38 L15.6 27 H24.4 L28 38 Z"), body(12f, 28f), outlined = true),
            )
        }
        DrawnTool.HIGHLIGHTER -> {
            val tip = path("M15 20 V13 L25 7 V20 Z")
            listOf(
                Piece(tip, plain()), Piece(tip, shade(15f, 25f, 0.4f)),
                Piece(path("M9.5 38 L13 22 Q13.4 20 15.4 20 H24.6 Q26.6 20 27 22 L30.5 38 Z"), body(9.5f, 30.5f), outlined = true),
            )
        }
        DrawnTool.ERASER -> {
            val rubber = path("M9 34 V21 Q9 13 17 13 H23 Q31 13 31 21 V34 Z")
            listOf(Piece(rubber, Brush.horizontalGradient(listOf(Color(0xFFF3C6C4), Color(0xFFF3C6C4)))), Piece(rubber, shade(9f, 31f, 0.5f)))
        }
        DrawnTool.LASSO -> listOf(Piece(path("M12 38 L17 25 H23 L28 38 Z"), body(12f, 28f), outlined = true))
    }

    private fun plain() = Brush.horizontalGradient(listOf(ink, ink))

    fun DrawScope.draw(length: Float) {
        // The barrel runs on out of sight, into the case
        when (tool) {
            DrawnTool.HIGHLIGHTER -> barrel(9.5f, 30.5f, 38f, length)
            DrawnTool.ERASER -> barrel(8.5f, 31.5f, 33f, length)
            else -> barrel(12f, 28f, 38f, length)
        }
        for (piece in pieces) {
            drawPath(piece.path, piece.brush)
            if (piece.outlined) drawPath(piece.path, EDGE, style = Stroke(0.7f))
        }
        when (tool) {
            DrawnTool.PEN, DrawnTool.CALLIGRAPHY -> ring(12f, 28f)
            DrawnTool.HIGHLIGHTER -> ring(9.5f, 30.5f)
            DrawnTool.ERASER -> Unit
            DrawnTool.LASSO -> {
                val rope = Stroke(2f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 3.4f)))
                drawOval(STONE, topLeft = Offset(10f, 7f), size = Size(20f, 14f), style = rope)
                drawLine(STONE, Offset(20f, 21f), Offset(20f, 25f), 2f, StrokeCap.Round)
            }
        }
        if (tool == DrawnTool.CALLIGRAPHY) drawLine(Color.White.copy(alpha = 0.7f), Offset(20f, 9f), Offset(20f, 19f), 0.9f)
    }

    private fun DrawScope.barrel(left: Float, right: Float, top: Float, bottom: Float) {
        val at = Offset(left, top)
        val area = Size(right - left, (bottom - top).coerceAtLeast(0f))
        drawRect(body(left, right), at, area)
        drawRect(EDGE, at, area, style = Stroke(0.7f))
    }

    private fun DrawScope.ring(left: Float, right: Float) =
        drawRect(ink, Offset(left, 50f), Size(right - left, 3.4f), alpha = ink.alpha.coerceAtLeast(0.9f))
}
