package com.example.ui.canvas

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.DrawingTool
import com.example.render.InkPalette
import com.example.ui.components.AppIcons
import com.example.ui.components.ColorDot
import com.example.ui.components.DrawnTool
import com.example.ui.components.Motion
import com.example.ui.components.Pointing
import com.example.ui.components.RoundButton
import com.example.ui.components.ToolButton
import com.example.ui.components.ToolDrawing
import com.example.ui.components.paperEdge
import com.example.ui.components.softShadow
import com.example.ui.theme.HighlighterColorSwatches
import com.example.ui.theme.PenColorSwatches
import com.example.ui.viewmodel.CanvasUiState
import kotlin.math.roundToInt

/** The case itself, and how far the tool in use looks out of it. */
val CASE_DEPTH = 60.dp
val TOOL_RISE = 20.dp
private val CORNER = 24.dp
private val LIFT = 18.dp
private val TOOL_WIDTH = 40.dp
private val ANSWER = 46.dp

/** Everything in the case that isn't a tool: the round button and the space at the ends. */
private val FIXED = ANSWER + 26.dp

/**
 * The tools stand in a case with their tips towards the page. The one in use stands taller, and its tip has the
 * colour it writes in.
 *
 * @param room how long the case may be.
 */
@Composable
fun PencilCase(
    state: CanvasUiState, palette: InkPalette, actions: ChromeActions, mathsOpen: Boolean, pointing: Pointing, room: Dp, modifier: Modifier = Modifier,
) {
    val upright = pointing == Pointing.UP || pointing == Pointing.DOWN
    val slot = ((room - FIXED) / 6).coerceIn(38.dp, 52.dp)
    val tight = room < slot * 6 + FIXED
    // Room to spare is for colours, so the ones used most are one tap away
    val dots = ((room - slot * 6 - FIXED - 14.dp) / 46.dp).toInt().coerceAtMost(6).takeIf { it >= 3 && upright } ?: 0

    val tool = state.activeTool
    val pen = if (tool == DrawingTool.CALLIGRAPHY) DrawingTool.CALLIGRAPHY else DrawingTool.PEN
    val tools: @Composable () -> Unit = {
        Standing(
            if (pen == DrawingTool.CALLIGRAPHY) DrawnTool.CALLIGRAPHY else DrawnTool.PEN, if (pen == DrawingTool.CALLIGRAPHY) "Calligraphy pen" else "Pen",
            Color(palette.ink(if (pen == DrawingTool.CALLIGRAPHY) state.pen.calligraphyColor else state.pen.penColor)),
            tool == pen, "tool_pen", pointing, slot,
        ) { actions.tool(pen) }
        Standing(
            DrawnTool.HIGHLIGHTER, "Highlighter", Color(state.pen.highlighterColor).copy(alpha = 1f), tool == DrawingTool.HIGHLIGHTER, "tool_highlighter", pointing, slot,
        ) { actions.tool(DrawingTool.HIGHLIGHTER) }
        Standing(DrawnTool.ERASER, "Eraser", Color.Unspecified, tool == DrawingTool.ERASER, "tool_eraser", pointing, slot) { actions.tool(DrawingTool.ERASER) }
        Standing(DrawnTool.LASSO, "Select", Color.Unspecified, tool == DrawingTool.LASSO, "tool_lasso", pointing, slot) { actions.tool(DrawingTool.LASSO) }
        Lying(pointing, slot) { ToolButton(AppIcons.Text, "Type text", { actions.tool(DrawingTool.TEXT) }, Modifier.testTag("tool_text"), selected = tool == DrawingTool.TEXT, size = slot, iconSize = 25.dp) }
        Lying(pointing, slot) { ToolButton(AppIcons.Calculator, "Maths tools", actions.maths, Modifier.testTag("maths_button"), selected = mathsOpen, size = slot, iconSize = 25.dp) }
        if (dots > 0) {
            val marker = tool == DrawingTool.HIGHLIGHTER
            Lying(pointing, 14.dp) { }
            for (argb in (if (marker) HighlighterColorSwatches else PenColorSwatches).take(dots)) {
                Lying(pointing, 46.dp) {
                    ColorDot(
                        Color(if (marker) argb or 0xFF000000.toInt() else palette.ink(argb)), if (marker) "Highlighter colour" else "Pen colour",
                        selected = argb == state.inkColor, onClick = { actions.color(argb) },
                    )
                }
            }
        }
    }
    // Never scrolls out of sight, however narrow the phone is
    val answer: @Composable () -> Unit = {
        Lying(pointing, ANSWER + 10.dp) { RoundButton(AppIcons.Equals, "Answer this page", actions.solve, Modifier.testTag("solve_page_button"), size = ANSWER, iconSize = 24.dp) }
    }

    val shape = RoundedCornerShape(CORNER)
    Box(if (upright) modifier.height(CASE_DEPTH + TOOL_RISE) else modifier.width(CASE_DEPTH + TOOL_RISE)) {
        // Touches beside the raised tip go to the page: only the case itself takes them
        Surface(
            shape = shape, color = MaterialTheme.colorScheme.surface, border = paperEdge(),
            modifier = Modifier.matchParentSize().then(
                when (pointing) {
                    Pointing.UP -> Modifier.padding(top = TOOL_RISE)
                    Pointing.DOWN -> Modifier.padding(bottom = TOOL_RISE)
                    Pointing.LEFT -> Modifier.padding(start = TOOL_RISE)
                    Pointing.RIGHT -> Modifier.padding(end = TOOL_RISE)
                },
            ).softShadow(shape, 11.dp),
        ) { }
        if (upright) {
            Row(Modifier.insideCase(pointing).fillMaxHeight().padding(horizontal = 8.dp)) {
                if (tight) Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState())) { tools() } else tools()
                answer()
            }
        } else {
            Column(Modifier.insideCase(pointing).fillMaxWidth().padding(vertical = 8.dp)) {
                if (tight) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { tools() } else tools()
                answer()
            }
        }
    }
}

