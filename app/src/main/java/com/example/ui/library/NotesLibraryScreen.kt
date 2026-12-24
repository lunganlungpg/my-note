package com.example.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.calendar.CalendarDateUtil
import com.example.data.local.NoteRepository
import com.example.data.local.TRASH_RETENTION_DAYS
import com.example.export.ExportPdfDialog
import com.example.model.NoteDocument
import com.example.model.NoteLibraryCardData
import com.example.model.NotePageData
import com.example.render.InkPalette
import com.example.render.PageFonts
import com.example.ui.canvas.PageThumbnail
import com.example.ui.components.AppButton
import com.example.ui.components.AppField
import com.example.ui.components.AppIcons
import com.example.ui.components.AppMenu
import com.example.ui.components.AppMenuItem
import com.example.ui.components.BottomInsetSpacer
import com.example.ui.components.ButtonLook
import com.example.ui.components.ChoiceRow
import com.example.ui.components.ConfirmDialog
import com.example.ui.components.EmptyState
import com.example.ui.components.MessageBar
import com.example.ui.components.Motion
import com.example.ui.components.RenameDialog
import com.example.ui.components.SCREEN_EDGE
import com.example.ui.components.ScreenScaffold
import com.example.ui.components.SheetPlaces
import com.example.ui.components.ToolButton
import com.example.ui.components.pressable
import com.example.ui.components.rememberCloseKeyboard
import com.example.ui.components.sheetOf
import com.example.ui.components.softShadow
import com.example.ui.components.windowWidth
import com.example.ui.theme.Handwritten
import com.example.ui.theme.LocalIsDark
import com.example.ui.viewmodel.LibraryFilter
import com.example.ui.viewmodel.LibrarySortOrder
import com.example.ui.viewmodel.NotesLibraryUiState
import com.example.ui.viewmodel.NotesLibraryViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SHEET = RoundedCornerShape(8.dp)

/** A sheet shows the upper part of a page. */
private const val SHEET_SHAPE = 0.88f

/** Every note as a sheet of paper on a desk. */
@Composable
fun NotesLibraryScreen(
    viewModel: NotesLibraryViewModel,
    fonts: PageFonts,
    palette: InkPalette,
    onOpenNote: (String) -> Unit,
    onNewNote: () -> Unit,
    onOpenToday: () -> Unit,
    onSaveBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    places: SheetPlaces = remember { SheetPlaces() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showTrash by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<NoteLibraryCardData?>(null) }
    var exporting by remember { mutableStateOf<NoteDocument?>(null) }

    if (showTrash) {
        TrashScreen(state.trash, viewModel, onBack = { showTrash = false })
        return
    }

    Box(Modifier.fillMaxSize()) {
        ScreenScaffold(
            "Notes", "library_screen", onBack = null, maxWidth = 1400.dp,
            actions = { LibraryMenu(state, viewModel, onOpenToday, onOpenTrash = { showTrash = true }, onSaveBackup, onRestoreBackup) },
        ) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (windowWidth() >= 840.dp) 164.dp else 128.dp),
                contentPadding = PaddingValues(start = SCREEN_EDGE, end = SCREEN_EDGE, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("library_grid"),
            ) {
                item(key = "search", span = { GridItemSpan(maxLineSpan) }) { SearchBar(state, viewModel) }
                if (state.filter == LibraryFilter.DAILY && state.query.isBlank()) item(key = "today") { TodaySheet(palette, onOpenToday) }
                if (state.isLoaded && state.notes.isEmpty()) {
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                        when {
                            state.totalCount == 0 -> EmptyState("Nothing written yet", "Start a note and write with your finger or a pen.") {
                                AppButton("New note", onNewNote, look = ButtonLook.MAIN, icon = AppIcons.Plus)
                            }
                            state.query.isNotBlank() -> EmptyState("Nothing found", "Search looks at titles, typed text, answers and explanations.")
                            state.filter == LibraryFilter.PINNED -> EmptyState("Nothing pinned", "Notes you pin stay here, held by a paper clip.")
                            state.filter == LibraryFilter.DAILY -> Unit
                            else -> EmptyState("Nothing found", "No notes here yet.")
                        }
                    }
                }
                items(state.notes, key = { it.id }) { card ->
                    NoteSheet(
                        card, viewModel, fonts, palette, places,
                        onOpen = { onOpenNote(card.id) },
                        onRename = { renaming = card },
                        onExport = { scope.launch { viewModel.documentForExport(card.id)?.let { exporting = it } ?: viewModel.say("That note couldn't be opened.") } },
                        modifier = Modifier.animateItem(),
                    )
                }
                item(key = "end", span = { GridItemSpan(maxLineSpan) }) { BottomInsetSpacer() }
            }
        }
        LibraryMessageBar(viewModel, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp))
    }

    renaming?.let { card -> RenameDialog(card.title, { viewModel.rename(card.id, it); renaming = null }, { renaming = null }) }
    exporting?.let { document -> ExportPdfDialog(document, null, fonts, viewModel::say, { exporting = null }) }
}

