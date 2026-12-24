package com.example.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.example.ai.NoteLength
import com.example.model.CustomHandwritingFont
import com.example.model.MathRegion
import com.example.model.PageSpace
import com.example.model.PaperStyle
import com.example.model.SolveState
import com.example.render.InkPalette
import com.example.render.PageFonts
import com.example.ui.components.AppButton
import com.example.ui.components.AppField
import com.example.ui.components.AppIcons
import com.example.ui.components.AppMenu
import com.example.ui.components.AppMenuItem
import com.example.ui.components.AppSlider
import com.example.ui.components.ButtonLook
import com.example.ui.components.ColorDot
import com.example.ui.components.Island
import com.example.ui.components.MenuRow
import com.example.ui.components.PanelHeader
import com.example.ui.components.PaperChoice
import com.example.ui.components.SteadyText
import com.example.ui.components.ToolButton
import com.example.ui.components.isCramped
import com.example.ui.components.pressable
import com.example.ui.theme.PenColorSwatches
import com.example.ui.viewmodel.CanvasUiState
import com.example.ui.viewmodel.TextDraft

class MoreActions(
    val setPaper: (PaperStyle) -> Unit,
    val zoomIn: () -> Unit,
    val zoomOut: () -> Unit,
    val resetZoom: () -> Unit,
    val rename: () -> Unit,
    val paste: () -> Unit,
    val exportPdf: () -> Unit,
    val plot: () -> Unit,
    val hideTools: () -> Unit,
    val aiStudio: () -> Unit,
    val calendar: () -> Unit,
    val settings: () -> Unit,
)

@Composable
fun ColumnScope.MoreMenu(state: CanvasUiState, zoom: Float, actions: MoreActions) {
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 10.dp)) {
        PaperChoice(state.paperStyle, actions.setPaper, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)) {
            Text("Zoom", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            ToolButton(AppIcons.Minus, "Zoom out", actions.zoomOut, iconSize = 20.dp)
            AppButton("${(zoom * 100).toInt()}%", actions.resetZoom, small = true)
            ToolButton(AppIcons.Plus, "Zoom in", actions.zoomIn, iconSize = 20.dp)
        }
        HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), thickness = 0.8.dp, color = MaterialTheme.colorScheme.outlineVariant)
        MenuRow(AppIcons.Pdf, "Save or share as PDF", actions.exportPdf, Modifier.testTag("export_pdf_button"), inset = 20.dp)
        MenuRow(AppIcons.Graph, "Draw a graph of this page", actions.plot, Modifier.testTag("plot_page_button"), inset = 20.dp)
        MenuRow(AppIcons.Assistant, "Ask the assistant", actions.aiStudio, Modifier.testTag("open_ai_studio_button"), inset = 20.dp)
        MenuRow(AppIcons.Calendar, "Daily notes", actions.calendar, Modifier.testTag("open_calendar_button"), inset = 20.dp)
        MenuRow(AppIcons.Rename, "Rename note", actions.rename, detail = state.title, inset = 20.dp)
        if (state.hasClipboard) MenuRow(AppIcons.Paste, "Paste", actions.paste, inset = 20.dp)
        MenuRow(AppIcons.HideTools, "Hide all tools", actions.hideTools, Modifier.testTag("hide_tools_button"), detail = "Only the page. One small button brings them back.", inset = 20.dp)
        MenuRow(AppIcons.Settings, "Settings", actions.settings, Modifier.testTag("open_settings_button"), inset = 20.dp)
    }
}

/** Every page of the note as a small sheet. */
@Composable
fun ColumnScope.PagesGrid(
    state: CanvasUiState,
    fonts: PageFonts,
    palette: InkPalette,
    onOpen: (Int) -> Unit,
    onAdd: () -> Unit,
    onDuplicate: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onDelete: (Int) -> Unit,
) {
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = state.currentPageIndex.coerceAtLeast(0))
    val sheet = RoundedCornerShape(8.dp)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(100.dp),
        state = grid,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.weight(1f, fill = false).testTag("pages_grid"),
    ) {
        itemsIndexed(state.pages, key = { _, page -> page.id }) { index, page ->
            val current = index == state.currentPageIndex
            val source = remember { MutableInteractionSource() }
            Column(Modifier.animateItem()) {
                PageThumbnail(
                    page, state.paperStyle, fonts, palette,
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.74f)
                        .pressable(source, 0.96f)
                        .clip(sheet)
                        .border(
                            if (current) 2.2.dp else 0.8.dp,
                            if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), sheet,
                        )
                        .clickable(source, indication = null, onClickLabel = "Open page ${index + 1}") { onOpen(index) }
                        .semantics { contentDescription = "Page ${index + 1}" }
                        .testTag("page_thumbnail_$index"),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${index + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f).padding(start = 3.dp),
                        color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PageMenu(index, state.pages.size, onDuplicate, onMove, onDelete)
                }
            }
        }
        item(key = "add") {
            val source = remember { MutableInteractionSource() }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                modifier = Modifier.fillMaxWidth().aspectRatio(0.74f).testTag("pages_add").pressable(source, 0.96f)
                    .clip(sheet).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(source, indication = null, role = Role.Button, onClick = onAdd),
            ) {
                Icon(AppIcons.Plus, contentDescription = null, modifier = Modifier.size(22.dp))
                SteadyText { Text("New page", style = MaterialTheme.typography.labelLarge) }
            }
        }
    }
}

