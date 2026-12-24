package com.example.ui.canvas

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.DrawingTool
import com.example.render.InkPalette
import com.example.ui.components.Island
import com.example.ui.components.ToolButton
import com.example.ui.components.ToolIcons
import com.example.ui.viewmodel.CanvasUiState

/** How the toolbars are arranged for the space there is. */
enum class ChromeLayout {
    /** Phone held upright: small islands at the top, tools at the bottom within thumb reach. */
    PHONE,

    /** Phone on its side: one column at each edge, so the full height stays free for writing. */
    SIDES,

    /** Tablet: everything in one row at the top. */
    WIDE,
}

class ChromeActions(
    val back: () -> Unit,
    val rename: () -> Unit,
    val pages: () -> Unit,
    val previousPage: () -> Unit,
    val nextPage: () -> Unit,
    val addPage: () -> Unit,
    val undo: () -> Unit,
    val redo: () -> Unit,
    val more: () -> Unit,
    /** Tapping the active tool again opens its options. */
    val tool: (DrawingTool) -> Unit,
    val maths: () -> Unit,
    val solve: () -> Unit,
)

@Composable
fun BoxScope.CanvasChrome(
    layout: ChromeLayout,
    state: CanvasUiState,
    palette: InkPalette,
    actions: ChromeActions,
    toolsOnRight: Boolean,
    mathsOpen: Boolean,
    showTitle: Boolean,
    compact: Boolean,
    /** Smaller on narrow or short screens, so that every tool is in reach. */
    toolSize: Dp,
    showTools: Boolean,
    aside: StepAside,
) {
    when (layout) {
        ChromeLayout.PHONE -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                Island(Modifier.stepsAside("back", aside)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BackButton(actions)
                        if (showTitle) Title(state, actions)
                    }
                }
                Spacer(Modifier.weight(1f))
                Island(Modifier.stepsAside("pages", aside)) { PageControls(state, actions, arrows = !compact) }
                Island(Modifier.stepsAside("undo", aside)) { Row { UndoRedo(state, actions) } }
                Island(Modifier.stepsAside("more", aside)) { MoreButton(actions) }
            }
            if (showTools) Island(Modifier.align(Alignment.BottomCenter).padding(6.dp).stepsAside("tools", aside)) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 2.dp)) { Tools(state, palette, actions, mathsOpen, toolSize) }
            }
        }
        ChromeLayout.SIDES -> {
            val toolSide = if (toolsOnRight) Alignment.CenterEnd else Alignment.CenterStart
            val otherSide = if (toolsOnRight) Alignment.CenterStart else Alignment.CenterEnd
            Island(Modifier.align(toolSide).padding(6.dp).stepsAside("tools", aside)) {
                Column(Modifier.verticalScroll(rememberScrollState())) { Tools(state, palette, actions, mathsOpen, toolSize) }
            }
            Island(Modifier.align(otherSide).padding(6.dp).stepsAside("more", aside)) {
                Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    BackButton(actions)
                    UndoRedo(state, actions)
                    PageControls(state, actions, vertical = true)
                    MoreButton(actions)
                }
            }
        }
        ChromeLayout.WIDE -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Box(Modifier.weight(1f)) {
                    Island(Modifier.stepsAside("back", aside)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BackButton(actions)
                            Title(state, actions)
                        }
                    }
                }
                Island(Modifier.stepsAside("tools", aside)) { Row(Modifier.padding(horizontal = 2.dp)) { Tools(state, palette, actions, mathsOpen, toolSize) } }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Island(Modifier.stepsAside("more", aside)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PageControls(state, actions)
                            UndoRedo(state, actions)
                            MoreButton(actions)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackButton(actions: ChromeActions) =
    ToolButton(Icons.AutoMirrored.Filled.ArrowBack, "All notes", actions.back, Modifier.testTag("open_library_button"))

@Composable
private fun Title(state: CanvasUiState, actions: ChromeActions) {
    Text(
        state.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = "Rename", role = Role.Button, onClick = actions.rename)
            .padding(start = 4.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)
            .widthIn(max = 190.dp)
            .testTag("note_title"),
    )
}

@Composable
private fun MoreButton(actions: ChromeActions) =
    ToolButton(Icons.Filled.MoreVert, "More", actions.more, Modifier.testTag("more_button"))

