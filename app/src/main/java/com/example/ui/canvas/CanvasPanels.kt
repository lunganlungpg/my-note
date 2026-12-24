package com.example.ui.canvas

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.example.model.CustomHandwritingFont
import com.example.model.MathRegion
import com.example.model.PageSpace
import com.example.model.PaperStyle
import com.example.model.SolveState
import com.example.render.InkPalette
import com.example.render.PageFonts
import com.example.ui.components.ChoiceRow
import com.example.ui.components.ColorDot
import com.example.ui.components.Island
import com.example.ui.components.MenuRow
import com.example.ui.components.PanelHeader
import com.example.ui.components.ToolButton
import com.example.ui.components.ToolIcons
import com.example.ui.components.isCramped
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
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp).padding(bottom = 14.dp)) {
        ChoiceRow(PaperStyle.entries, state.paperStyle, { it.label }, actions.setPaper, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), tag = { "paper_${it.name}" })
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
            Text("Zoom", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            ToolButton(Icons.Filled.Remove, "Zoom out", actions.zoomOut)
            TextButton(actions.resetZoom) { Text("${(zoom * 100).toInt()}%") }
            ToolButton(Icons.Filled.Add, "Zoom in", actions.zoomIn)
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
        MenuRow(Icons.Filled.PictureAsPdf, "Save or share as PDF", actions.exportPdf, Modifier.testTag("export_pdf_button"))
        MenuRow(Icons.AutoMirrored.Filled.ShowChart, "Draw a graph of this page", actions.plot, Modifier.testTag("plot_page_button"))
        MenuRow(Icons.Filled.AutoAwesome, "Ask the AI assistant", actions.aiStudio, Modifier.testTag("open_ai_studio_button"))
        MenuRow(Icons.Filled.CalendarMonth, "Daily notes", actions.calendar, Modifier.testTag("open_calendar_button"))
        MenuRow(Icons.Filled.DriveFileRenameOutline, "Rename note", actions.rename, detail = state.title)
        if (state.hasClipboard) MenuRow(Icons.Filled.ContentPaste, "Paste", actions.paste)
        MenuRow(ToolIcons.HideTools, "Hide all tools", actions.hideTools, Modifier.testTag("hide_tools_button"), detail = "Only the page. One small button brings them back.")
        MenuRow(Icons.Filled.Settings, "Settings", actions.settings, Modifier.testTag("open_settings_button"))
    }
}