@Composable
private fun PageMenu(index: Int, count: Int, onDuplicate: (Int) -> Unit, onMove: (Int, Int) -> Unit, onDelete: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToolButton(AppIcons.More, "Options for page ${index + 1}", { open = true }, Modifier.testTag("page_menu_$index"), size = 40.dp, iconSize = 21.dp)
        AppMenu(open, { open = false }) {
            @Composable
            fun entry(text: String, icon: ImageVector, danger: Boolean = false, action: () -> Unit) = AppMenuItem(text, { open = false; action() }, icon = icon, danger = danger)
            entry("Duplicate", AppIcons.Duplicate) { onDuplicate(index) }
            if (index > 0) entry("Move earlier", AppIcons.Back) { onMove(index, index - 1) }
            if (index < count - 1) entry("Move later", AppIcons.Forward) { onMove(index, index + 1) }
            entry(if (count == 1) "Clear" else "Delete", AppIcons.Delete, danger = true) { onDelete(index) }
        }
    }
}

class SelectionActions(
    val delete: () -> Unit,
    val copy: () -> Unit,
    val duplicate: () -> Unit,
    val solve: () -> Unit,
    val toText: () -> Unit,
    val plot: () -> Unit,
    val recolor: (Int) -> Unit,
    val clear: () -> Unit,
)

/** What can be done with the selection. Every picture has its word, so nobody has to guess. */
@Composable
fun SelectionBar(actions: SelectionActions, palette: InkPalette, modifier: Modifier = Modifier) {
    var colors by remember { mutableStateOf(false) }
    Island(modifier.testTag("selection_bar"), RoundedCornerShape(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // What is needed most comes first: a narrow phone cuts the end off until the row is moved
            Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (colors) {
                    PenColorSwatches.forEach { c -> ColorDot(Color(palette.ink(c)), "Use this colour", false, { actions.recolor(c); colors = false }) }
                } else {
                    Labelled(AppIcons.Equals, "Answer", actions.solve)
                    Labelled(AppIcons.Copy, "Copy", actions.copy)
                    Labelled(AppIcons.Duplicate, "Duplicate", actions.duplicate, Modifier.testTag("selection_duplicate"))
                    Labelled(AppIcons.Palette, "Colour", { colors = true })
                    Labelled(AppIcons.Delete, "Delete", actions.delete, Modifier.testTag("selection_delete"), MaterialTheme.colorScheme.error)
                    Labelled(AppIcons.Text, "To text", actions.toText)
                    Labelled(AppIcons.Graph, "Graph", actions.plot)
                }
            }
            ToolButton(AppIcons.Close, if (colors) "Back" else "Done", { if (colors) colors = false else actions.clear() }, Modifier.testTag("selection_done"), size = 46.dp, iconSize = 20.dp)
        }
    }
}