/** Hides the lower ends of the tools behind the rounded edge of the case, but lets the tips look out. */
private fun Modifier.insideCase(pointing: Pointing): Modifier = drawWithCache {
    val round = CornerRadius(CORNER.toPx())
    val none = CornerRadius.Zero
    val area = Rect(0f, 0f, size.width, size.height)
    val outline = Path().apply {
        addRoundRect(
            when (pointing) {
                Pointing.UP -> RoundRect(area, none, none, round, round)
                Pointing.DOWN -> RoundRect(area, round, round, none, none)
                Pointing.LEFT -> RoundRect(area, none, round, round, none)
                Pointing.RIGHT -> RoundRect(area, round, none, none, round)
            },
        )
    }
    onDrawWithContent { clipPath(outline) { this@onDrawWithContent.drawContent() } }
}

/** The part of a slot that lies on the case, without the strip the tips look out of. */
private fun BoxScope.onCase(pointing: Pointing, slot: Dp): Modifier = when (pointing) {
    Pointing.UP -> Modifier.align(Alignment.BottomCenter).size(slot, CASE_DEPTH)
    Pointing.DOWN -> Modifier.align(Alignment.TopCenter).size(slot, CASE_DEPTH)
    Pointing.LEFT -> Modifier.align(Alignment.CenterEnd).size(CASE_DEPTH, slot)
    Pointing.RIGHT -> Modifier.align(Alignment.CenterStart).size(CASE_DEPTH, slot)
}

private fun Modifier.slot(pointing: Pointing, slot: Dp): Modifier =
    if (pointing == Pointing.UP || pointing == Pointing.DOWN) width(slot).fillMaxHeight() else height(slot).fillMaxWidth()

@Composable
private fun Standing(tool: DrawnTool, label: String, ink: Color, active: Boolean, tag: String, pointing: Pointing, slot: Dp, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val out by animateDpAsState(if (active) LIFT else if (pressed) 6.dp else 0.dp, Motion.lively(), label = "tool")
    val upright = pointing == Pointing.UP || pointing == Pointing.DOWN
    Box(Modifier.slot(pointing, slot)) {
        ToolDrawing(
            tool, ink, pointing,
            Modifier.align(Alignment.Center)
                .then(if (upright) Modifier.width(TOOL_WIDTH).fillMaxHeight() else Modifier.height(TOOL_WIDTH).fillMaxWidth())
                .graphicsLayer {
                    // Whole pixels keep the picture sharp
                    val sunk = (LIFT - out).toPx().roundToInt().toFloat()
                    when (pointing) {
                        Pointing.UP -> translationY = sunk
                        Pointing.DOWN -> translationY = -sunk
                        Pointing.LEFT -> translationX = sunk
                        Pointing.RIGHT -> translationX = -sunk
                    }
                },
        )
        Box(
            onCase(pointing, slot)
                .testTag(tag)
                .clickable(source, indication = null, role = Role.Button, onClick = onClick)
                .semantics {
                    contentDescription = label
                    if (active) selected = true
                },
        )
    }
}

@Composable
private fun Lying(pointing: Pointing, length: Dp, content: @Composable () -> Unit) {
    Box(Modifier.slot(pointing, length)) { Box(onCase(pointing, length), contentAlignment = Alignment.Center) { content() } }
}