/** Every page of the note as a picture. */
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
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        state = grid,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.weight(1f, fill = false).testTag("pages_grid"),
    ) {
        itemsIndexed(state.pages, key = { _, page -> page.id }) { index, page ->
            val current = index == state.currentPageIndex
            Column(Modifier.animateItem()) {
                PageThumbnail(
                    page, state.paperStyle, fonts, palette,
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.72f)
                        .clip(RoundedCornerShape(12.dp))
                        .border(
                            if (current) 2.5.dp else 1.dp,
                            if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp),
                        )
                        .clickable(onClickLabel = "Open page ${index + 1}") { onOpen(index) }
                        .semantics { contentDescription = "Page ${index + 1}" }
                        .testTag("page_thumbnail_$index"),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
                    PageMenu(index, state.pages.size, onDuplicate, onMove, onDelete)
                }
            }
        }
        item(key = "add") {
            Surface(
                onClick = onAdd,
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().aspectRatio(0.72f).testTag("pages_add"),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text("New page", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun PageMenu(index: Int, count: Int, onDuplicate: (Int) -> Unit, onMove: (Int, Int) -> Unit, onDelete: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToolButton(Icons.Filled.MoreVert, "Options for page ${index + 1}", { open = true }, Modifier.testTag("page_menu_$index"), size = 40.dp)
        DropdownMenu(open, { open = false }) {
            @Composable
            fun entry(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, action: () -> Unit) =
                DropdownMenuItem({ Text(text) }, { open = false; action() }, leadingIcon = { Icon(icon, contentDescription = null) })
            entry("Duplicate", Icons.Filled.LibraryAdd) { onDuplicate(index) }
            if (index > 0) entry("Move earlier", Icons.AutoMirrored.Filled.ArrowBack) { onMove(index, index - 1) }
            if (index < count - 1) entry("Move later", Icons.AutoMirrored.Filled.ArrowForward) { onMove(index, index + 1) }
            entry(if (count == 1) "Clear" else "Delete", Icons.Filled.DeleteOutline) { onDelete(index) }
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

/** What can be done with the selection. */
@Composable
fun SelectionBar(actions: SelectionActions, palette: InkPalette, modifier: Modifier = Modifier) {
    var colors by remember { mutableStateOf(false) }
    Island(modifier.testTag("selection_bar")) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (colors) {
                PenColorSwatches.forEach { c -> ColorDot(Color(palette.ink(c)), "Use this colour", false, { actions.recolor(c); colors = false }) }
                ToolButton(Icons.Filled.Close, "Back", { colors = false })
            } else {
                ToolButton(ToolIcons.Solve, "Solve", actions.solve, tint = MaterialTheme.colorScheme.primary)
                ToolButton(ToolIcons.Text, "Turn into text", actions.toText)
                ToolButton(Icons.Filled.Palette, "Colour", { colors = true })
                ToolButton(Icons.Filled.LibraryAdd, "Duplicate", actions.duplicate, Modifier.testTag("selection_duplicate"))
                ToolButton(Icons.Filled.ContentCopy, "Copy", actions.copy)
                ToolButton(Icons.AutoMirrored.Filled.ShowChart, "Draw a graph", actions.plot)
                ToolButton(Icons.Filled.DeleteOutline, "Delete", actions.delete, Modifier.testTag("selection_delete"), tint = MaterialTheme.colorScheme.error)
                ToolButton(Icons.Filled.Close, "Clear selection", actions.clear)
            }
        }
    }
}

/** Details of one answer: what was read, whether the phone agrees, and what to do if it is wrong. */
@Composable
fun AnswerCard(
    region: MathRegion,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onEdit: (String) -> Unit,
    onCopy: (String) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var editing by remember(region.id) { mutableStateOf(false) }
    val text = if (region.isMatrix) region.matrixRows.joinToString("\n") { it.joinToString("   ") } else region.answerText.orEmpty()
    var draft by remember(region.id, text) { mutableStateOf(text) }
    val failed = region.state == SolveState.ERROR
    Island(modifier.widthIn(max = 440.dp).testTag("answer_card"), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(bottom = 10.dp)) {
            PanelHeader(if (failed) "No answer yet" else "Answer", onClose)
            Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (editing) {
                    OutlinedTextField(
                        draft, { draft = it }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("answer_edit_field"),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onEdit(draft) }),
                    )
                } else if (failed) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Text(region.errorMessage ?: "Something went wrong.", style = MaterialTheme.typography.bodyLarge)
                    }
                } else {
                    Text(text, style = MaterialTheme.typography.headlineMedium)
                }
                region.expression?.let {
                    Text("Read as  $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (region.checkedOnDevice) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                        Text("Checked on this phone", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                    }
                }
                region.solvedByProvider?.let {
                    Text("By $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                if (editing) {
                    TextButton({ onEdit(draft) }) { Text("Save") }
                    TextButton({ editing = false }) { Text("Cancel") }
                } else {
                    TextButton(onRetry, Modifier.testTag("answer_retry")) { Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp)); Text(" Try again") }
                    TextButton({ editing = true }, Modifier.testTag("answer_edit")) { Icon(Icons.Filled.Edit, null, Modifier.size(18.dp)); Text(if (failed) " Type it" else " Edit") }
                    if (!failed) TextButton({ onCopy(text) }) { Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp)); Text(" Copy") }
                    TextButton(onDelete) { Text("Remove", color = MaterialTheme.colorScheme.error) }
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
    // Beside the field, the button stays in reach when the keyboard leaves room for one line only.
    // The field keeps its place in both layouts, or it would lose the cursor and close the keyboard again.
    val cramped = isCramped()
    var current by remember(draft.itemId, draft.x, draft.y) { mutableStateOf(draft) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val save: @Composable () -> Unit = { Button({ onSave(current) }, Modifier.testTag("text_save")) { Text(if (draft.itemId == null) "Put on page" else "Save", maxLines = 1) } }
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(top = if (cramped) 10.dp else 0.dp, bottom = if (cramped) 10.dp else 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                current.text, { current = current.copy(text = it) }, placeholder = { Text("Type here") }, minLines = if (cramped) 1 else 2, maxLines = if (cramped) 2 else 6,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.weight(1f).focusRequester(focus).testTag("text_field"),
            )
            if (cramped) {
                save()
                ToolButton(Icons.Filled.Close, "Close", onClose)
            }
        }
        if (!cramped) Row(verticalAlignment = Alignment.CenterVertically) {
            save()
            if (onDelete != null) TextButton(onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        }
        FontRow(current.fontId, fonts, { current = current.copy(fontId = it) })
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Size", style = MaterialTheme.typography.labelLarge)
            Slider(
                current.fontSize / PageSpace.REFERENCE_DENSITY, { current = current.copy(fontSize = it * PageSpace.REFERENCE_DENSITY) },
                valueRange = 10f..72f, modifier = Modifier.weight(1f),
            )
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            PenColorSwatches.forEach { c -> ColorDot(Color(palette.ink(c)), "Text colour", c == current.colorArgb, { current = current.copy(colorArgb = c) }) }
        }
    }
}
