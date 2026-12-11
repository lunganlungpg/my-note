package com.example.ui.library

import android.content.Intent
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.data.local.NoteRepository
import com.example.export.ExportPdfDialog
import com.example.export.NotePdfExporter
import com.example.export.PdfExportOptions
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CustomHandwritingFont
import com.example.model.NoteLibraryCardData
import com.example.model.PaperStyle
import com.example.ui.canvas.drawBezierStrokeCompose
import com.example.ui.canvas.drawMathRegionInline
import com.example.ui.theme.CobaltContainer
import com.example.ui.theme.CobaltOnContainer
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioGridAccent
import com.example.ui.theme.StudioGridLine
import com.example.ui.theme.StudioPaper
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioSurfaceVariant
import com.example.ui.theme.TargetRed
import com.example.ui.viewmodel.NotesLibraryViewModel
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesLibraryScreen(
    viewModel: NotesLibraryViewModel,
    activeNoteId: String,
    customFonts: List<CustomHandwritingFont> = emptyList(),
    onSelectNote: (String) -> Unit,
    onCreateNote: () -> Unit,
    onBackToCanvas: () -> Unit,
    onOpenAiStudio: () -> Unit = {},
    onOpenCalendar: () -> Unit = {},
    onOpenTodayDailyNote: () -> Unit = {},
    pendingCalendarCount: Int = 0,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var notePendingDelete by remember { mutableStateOf<NoteLibraryCardData?>(null) }
    var notePendingRename by remember { mutableStateOf<NoteLibraryCardData?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var notePendingExport by remember { mutableStateOf<NoteLibraryCardData?>(null) }
    var pendingExportOptions by remember { mutableStateOf(PdfExportOptions()) }
    var isExportingPdf by remember { mutableStateOf(false) }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { destUri ->
        val card = notePendingExport
        if (destUri == null || card == null) return@rememberLauncherForActivityResult
        scope.launch {
            isExportingPdf = true
            val doc = viewModel.loadNoteForExport(card.id)
            if (doc != null) {
                val result = NotePdfExporter.exportToUri(
                    context = context,
                    uri = destUri,
                    document = doc,
                    options = pendingExportOptions,
                    customFonts = customFonts,
                )
                isExportingPdf = false
                notePendingExport = null
                result.onSuccess { count ->
                    val label = if (count == 1) "1 page" else "$count pages"
                    snackbarHostState.showSnackbar("Saved PDF ($label)")
                }.onFailure { err ->
                    snackbarHostState.showSnackbar(err.localizedMessage ?: "Failed to save PDF")
                }
            } else {
                isExportingPdf = false
                notePendingExport = null
                snackbarHostState.showSnackbar("Could not load note for export")
            }
        }
    }

    BackHandler(onBack = onBackToCanvas)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = StudioPaper,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_livemaths_logo_v6_1796740900823),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(11.dp)),
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.title_notes_library),
                                style = MaterialTheme.typography.titleLarge,
                                color = SlateInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val countLabel = when (uiState.totalNoteCount) {
                                0 -> "Math & Calligraphy Studio"
                                1 -> "1 notebook"
                                else -> "${uiState.totalNoteCount} notebooks"
                            }
                            Text(
                                text = countLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = SlateInkMuted,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBackToCanvas,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("library_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back_to_library),
                            tint = SlateInk,
                        )
                    }
                },
                actions = {
                    Surface(
                        onClick = onOpenAiStudio,
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Transparent,
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(CobaltPrimary, Color(0xFF4F46E5)),
                                ),
                            )
                            .testTag("library_ai_studio_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = stringResource(R.string.cd_open_ai_studio),
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "AI Studio",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                            )
                        }
                    }
                    Surface(
                        onClick = viewModel::toggleSortOrder,
                        shape = RoundedCornerShape(16.dp),
                        color = StudioSurface,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .testTag("library_sort_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = null,
                                tint = CobaltPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = uiState.sortOrder.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = SlateInk,
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = StudioPaper),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onCreateNote,
                containerColor = CobaltPrimary,
                contentColor = Color.White,
                icon = {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.cd_new_note),
                    )
                },
                text = { Text(stringResource(R.string.action_new_note)) },
                modifier = Modifier
                    .navigationBarsPadding()
                    .testTag("library_new_note_fab"),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(StudioPaper, Color(0xFFF3F6FC)),
                    ),
                )
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
        ) {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = viewModel::updateSearchQuery,
                placeholder = { Text(stringResource(R.string.hint_search_notes)) },
                singleLine = true,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = stringResource(R.string.cd_search_notes),
                        tint = SlateInkMuted,
                    )
                },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_close_dialog),
                                tint = SlateInkMuted,
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(20.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = StudioSurface,
                    unfocusedContainerColor = StudioSurface,
                    focusedBorderColor = CobaltPrimary,
                    unfocusedBorderColor = StudioBorder,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .testTag("library_search_input"),
            )

            // Quick Access Row: Today's Daily Note + Interactive Calendar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    onClick = onOpenTodayDailyNote,
                    shape = RoundedCornerShape(16.dp),
                    color = CobaltContainer,
                    border = BorderStroke(1.dp, CobaltPrimary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("library_today_daily_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.EditNote,
                            contentDescription = null,
                            tint = CobaltPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.action_todays_daily_note),
                            style = MaterialTheme.typography.labelLarge,
                            color = CobaltOnContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Surface(
                    onClick = onOpenCalendar,
                    shape = RoundedCornerShape(16.dp),
                    color = StudioSurface,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.testTag("library_calendar_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CalendarMonth,
                            contentDescription = stringResource(R.string.cd_open_calendar),
                            tint = CobaltPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Calendar",
                            style = MaterialTheme.typography.labelLarge,
                            color = SlateInk,
                        )
                        if (pendingCalendarCount > 0) {
                            Surface(
                                shape = CircleShape,
                                color = TargetRed,
                            ) {
                                Text(
                                    text = pendingCalendarCount.coerceAtMost(99).toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Paper Template & Daily Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = uiState.paperFilter == null && !uiState.dailyOnlyFilter,
                    onClick = viewModel::clearFilters,
                    label = { Text("All") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CobaltContainer,
                        selectedLabelColor = CobaltOnContainer,
                    ),
                )
                FilterChip(
                    selected = uiState.dailyOnlyFilter,
                    onClick = viewModel::toggleDailyOnlyFilter,
                    label = {
                        val suffix = if (uiState.dailyNoteCount > 0) " (${uiState.dailyNoteCount})" else ""
                        Text("${stringResource(R.string.badge_daily)}$suffix")
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CobaltContainer,
                        selectedLabelColor = CobaltOnContainer,
                    ),
                    modifier = Modifier.testTag("library_filter_daily_chip"),
                )
                PaperStyle.entries.forEach { style ->
                    FilterChip(
                        selected = uiState.paperFilter == style,
                        onClick = { viewModel.setPaperFilter(if (uiState.paperFilter == style) null else style) },
                        label = { Text(style.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CobaltContainer,
                            selectedLabelColor = CobaltOnContainer,
                        ),
                    )
                }
            }

            if (uiState.notes.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(32.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = CobaltContainer,
                            modifier = Modifier.size(64.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Draw,
                                contentDescription = null,
                                tint = CobaltPrimary,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                        Text(
                            text = if (uiState.paperFilter != null || uiState.searchQuery.isNotBlank()) {
                                "No matching notebooks"
                            } else {
                                stringResource(R.string.empty_library_title)
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = SlateInk,
                        )
                        Text(
                            text = if (uiState.paperFilter != null || uiState.searchQuery.isNotBlank()) {
                                "Try clearing your search or template filter."
                            } else {
                                stringResource(R.string.empty_library_subtitle)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = SlateInkMuted,
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 168.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("notes_library_grid"),
                ) {
                    items(uiState.notes, key = { it.id }) { card ->
                        NoteLibraryCard(
                            card = card,
                            isActive = card.id == activeNoteId,
                            customFonts = customFonts,
                            onClick = { onSelectNote(card.id) },
                            onRenameClick = {
                                renameDraft = card.title
                                notePendingRename = card
                            },
                            onExportPdfClick = { notePendingExport = card },
                            onDeleteClick = { notePendingDelete = card },
                        )
                    }
                }
            }
        }
    }

    notePendingRename?.let { renaming ->
        AlertDialog(
            onDismissRequest = { notePendingRename = null },
            title = { Text(stringResource(R.string.title_rename_note)) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renameNote(renaming.id, renameDraft)
                        notePendingRename = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { notePendingRename = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    notePendingExport?.let { exporting ->
        ExportPdfDialog(
            noteTitle = exporting.title,
            totalPages = exporting.pageCount,
            currentPageIndex = 0,
            allowCurrentPageChoice = false,
            isExporting = isExportingPdf,
            onDismiss = { notePendingExport = null },
            onSaveAsPdf = { options ->
                pendingExportOptions = options
                savePdfLauncher.launch(NotePdfExporter.buildSuggestedFileName(exporting.title))
            },
            onSharePdf = { options ->
                scope.launch {
                    isExportingPdf = true
                    val doc = viewModel.loadNoteForExport(exporting.id)
                    if (doc != null) {
                        val result = NotePdfExporter.exportToShareUri(
                            context = context,
                            document = doc,
                            options = options,
                            customFonts = customFonts,
                        )
                        isExportingPdf = false
                        notePendingExport = null
                        result.onSuccess { (shareUri, _) ->
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/pdf"
                                putExtra(Intent.EXTRA_STREAM, shareUri)
                                putExtra(Intent.EXTRA_SUBJECT, doc.title)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(shareIntent, "Share PDF"))
                            }.onFailure {
                                snackbarHostState.showSnackbar("No app found to share PDF")
                            }
                        }.onFailure { err ->
                            snackbarHostState.showSnackbar(err.localizedMessage ?: "Failed to create PDF")
                        }
                    } else {
                        isExportingPdf = false
                        notePendingExport = null
                    }
                }
            },
        )
    }

    notePendingDelete?.let { pending ->
        AlertDialog(
            onDismissRequest = { notePendingDelete = null },
            title = { Text(stringResource(R.string.title_delete_note)) },
            text = { Text(stringResource(R.string.msg_delete_note)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteNote(pending.id)
                        notePendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TargetRed),
                    modifier = Modifier.testTag("confirm_delete_note_button"),
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { notePendingDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun NoteLibraryCard(
    card: NoteLibraryCardData,
    isActive: Boolean,
    customFonts: List<CustomHandwritingFont>,
    onClick: () -> Unit,
    onRenameClick: () -> Unit,
    onExportPdfClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val context = LocalContext.current
    var showOverflowMenu by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = StudioSurface,
        border = BorderStroke(
            width = if (isActive) 2.dp else 1.dp,
            color = if (isActive) CobaltPrimary else StudioBorder,
        ),
        shadowElevation = if (isActive) 5.dp else 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("note_card_${card.id}"),
    ) {
        Column {
            // Miniature Handwritten & Calligraphy Preview Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.12f)
                    .background(StudioPaper),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    when (card.paperStyle) {
                        PaperStyle.GRID -> {
                            val step = 18.dp.toPx()
                            var x = step
                            while (x < size.width) {
                                drawLine(StudioGridLine, Offset(x, 0f), Offset(x, size.height), 0.7f)
                                x += step
                            }
                            var y = step
                            while (y < size.height) {
                                drawLine(StudioGridLine, Offset(0f, y), Offset(size.width, y), 0.7f)
                                y += step
                            }
                        }
                        PaperStyle.DOTTED -> {
                            val step = 16.dp.toPx()
                            var y = step * 0.6f
                            while (y < size.height) {
                                var x = step * 0.6f
                                while (x < size.width) {
                                    drawCircle(StudioGridAccent, 1.3f, Offset(x, y))
                                    x += step
                                }
                                y += step
                            }
                        }
                        PaperStyle.RULED -> {
                            val step = 20.dp.toPx()
                            var y = step
                            while (y < size.height) {
                                drawLine(StudioGridLine, Offset(0f, y), Offset(size.width, y), 0.8f)
                                y += step
                            }
                        }
                        PaperStyle.BLANK -> Unit
                    }

                    // Render actual handwritten strokes, calligraphy & math scaled to fit thumbnail
                    val hasContent = card.previewStrokes.isNotEmpty() ||
                        card.previewCalligraphy.isNotEmpty() ||
                        card.previewRegions.isNotEmpty()
                    if (hasContent) {
                        val bounds = RectF()
                        var initialized = false
                        card.previewStrokes.forEach { stroke ->
                            if (!initialized) {
                                bounds.set(stroke.bounds)
                                initialized = true
                            } else {
                                bounds.union(stroke.bounds)
                            }
                        }
                        card.previewCalligraphy.forEach { item ->
                            val b = item.estimatedBounds()
                            if (!initialized) {
                                bounds.set(b)
                                initialized = true
                            } else {
                                bounds.union(b)
                            }
                        }
                        card.previewRegions.forEach { region ->
                            val b = region.estimatedAnswerBounds()
                            if (!initialized) {
                                bounds.set(b)
                                initialized = true
                            } else {
                                bounds.union(b)
                            }
                        }

                        val pad = 16.dp.toPx()
                        val contentW = max(bounds.width(), 120f)
                        val contentH = max(bounds.height(), 120f)
                        val scale = min(
                            (size.width - pad * 2f) / contentW,
                            (size.height - pad * 2f) / contentH,
                        ).coerceAtMost(0.45f)

                        val tx = (size.width - contentW * scale) / 2f - bounds.left * scale
                        val ty = (size.height - contentH * scale) / 2f - bounds.top * scale

                        withTransform({
                            translate(tx, ty)
                            scale(scale, scale, Offset.Zero)
                        }) {
                            card.previewStrokes.forEach { stroke ->
                                drawBezierStrokeCompose(stroke = stroke)
                            }
                            val nativeCanvas = drawContext.canvas.nativeCanvas
                            card.previewCalligraphy.forEach { item ->
                                CalligraphyFontRenderer.drawStyledText(
                                    canvas = nativeCanvas,
                                    context = context,
                                    text = item.text,
                                    anchorX = item.anchorPoint.x,
                                    anchorY = item.anchorPoint.y,
                                    fontSizePx = item.fontSizePx,
                                    colorArgb = item.colorArgb,
                                    fontId = item.fontId,
                                    customFonts = customFonts,
                                )
                            }
                            card.previewRegions.forEach { region ->
                                drawMathRegionInline(
                                    context = context,
                                    region = region,
                                    mathFontId = BuiltinCalligraphyFont.CAVEAT.id,
                                    customFonts = customFonts,
                                    pulseAlpha = 0.8f,
                                    density = density,
                                )
                            }
                        }
                    }
                }

                // Daily Note Badge (TopStart)
                if (!card.dailyDateKey.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CobaltPrimary,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.badge_daily),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }

                // Page Count & Template Pill
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isActive) CobaltContainer else StudioSurfaceVariant.copy(alpha = 0.92f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                ) {
                    Text(
                        text = if (card.pageCount == 1) "1 pg" else "${card.pageCount} pgs",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isActive) CobaltOnContainer else SlateInkMuted,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }

            // Clean Notebook Footer with 3-Dot Overflow Menu (Rename, Export PDF, Delete)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = card.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = SlateInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${NoteRepository.formatShortDate(card.updatedAt)} · ${card.paperStyle.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateInkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.cd_more_options),
                            tint = SlateInkMuted,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_rename)) },
                            leadingIcon = {
                                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                showOverflowMenu = false
                                onRenameClick()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.title_export_pdf)) },
                            leadingIcon = {
                                Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                showOverflowMenu = false
                                onExportPdfClick()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_delete), color = TargetRed) },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = null,
                                    tint = TargetRed,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onDeleteClick()
                            },
                        )
                    }
                }
            }
        }
    }
}
