package com.example.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.NoteRepository
import com.example.data.local.TRASH_RETENTION_DAYS
import com.example.export.ExportPdfDialog
import com.example.model.NoteDocument
import com.example.model.NoteLibraryCardData
import com.example.model.NotePageData
import com.example.render.InkPalette
import com.example.render.PageFonts
import com.example.ui.canvas.PageThumbnail
import com.example.ui.components.ChoiceRow
import com.example.ui.components.EmptyState
import com.example.ui.components.MessageBar
import com.example.ui.components.RenameDialog
import com.example.ui.components.ScreenScaffold
import com.example.ui.components.ToolButton
import com.example.ui.components.rememberCloseKeyboard
import com.example.ui.components.windowWidth
import com.example.ui.viewmodel.LibraryFilter
import com.example.ui.viewmodel.LibrarySortOrder
import com.example.ui.viewmodel.NotesLibraryUiState
import com.example.ui.viewmodel.NotesLibraryViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun NotesLibraryScreen(
    viewModel: NotesLibraryViewModel,
    fonts: PageFonts,
    palette: InkPalette,
    onOpenNote: (String) -> Unit,
    onNewNote: () -> Unit,
    onOpenToday: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenAiStudio: () -> Unit,
    onOpenSettings: () -> Unit,
    onSaveBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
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
            actions = {
                val narrow = windowWidth() < 190.dp + 120.dp * LocalDensity.current.fontScale
                ToolButton(Icons.Filled.Today, "Today's note", onOpenToday, Modifier.testTag("library_today"))
                if (!narrow) {
                    ToolButton(Icons.Filled.CalendarMonth, "Daily notes calendar", onOpenCalendar, Modifier.testTag("library_calendar"))
                    ToolButton(Icons.Filled.AutoAwesome, "AI assistant", onOpenAiStudio, Modifier.testTag("library_ai"))
                }
                LibraryMenu(state, viewModel, onOpenTrash = { showTrash = true }, onSaveBackup, onRestoreBackup, onOpenSettings) { close ->
                    if (narrow) {
                        MenuItem("Daily notes calendar", Icons.Filled.CalendarMonth, "library_calendar") { close(); onOpenCalendar() }
                        MenuItem("AI assistant", Icons.Filled.AutoAwesome, "library_ai") { close(); onOpenAiStudio() }
                        HorizontalDivider()
                    }
                }
            },
        ) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val bottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
            LazyVerticalGrid(
                columns = GridCells.Adaptive(136.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom + 96.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("library_grid"),
            ) {
                item(key = "search", span = { GridItemSpan(maxLineSpan) }) { SearchBar(state, viewModel) }
                if (state.isLoaded && state.notes.isEmpty()) {
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                        if (state.totalCount == 0) {
                            EmptyState("No notes yet", "Start one and write with your finger or a pen.") { Button(onNewNote) { Text("New note") } }
                        } else {
                            EmptyState("Nothing found", if (state.query.isBlank()) "No notes here yet." else "Search looks at titles, typed text and answers.")
                        }
                    }
                }
                items(state.notes, key = { it.id }) { card ->
                    NoteCard(
                        card, viewModel, fonts, palette,
                        onOpen = { onOpenNote(card.id) },
                        onRename = { renaming = card },
                        onExport = { scope.launch { viewModel.documentForExport(card.id)?.let { exporting = it } ?: viewModel.say("That note couldn't be opened.") } },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = onNewNote,
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text("New note") },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(18.dp).testTag("new_note_button"),
        )
        LibraryMessageBar(viewModel, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 16.dp, end = 16.dp, bottom = 88.dp))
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
    AnimatedVisibility(current != null, modifier, enter = fadeIn(), exit = fadeOut()) {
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            text, { text = it; viewModel.setQuery(it) },
            placeholder = { Text("Search titles, text and answers", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = { if (text.isNotEmpty()) ToolButton(Icons.Filled.Close, "Clear search", { text = ""; viewModel.setQuery("") }) },
            singleLine = true, shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { closeKeyboard() }),
            modifier = Modifier.fillMaxWidth().testTag("library_search"),
        )
        ChoiceRow(LibraryFilter.entries, state.filter, { it.label }, viewModel::setFilter, tag = { "filter_${it.name.lowercase()}" })
    }
}

