package com.example.ui.canvas

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.DrawingTool
import com.example.render.InkPalette
import com.example.ui.components.AppIcons
import com.example.ui.components.Island
import com.example.ui.components.Pointing
import com.example.ui.components.SteadyText
import com.example.ui.components.ToolButton
import com.example.ui.components.pressable
import com.example.ui.viewmodel.CanvasUiState

/** How the toolbars are arranged for the space there is. */
enum class ChromeLayout {
    /** Phone held upright: a slim bar at the top, the pencil case at the bottom within thumb reach. */
    PHONE,

    /** Phone on its side: one column at each edge, so the full height stays free for writing. */
    SIDES,

    /** Tablet: everything in one row at the top, away from the writing hand. */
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
    val color: (Int) -> Unit,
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
    /** Room for the pencil case along its length. */
    caseRoom: Dp,
    showTools: Boolean,
    aside: StepAside,
) {
    SteadyText { Bars(layout, state, palette, actions, toolsOnRight, mathsOpen, showTitle, compact, caseRoom, showTools, aside) }
}

@Composable
private fun BoxScope.Bars(
    layout: ChromeLayout, state: CanvasUiState, palette: InkPalette, actions: ChromeActions, toolsOnRight: Boolean, mathsOpen: Boolean,
    showTitle: Boolean, compact: Boolean, caseRoom: Dp, showTools: Boolean, aside: StepAside,
) {
    val case: @Composable (Pointing, Modifier) -> Unit = { pointing, modifier -> PencilCase(state, palette, actions, mathsOpen, pointing, caseRoom, modifier.stepsAside("tools", aside)) }
    when (layout) {
        ChromeLayout.PHONE -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Box(Modifier.weight(1f)) { BackAndTitle(state, actions, showTitle, Modifier.stepsAside("back", aside)) }
                Island(Modifier.stepsAside("more", aside)) {
                    Row(Modifier.padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        UndoRedo(state, actions)
                        PageControls(state, actions, arrows = !compact, tight = true)
                        MoreButton(actions)
                    }
                }
            }
            if (showTools) case(Pointing.UP, Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
        }
        ChromeLayout.SIDES -> {
            case(if (toolsOnRight) Pointing.LEFT else Pointing.RIGHT, Modifier.align(if (toolsOnRight) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 6.dp))
            Island(Modifier.align(if (toolsOnRight) Alignment.CenterStart else Alignment.CenterEnd).padding(6.dp).stepsAside("more", aside)) {
                Column(Modifier.padding(vertical = 3.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    BackButton(actions)
                    UndoRedo(state, actions)
                    PageControls(state, actions, vertical = true)
                    MoreButton(actions)
                }
            }
        }
        ChromeLayout.WIDE -> {
            case(Pointing.DOWN, Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
            Row(
                verticalAlignment = Alignment.Top,
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                BackAndTitle(state, actions, showTitle, Modifier.stepsAside("back", aside))
                Spacer(Modifier.weight(1f))
                Island(Modifier.stepsAside("more", aside)) {
                    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        UndoRedo(state, actions)
                        PageControls(state, actions)
                        MoreButton(actions)
                    }
                }
            }
        }
    }
}

@Composable
private fun BackAndTitle(state: CanvasUiState, actions: ChromeActions, showTitle: Boolean, modifier: Modifier) {
    Island(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton(actions)
            if (showTitle) {
                val source = remember { MutableInteractionSource() }
                Text(
                    state.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clickable(source, indication = null, onClickLabel = "Rename", role = Role.Button, onClick = actions.rename)
                        .pressable(source, 0.97f)
                        .padding(end = 18.dp, top = 12.dp, bottom = 12.dp)
                        .widthIn(max = 210.dp)
                        .testTag("note_title"),
                )
            }
        }
    }
}

@Composable
private fun BackButton(actions: ChromeActions) =
    ToolButton(AppIcons.CaretLeft, "All notes", actions.back, Modifier.testTag("open_library_button"), size = 46.dp, iconSize = 20.dp)

@Composable
private fun MoreButton(actions: ChromeActions) =
    ToolButton(AppIcons.More, "More", actions.more, Modifier.testTag("more_button"), size = 42.dp)

@Composable
private fun UndoRedo(state: CanvasUiState, actions: ChromeActions) {
    ToolButton(AppIcons.Undo, "Undo", actions.undo, Modifier.testTag("undo_button"), enabled = state.canUndo, size = 42.dp, iconSize = 23.dp)
    ToolButton(AppIcons.Redo, "Redo", actions.redo, Modifier.testTag("redo_button"), enabled = state.canRedo, size = 42.dp, iconSize = 23.dp)
}

/**
 * ‹ 2/5 › with a plus instead of the last arrow, so a new page is always one tap away.
 *
 * @param tight leaves the first arrow out on the first page, to have more room for the title.
 */
@Composable
private fun PageControls(state: CanvasUiState, actions: ChromeActions, vertical: Boolean = false, arrows: Boolean = true, tight: Boolean = false) {
    val index = state.currentPageIndex
    val count = state.pages.size.coerceAtLeast(1)
    val isLast = index >= count - 1
    val parts: @Composable () -> Unit = {
        if (count > 1 && arrows && (index > 0 || !tight)) {
            ToolButton(
                if (vertical) AppIcons.CaretUp else AppIcons.CaretLeft, "Previous page", actions.previousPage,
                Modifier.testTag("previous_page_button"), enabled = index > 0, size = 38.dp, iconSize = 16.dp,
            )
        }
        val source = remember { MutableInteractionSource() }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .heightIn(min = if (vertical) 34.dp else 46.dp)
                .widthIn(min = 38.dp)
                .clickable(source, indication = null, role = Role.Button, onClick = actions.pages)
                .semantics { contentDescription = "Page ${index + 1} of $count. Show all pages" }
                .testTag("pages_button"),
        ) {
            Text(
                "${index + 1}/$count", style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 1,
                modifier = Modifier.pressable(source, 0.9f).padding(horizontal = 4.dp),
            )
        }
        if (!arrows) {
            Spacer(Modifier)
        } else if (isLast) {
            ToolButton(AppIcons.Plus, "Add a page", actions.addPage, Modifier.testTag("add_page_button"), size = 38.dp, iconSize = 18.dp)
        } else {
            ToolButton(
                if (vertical) AppIcons.CaretDown else AppIcons.CaretRight, "Next page", actions.nextPage,
                Modifier.testTag("next_page_button"), size = 38.dp, iconSize = 16.dp,
            )
        }
    }
    if (vertical) Column(horizontalAlignment = Alignment.CenterHorizontally) { parts() } else Row(verticalAlignment = Alignment.CenterVertically) { parts() }
}