@Composable
private fun Labelled(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurface) {
    val source = remember { MutableInteractionSource() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        modifier = modifier
            .defaultMinSize(minWidth = 50.dp, minHeight = 56.dp)
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .pressable(source, 0.9f)
            .padding(horizontal = 5.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

class AnswerActions(
    val close: () -> Unit,
    val retry: () -> Unit,
    val edit: (String) -> Unit,
    val copy: (String) -> Unit,
    val rewrite: (NoteLength) -> Unit,
    val delete: () -> Unit,
)

/** Details of one answer: what was read, whether the phone agrees, and what to do if it is wrong or too long. */
@Composable
fun AnswerCard(region: MathRegion, actions: AnswerActions, modifier: Modifier = Modifier) {
    var editing by remember(region.id) { mutableStateOf(false) }
    val note = region.note
    val text = note?.text ?: if (region.isMatrix) region.matrixRows.joinToString("\n") { it.joinToString("   ") } else region.answerText.orEmpty()
    var draft by remember(region.id, text) { mutableStateOf(text) }
    val failed = region.state == SolveState.ERROR
    Island(modifier.widthIn(max = 460.dp).testTag("answer_card"), RoundedCornerShape(26.dp)) {
        Column(Modifier.padding(bottom = 14.dp)) {
            PanelHeader(if (failed) "No answer yet" else if (note != null) region.expression ?: "Explanation" else "Answer", actions.close)
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (editing) {
                    AppField(
                        draft, { draft = it }, Modifier.fillMaxWidth().testTag("answer_edit_field"), maxLines = if (note != null) 8 else 1,
                        keyboardOptions = KeyboardOptions(imeAction = if (note != null) ImeAction.Default else ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { actions.edit(draft) }),
                    )
                } else if (failed) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(AppIcons.Problem, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(23.dp))
                        Text(region.errorMessage ?: "Something went wrong.", style = MaterialTheme.typography.bodyLarge)
                    }
                } else if (note == null) {
                    Text(text, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                }
                if (note == null) region.expression?.let {
                    Text("Read as  $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (region.checkedOnDevice) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(AppIcons.Done, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                        Text("Checked on this phone", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                    }
                }
                region.solvedByProvider?.let {
                    Text(
                        if (note != null && it != "You") "Written by $it. AI can make mistakes, so check what matters." else "By $it",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (editing) {
                    AppButton("Save", { actions.edit(draft) }, look = ButtonLook.MAIN, small = true)
                    AppButton("Cancel", { editing = false }, small = true)
                } else {
                    if (note != null) {
                        AppButton("Shorter", { actions.rewrite(NoteLength.SHORT) }, Modifier.testTag("note_shorter"), icon = AppIcons.Shorter, small = true)
                        AppButton("More detail", { actions.rewrite(NoteLength.LONG) }, Modifier.testTag("note_longer"), icon = AppIcons.Longer, small = true)
                    }
                    AppButton("Try again", actions.retry, Modifier.testTag("answer_retry"), icon = AppIcons.Again, small = true)
                    if (!failed) AppButton("Copy", { actions.copy(text) }, icon = AppIcons.Copy, small = true)
                    AppButton(if (failed) "Type it" else "Edit", { editing = true }, Modifier.testTag("answer_edit"), icon = AppIcons.Edit, small = true)
                    AppButton("Remove", actions.delete, Modifier.testTag("answer_remove"), ButtonLook.DANGER, small = true)
                }
            }
        }
    }
}

/** Typing or changing text on the page. */
@Composable
fun ColumnScope.TextEditor(
    draft: TextDraft,
    fonts: List<CustomHandwritingFont>,
    palette: InkPalette,
    onSave: (TextDraft) -> Unit,
    onDelete: (() -> Unit)?,
    onClose: () -> Unit,
) {
    // The button is at the top, where no keyboard and no large text can push it out of sight. When the keyboard leaves
    // room for one line only, everything goes beside the field. The field keeps its place in both layouts, or it would
    // lose the cursor and close the keyboard again.
    val cramped = isCramped()
    var current by remember(draft.itemId, draft.x, draft.y) { mutableStateOf(draft) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val save: @Composable (Boolean) -> Unit = { small ->
        AppButton(if (draft.itemId == null) "Put on page" else "Save", { onSave(current) }, Modifier.testTag("text_save"), ButtonLook.MAIN, small = small)
    }
    if (!cramped) {
        PanelHeader(if (draft.itemId == null) "New text" else "Text", onClose) {
            if (onDelete != null) ToolButton(AppIcons.Delete, "Delete", onDelete, Modifier.testTag("text_delete"))
            save(true)
        }
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = if (cramped) 10.dp else 2.dp, bottom = if (cramped) 10.dp else 18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppField(
                current.text, { current = current.copy(text = it) }, Modifier.weight(1f).focusRequester(focus).testTag("text_field"),
                hint = "Type here", minLines = if (cramped) 1 else 2, maxLines = if (cramped) 2 else 6,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            if (cramped) {
                save(false)
                ToolButton(AppIcons.Close, "Close", onClose)
            }
        }
        FontRow(current.fontId, fonts, { current = current.copy(fontId = it) })
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Size", style = MaterialTheme.typography.titleMedium)
            AppSlider(
                current.fontSize / PageSpace.REFERENCE_DENSITY, { current = current.copy(fontSize = it * PageSpace.REFERENCE_DENSITY) },
                10f..72f, "Text size", Modifier.weight(1f),
            )
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            PenColorSwatches.forEach { c -> ColorDot(Color(palette.ink(c)), "Text colour", c == current.colorArgb, { current = current.copy(colorArgb = c) }) }
        }
    }
}