@Composable
fun LibraryMessageBar(viewModel: NotesLibraryViewModel, modifier: Modifier = Modifier) {
    val message by viewModel.message.collectAsStateWithLifecycle()
    val current = message
    if (current != null) {
        LaunchedEffect(current.id) {
            delay(if (current.restorable == null) 4000L else 7000L)
            viewModel.dismissMessage(current.id)
        }
    }
    AnimatedVisibility(current != null, modifier, enter = fadeIn() + slideInVertically(Motion.soft()) { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
        if (current != null) {
            MessageBar(current.text, if (current.restorable != null) "Undo" else null, onAction = {
                current.restorable?.let(viewModel::restore)
                viewModel.dismissMessage(current.id)
            })
        }
    }
}

@Composable
private fun SearchBar(state: NotesLibraryUiState, viewModel: NotesLibraryViewModel) {
    val closeKeyboard = rememberCloseKeyboard()
    var text by rememberSaveable { mutableStateOf(state.query) }
    Column(Modifier.padding(top = 4.dp)) {
        AppField(
            text, { text = it; viewModel.setQuery(it) }, Modifier.fillMaxWidth().testTag("library_search"),
            hint = "Search your notes", container = MaterialTheme.colorScheme.surface,
            leading = { Icon(AppIcons.Search, contentDescription = null, modifier = Modifier.size(22.dp)) },
            trailing = if (text.isEmpty()) null else { { ToolButton(AppIcons.Close, "Clear search", { text = ""; viewModel.setQuery("") }, iconSize = 20.dp) } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { closeKeyboard() }),
        )
        ChoiceRow(LibraryFilter.entries, state.filter, { it.label }, viewModel::setFilter, Modifier.padding(top = 6.dp), tag = { "filter_${it.name.lowercase()}" })
    }
}

@Composable
private fun LibraryMenu(
    state: NotesLibraryUiState,
    viewModel: NotesLibraryViewModel,
    onOpenToday: () -> Unit,
    onOpenTrash: () -> Unit,
    onSaveBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToolButton(AppIcons.More, "More", { open = true }, Modifier.testTag("library_menu"), iconSize = 27.dp)
        AppMenu(open, { open = false }) {
            @Composable
            fun entry(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tag: String, action: () -> Unit) =
                AppMenuItem(text, { open = false; action() }, Modifier.testTag(tag), icon)
            entry("Today's page", AppIcons.Calendar, "library_today", onOpenToday)
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
            for (order in LibrarySortOrder.entries) {
                AppMenuItem("Sort by " + order.label.replaceFirstChar { it.lowercase() }, { viewModel.setSort(order); open = false }, chosen = state.sort == order)
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
            entry("Recently deleted" + if (state.trash.isEmpty()) "" else " (${state.trash.size})", AppIcons.Delete, "library_trash", onOpenTrash)
            entry("Save a backup", AppIcons.Save, "library_backup", onSaveBackup)
            entry("Restore a backup", AppIcons.Load, "library_restore", onRestoreBackup)
        }
    }
}

/** A sheet lying under another one, a little askew. */
@Composable
private fun SheetBelow(turn: Float, palette: InkPalette) = Box(
    Modifier.fillMaxSize().rotate(turn).softShadow(SHEET, 2.dp).background(Color(palette.paper), SHEET)
        .border(0.8.dp, sheetEdge(), SHEET),
)

@Composable
private fun sheetEdge(): Color = if (LocalIsDark.current) Color.White.copy(alpha = 0.10f) else Color(0xFF20242F).copy(alpha = 0.10f)

@Composable
private fun NoteSheet(
    card: NoteLibraryCardData,
    viewModel: NotesLibraryViewModel,
    fonts: PageFonts,
    palette: InkPalette,
    places: SheetPlaces,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val source = remember { MutableInteractionSource() }
    val page by produceState<NotePageData?>(null, card.id, card.updatedAt) { value = viewModel.preview(card) }
    Column(
        modifier.testTag("note_card").combinedClickable(
            source, indication = null, role = Role.Button, onLongClickLabel = "Options", onLongClick = { menu = true }, onClick = onOpen,
        ),
    ) {
        Box(Modifier.pressable(source, 0.965f).fillMaxWidth().padding(top = 8.dp).aspectRatio(SHEET_SHAPE)) {
            if (card.pageCount > 2) SheetBelow(-1.6f, palette)
            if (card.pageCount > 1) SheetBelow(2f, palette)
            PageThumbnail(
                page, card.paperStyle, fonts, palette,
                Modifier.fillMaxSize().sheetOf(card.id, places).softShadow(SHEET, 4.dp).clip(SHEET).border(0.8.dp, sheetEdge(), SHEET),
            )
            if (card.isPinned) PaperClip(Modifier.align(Alignment.TopEnd).offset(x = (-14).dp, y = (-9).dp))
        }
        Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(top = 8.dp)) {
            Column(Modifier.weight(1f).padding(start = 2.dp, top = 2.dp)) {
                Text(card.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    NoteRepository.formatSpokenDate(card.updatedAt) + if (card.pageCount > 1) ", ${card.pageCount} pages" else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                ToolButton(
                    AppIcons.More, "Options for ${card.title}", { menu = true }, Modifier.testTag("note_card_menu"), size = 40.dp, iconSize = 21.dp,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AppMenu(menu, { menu = false }) {
                    AppMenuItem(if (card.isPinned) "Unpin" else "Pin to top", { menu = false; viewModel.setPinned(card.id, !card.isPinned) }, Modifier.testTag("note_pin"), AppIcons.Clip)
                    AppMenuItem("Rename", { menu = false; onRename() }, Modifier.testTag("note_rename"), AppIcons.Rename)
                    AppMenuItem("Save or share as PDF", { menu = false; onExport() }, Modifier.testTag("note_export"), AppIcons.Pdf)
                    AppMenuItem("Delete", { menu = false; viewModel.delete(card) }, Modifier.testTag("note_delete"), AppIcons.Delete, danger = true)
                }
            }
        }
    }
}

private val CLIP by lazy { addPathNodes("M12.4 12 V31 A4 4 0 0 1 4.4 31 V8.6 A5.4 5.4 0 0 1 15.2 8.6 V28").toPath() }

/** Holds a pinned note. */
@Composable
private fun PaperClip(modifier: Modifier = Modifier) {
    Canvas(modifier.size(width = 17.dp, height = 38.dp).semantics { contentDescription = "Pinned" }) {
        scale(size.width / 17f, size.width / 17f, pivot = Offset.Zero) {
            drawPath(CLIP, Color.Black.copy(alpha = 0.12f), style = Stroke(3f, cap = StrokeCap.Round))
            drawPath(CLIP, Color(0xFF8A909C), style = Stroke(1.9f, cap = StrokeCap.Round))
        }
    }
}

/** An empty sheet with today's date in pencil. */
@Composable
private fun TodaySheet(palette: InkPalette, onOpen: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val today = CalendarDateUtil.todayKey()
    val pencil = MaterialTheme.colorScheme.outline
    Column(Modifier.testTag("today_sheet").clickable(source, indication = null, role = Role.Button, onClick = onOpen)) {
        Column(
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.pressable(source, 0.965f).padding(top = 8.dp).fillMaxWidth().aspectRatio(SHEET_SHAPE)
                .softShadow(SHEET, 4.dp).background(Color(palette.paper), SHEET).border(0.8.dp, sheetEdge(), SHEET),
        ) {
            Text(today.takeLast(2).trimStart('0'), fontFamily = Handwritten, fontSize = 64.sp, lineHeight = 66.sp, color = pencil)
            Icon(AppIcons.Edit, contentDescription = null, tint = pencil, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.padding(start = 2.dp, top = 10.dp)) {
            Text("Today", style = MaterialTheme.typography.titleSmall)
            Text("Write today's page", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TrashScreen(trash: List<NoteLibraryCardData>, viewModel: NotesLibraryViewModel, onBack: () -> Unit) {
    var confirming by remember { mutableStateOf<(() -> Unit)?>(null) }
    BackHandler(onBack = onBack)
    ScreenScaffold(
        "Recently deleted", "trash_screen", onBack,
        actions = { if (trash.isNotEmpty()) AppButton("Delete all", { confirming = { viewModel.emptyTrash() } }, look = ButtonLook.DANGER, small = true) },
    ) {
        LazyColumn(contentPadding = PaddingValues(horizontal = SCREEN_EDGE, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
            item { Text("Notes stay here for $TRASH_RETENTION_DAYS days and are then deleted for good.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (trash.isEmpty()) item { EmptyState("Nothing here", "Notes you delete can be brought back from this list.") }
            items(trash, key = { it.id }) { card ->
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.animateItem()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 9.dp, bottom = 9.dp, end = 6.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(card.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            card.deletedAt?.let { Text("Deleted ${NoteRepository.formatSpokenDate(it).replaceFirstChar { c -> c.lowercase() }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        AppButton("Restore", { viewModel.restore(card.id) }, Modifier.testTag("trash_restore"), small = true)
                        ToolButton(AppIcons.Delete, "Delete ${card.title} for good", { confirming = { viewModel.deleteForever(card.id) } }, tint = MaterialTheme.colorScheme.error, size = 44.dp)
                    }
                }
            }
            item { BottomInsetSpacer() }
        }
    }
    confirming?.let { action ->
        ConfirmDialog("Delete for good?", "This can't be undone.", "Delete", { confirming = null; action() }, { confirming = null })
    }
}