@Composable
private fun UndoRedo(state: CanvasUiState, actions: ChromeActions) {
    ToolButton(Icons.AutoMirrored.Filled.Undo, "Undo", actions.undo, Modifier.testTag("undo_button"), enabled = state.canUndo)
    ToolButton(Icons.AutoMirrored.Filled.Redo, "Redo", actions.redo, Modifier.testTag("redo_button"), enabled = state.canRedo)
}

/** ‹ 2/5 › with a plus instead of the last arrow, so a new page is always one tap away. */
@Composable
private fun PageControls(state: CanvasUiState, actions: ChromeActions, vertical: Boolean = false, arrows: Boolean = true) {
    val index = state.currentPageIndex
    val count = state.pages.size.coerceAtLeast(1)
    val isLast = index >= count - 1
    val parts: @Composable () -> Unit = {
        if (count > 1 && arrows) {
            ToolButton(
                if (vertical) Icons.Filled.KeyboardArrowUp else Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous page", actions.previousPage,
                Modifier.testTag("previous_page_button"), enabled = index > 0, size = 40.dp,
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .heightIn(min = if (vertical) 34.dp else 48.dp)
                .widthIn(min = 38.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = actions.pages)
                .semantics { contentDescription = "Page ${index + 1} of $count. Show all pages" }
                .testTag("pages_button"),
        ) {
            Text("${index + 1}/$count", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 6.dp))
        }
        if (!arrows) {
            Spacer(Modifier)
        } else if (isLast) {
            ToolButton(Icons.Filled.Add, "Add a page", actions.addPage, Modifier.testTag("add_page_button"), size = 40.dp)
        } else {
            ToolButton(
                if (vertical) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next page", actions.nextPage,
                Modifier.testTag("next_page_button"), size = 40.dp,
            )
        }
    }
    if (vertical) Column(horizontalAlignment = Alignment.CenterHorizontally) { parts() } else Row(verticalAlignment = Alignment.CenterVertically) { parts() }
}

@Composable
private fun Tools(state: CanvasUiState, palette: InkPalette, actions: ChromeActions, mathsOpen: Boolean, size: Dp) {
    val tool = state.activeTool
    val pen = if (tool == DrawingTool.CALLIGRAPHY) DrawingTool.CALLIGRAPHY else DrawingTool.PEN
    ToolButton(
        if (pen == DrawingTool.CALLIGRAPHY) ToolIcons.Calligraphy else ToolIcons.Pen, if (pen == DrawingTool.CALLIGRAPHY) "Calligraphy pen" else "Pen",
        { actions.tool(pen) }, Modifier.testTag("tool_pen"), size = size, selected = tool == pen,
        marker = Color(palette.ink(if (pen == DrawingTool.CALLIGRAPHY) state.pen.calligraphyColor else state.pen.penColor)),
    )
    ToolButton(
        ToolIcons.Highlighter, "Highlighter", { actions.tool(DrawingTool.HIGHLIGHTER) }, Modifier.testTag("tool_highlighter"), size = size,
        selected = tool == DrawingTool.HIGHLIGHTER, marker = Color(state.pen.highlighterColor).copy(alpha = 0.95f),
    )
    ToolButton(ToolIcons.Eraser, "Eraser", { actions.tool(DrawingTool.ERASER) }, Modifier.testTag("tool_eraser"), size = size, selected = tool == DrawingTool.ERASER)
    ToolButton(ToolIcons.Lasso, "Select", { actions.tool(DrawingTool.LASSO) }, Modifier.testTag("tool_lasso"), size = size, selected = tool == DrawingTool.LASSO)
    ToolButton(ToolIcons.Text, "Type text", { actions.tool(DrawingTool.TEXT) }, Modifier.testTag("tool_text"), size = size, selected = tool == DrawingTool.TEXT)
    ToolButton(ToolIcons.Maths, "Maths tools", actions.maths, Modifier.testTag("maths_button"), size = size, selected = mathsOpen)
    ToolButton(
        ToolIcons.Solve, "Solve this page", actions.solve, Modifier.testTag("solve_page_button"), size = size,
        tint = MaterialTheme.colorScheme.primary,
    )
}