@Composable
private fun LibraryMenu(
    state: NotesLibraryUiState,
    viewModel: NotesLibraryViewModel,
    onOpenTrash: () -> Unit,
    onSaveBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onOpenSettings: () -> Unit,
    first: @Composable (close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToolButton(Icons.Filled.MoreVert, "More", { open = true }, Modifier.testTag("library_menu"))
        DropdownMenu(open, { open = false }) {
            first { open = false }
            for (order in LibrarySortOrder.entries) {
                DropdownMenuItem(
                    { Text(order.label) }, { viewModel.setSort(order); open = false },
                    leadingIcon = { RadioButton(state.sort == order, onClick = null) },
                )
            }
            HorizontalDivider()
            MenuItem("Recently deleted" + if (state.trash.isEmpty()) "" else " (${state.trash.size})", Icons.Filled.DeleteOutline, "library_trash") { open = false; onOpenTrash() }
            MenuItem("Save a backup", Icons.Filled.Download, "library_backup") { open = false; onSaveBackup() }
            MenuItem("Restore a backup", Icons.Filled.FileUpload, "library_restore") { open = false; onRestoreBackup() }
            MenuItem("Settings", Icons.Filled.Settings, "library_settings") { open = false; onOpenSettings() }
        }
    }
}

@Composable
private fun MenuItem(text: String, icon: ImageVector, tag: String, onClick: () -> Unit) =
    DropdownMenuItem({ Text(text) }, onClick, leadingIcon = { Icon(icon, contentDescription = null) }, modifier = Modifier.testTag(tag))

@Composable
private fun NoteCard(
    card: NoteLibraryCardData,
    viewModel: NotesLibraryViewModel,
    fonts: PageFonts,
    palette: InkPalette,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val page by produceState<NotePageData?>(null, card.id, card.updatedAt) { value = viewModel.preview(card) }
    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth().testTag("note_card"),
    ) {
        Column {
            PageThumbnail(page, card.paperStyle, fonts, palette, Modifier.fillMaxWidth().aspectRatio(1.05f))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
                Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (card.isPinned) Icon(Icons.Filled.PushPin, contentDescription = "Pinned", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        Text(card.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        NoteRepository.formatShortDate(card.updatedAt) + if (card.pageCount > 1) " · ${card.pageCount} pages" else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Box {
                    ToolButton(Icons.Filled.MoreVert, "Options for ${card.title}", { menu = true }, Modifier.testTag("note_card_menu"), size = 44.dp)
                    DropdownMenu(menu, { menu = false }) {
                        MenuItem(if (card.isPinned) "Unpin" else "Pin to top", Icons.Filled.PushPin, "note_pin") { menu = false; viewModel.setPinned(card.id, !card.isPinned) }
                        MenuItem("Rename", Icons.Filled.DriveFileRenameOutline, "note_rename") { menu = false; onRename() }
                        MenuItem("Save or share as PDF", Icons.Filled.PictureAsPdf, "note_export") { menu = false; onExport() }
                        MenuItem("Delete", Icons.Filled.DeleteOutline, "note_delete") { menu = false; viewModel.delete(card) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrashScreen(trash: List<NoteLibraryCardData>, viewModel: NotesLibraryViewModel, onBack: () -> Unit) {
    var confirming by remember { mutableStateOf<(() -> Unit)?>(null) }
    BackHandler(onBack = onBack)
    ScreenScaffold(
        "Recently deleted", "trash_screen", onBack,
        actions = { if (trash.isNotEmpty()) TextButton({ confirming = { viewModel.emptyTrash() } }) { Text("Delete all") } },
    ) {
        LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f).fillMaxWidth()) {
            item { Text("Notes stay here for $TRASH_RETENTION_DAYS days and are then deleted for good.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (trash.isEmpty()) item { EmptyState("Nothing here", "Notes you delete can be brought back from this list.") }
            items(trash, key = { it.id }) { card ->
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(card.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            card.deletedAt?.let { Text("Deleted ${NoteRepository.formatShortDate(it)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        TextButton({ viewModel.restore(card.id) }, Modifier.testTag("trash_restore")) { Text("Restore") }
                        ToolButton(Icons.Filled.DeleteOutline, "Delete ${card.title} for good", { confirming = { viewModel.deleteForever(card.id) } }, tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    confirming?.let { action ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text("Delete for good?") },
            text = { Text("This can't be undone.") },
            confirmButton = { TextButton({ confirming = null; action() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ confirming = null }) { Text("Keep") } },
        )
    }
}
