package com.example.ui.canvas

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.converter.UnitConverterPanel
import com.example.export.ExportPdfDialog
import com.example.export.NotePdfExporter
import com.example.export.PdfExportOptions
import com.example.graphing.GraphingCalculatorOverlay
import com.example.model.NoteDocument
import com.example.ui.calligraphy.CalligraphyItemEditorDialog
import com.example.ui.calligraphy.HandwritingFontStudioDialog
import com.example.ui.settings.SettingsDialog
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.SlateInk
import com.example.ui.theme.SlateInkMuted
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.TargetRed
import com.example.ui.viewmodel.CanvasViewModel
import kotlinx.coroutines.launch

@Composable
fun CanvasScreen(
    viewModel: CanvasViewModel,
    onOpenLibrary: () -> Unit,
    onOpenAiStudio: () -> Unit = {},
    onOpenCalendar: () -> Unit = {},
    pendingCalendarCount: Int = 0,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val customFonts by viewModel.customFonts.collectAsStateWithLifecycle()
    val density = LocalDensity.current.density

    // Live pinch-to-zoom & pan state (defaults to clean 100%, works on phones & tablets)
    var zoom by remember { mutableFloatStateOf(ViewportTransformMath.DEFAULT_ZOOM) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var canvasWidthPx by remember { mutableFloatStateOf(0f) }
    var canvasHeightPx by remember { mutableFloatStateOf(0f) }
    var dismissPopoversSignal by remember { mutableIntStateOf(0) }

    var showRenameDialog by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf("") }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showFontStudioDialog by remember { mutableStateOf(false) }
    var showExportPdfDialog by remember { mutableStateOf(false) }
    var isExportingPdf by remember { mutableStateOf(false) }
    var pendingPdfOptions by remember { mutableStateOf(PdfExportOptions()) }
    var isFocusMode by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    val hasPairedAi = settings.pairedProviders.isNotEmpty()
    val activeProviderLabel = remember(settings.activeProviderId, settings.pairedProviders) {
        settings.activeProviderDisplayLabel()
    }

    fun buildCurrentNoteDocument(): NoteDocument = NoteDocument(
        id = uiState.noteId,
        title = uiState.title.ifBlank { "LiveMaths Note" },
        createdAt = uiState.createdAt,
        updatedAt = System.currentTimeMillis(),
        paperStyle = uiState.paperStyle,
        pages = uiState.pages,
    )

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { destUri ->
        if (destUri == null) return@rememberLauncherForActivityResult
        val doc = buildCurrentNoteDocument()
        val opts = pendingPdfOptions
        scope.launch {
            isExportingPdf = true
            val result = NotePdfExporter.exportToUri(
                context = context,
                uri = destUri,
                document = doc,
                options = opts,
                customFonts = customFonts,
                useCalligraphyFontForMath = settings.useCalligraphyFontForMath,
                activeCalligraphyFontId = settings.activeCalligraphyFontId,
            )
            isExportingPdf = false
            showExportPdfDialog = false
            result.onSuccess { pageCount ->
                val label = if (pageCount == 1) "1 page" else "$pageCount pages"
                viewModel.showToast("Saved PDF ($label)")
            }.onFailure { err ->
                viewModel.showToast(err.localizedMessage ?: "Failed to save PDF")
            }
        }
    }

    // Zero-permission SAF font file picker (.ttf / .otf)
    val importFontLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importHandwritingFontFile(uri)
        }
    }

    LaunchedEffect(uiState.toastMessage) {
        val msg = uiState.toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeToast()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        val currentPage = uiState.currentPage

        MathCanvasView(
            strokes = currentPage?.strokes.orEmpty(),
            mathRegions = currentPage?.mathRegions.orEmpty(),
            calligraphyItems = currentPage?.calligraphyItems.orEmpty(),
            customFonts = customFonts,
            activeCalligraphyFontId = settings.activeCalligraphyFontId,
            useCalligraphyFontForMath = settings.useCalligraphyFontForMath,
            paperStyle = uiState.paperStyle,
            activeTool = uiState.activeTool,
            penColorArgb = uiState.penColorArgb,
            penWidthPx = uiState.penWidthPx,
            calligraphyColorArgb = uiState.calligraphyColorArgb,
            calligraphyWidthPx = uiState.calligraphyWidthPx,
            highlighterColorArgb = uiState.highlighterColorArgb,
            highlighterWidthPx = uiState.highlighterWidthPx,
            eraserSizeDp = uiState.eraserSizeDp,
            selectedStrokeIds = uiState.selectedStrokeIds,
            selectedRegionIds = uiState.selectedRegionIds,
            selectedCalligraphyIds = uiState.selectedCalligraphyIds,
            zoom = zoom,
            panOffset = panOffset,
            onViewportChange = { nextZoom, nextPan ->
                zoom = ViewportTransformMath.clampZoom(nextZoom)
                panOffset = ViewportTransformMath.clampPan(nextPan)
            },
            onCanvasTouchDown = { dismissPopoversSignal++ },
            onStrokeStarted = viewModel::onStrokeStarted,
            onStrokeCompleted = viewModel::onStrokeCompleted,
            onEraserStarted = viewModel::onEraserStarted,
            onEraseAt = viewModel::eraseAt,
            onEraserEnded = viewModel::onEraserEnded,
            onAcceptRegion = viewModel::acceptMathRegion,
            onRetryRegion = viewModel::retryMathRegion,
            onEditCalligraphyItem = viewModel::openCalligraphyEditor,
            onCompleteLasso = viewModel::completeLassoPolygon,
            onClearLasso = viewModel::clearLassoSelection,
            onStartLassoDrag = viewModel::startLassoDrag,
            onDragLasso = viewModel::dragLassoSelection,
            onEndLassoDrag = viewModel::endLassoDrag,
            stylusOnlyMode = settings.stylusOnlyMode,
            holdToSnapShapes = settings.holdToSnapShapes,
            onTwoFingerUndo = viewModel::undo,
            onThreeFingerRedo = viewModel::redo,
            onViewportSizeChanged = { w, h ->
                canvasWidthPx = w
                canvasHeightPx = h
                viewModel.updateCanvasViewportSize(w, h, density)
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Top Floating Pill Toolbar (collapses cleanly in Focus Mode)
        AnimatedVisibility(
            visible = !isFocusMode,
            enter = fadeIn(spring()) + slideInVertically(spring()) { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            CanvasTopToolbar(
                title = uiState.title,
                createdAt = uiState.createdAt,
                paperStyle = uiState.paperStyle,
                activeTool = uiState.activeTool,
                penColorArgb = uiState.penColorArgb,
                penWidthPx = uiState.penWidthPx,
                calligraphyColorArgb = uiState.calligraphyColorArgb,
                calligraphyWidthPx = uiState.calligraphyWidthPx,
                activeCalligraphyFontId = settings.activeCalligraphyFontId,
                autoCalligraphyEnabled = settings.autoCalligraphyEnabled,
                useCalligraphyFontForMath = settings.useCalligraphyFontForMath,
                customFonts = customFonts,
                highlighterColorArgb = uiState.highlighterColorArgb,
                highlighterWidthPx = uiState.highlighterWidthPx,
                eraserMode = uiState.eraserMode,
                eraserSizeDp = uiState.eraserSizeDp,
                canUndo = uiState.canUndo,
                canRedo = uiState.canRedo,
                stylusOnlyMode = settings.stylusOnlyMode,
                dismissPopoversSignal = dismissPopoversSignal,
                onBackClick = onOpenLibrary,
                onTitleClick = {
                    renameDraft = uiState.title
                    showRenameDialog = true
                },
                onUndo = viewModel::undo,
                onRedo = viewModel::redo,
                onToggleStylusOnly = { viewModel.setStylusOnlyMode(!settings.stylusOnlyMode) },
                onEnterFocusMode = { isFocusMode = true },
                onSelectTool = viewModel::selectTool,
                onSelectPenColor = viewModel::setPenColor,
                onPenWidthChange = viewModel::setPenWidth,
                onSelectCalligraphyColor = viewModel::setCalligraphyColor,
                onCalligraphyWidthChange = viewModel::setCalligraphyWidth,
                onSelectCalligraphyFont = viewModel::selectCalligraphyFont,
                onToggleAutoCalligraphy = viewModel::setAutoCalligraphyEnabled,
                onToggleCalligraphyForMath = viewModel::setUseCalligraphyFontForMath,
                onOpenFontStudio = { showFontStudioDialog = true },
                onSelectHighlighterColor = viewModel::setHighlighterColor,
                onHighlighterWidthChange = viewModel::setHighlighterWidth,
                onSelectEraserMode = viewModel::setEraserMode,
                onEraserSizeChange = viewModel::setEraserSize,
                onClearPageClick = { showClearConfirm = true },
                onSelectPaperStyle = viewModel::setPaperStyle,
                onOpenAiStudio = onOpenAiStudio,
                onOpenGraphOverlay = { viewModel.openGraphOverlay() },
                onOpenUnitConverter = { viewModel.openUnitConverter() },
                onOpenCalendar = onOpenCalendar,
                dailyDateKey = uiState.dailyDateKey,
                pendingCalendarCount = pendingCalendarCount,
                isCollapsedToBubble = uiState.isToolbarCollapsed,
                onToggleCollapseBubble = viewModel::toggleToolbarCollapsed,
                onExportPdf = { showExportPdfDialog = true },
                onOpenSettings = { showSettingsDialog = true },
            )
        }

        // Distraction-Free Focus Mode Minimal Corner Pill
        AnimatedVisibility(
            visible = isFocusMode,
            enter = fadeIn(spring()),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 10.dp, end = 12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = StudioSurface.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, StudioBorder),
                shadowElevation = 4.dp,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    IconButton(
                        onClick = viewModel::undo,
                        enabled = uiState.canUndo,
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = stringResource(R.string.cd_undo),
                            tint = if (uiState.canUndo) SlateInk else SlateInkMuted.copy(alpha = 0.35f),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    TextButton(
                        onClick = { isFocusMode = false },
                        modifier = Modifier.testTag("exit_focus_mode_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FullscreenExit,
                            contentDescription = stringResource(R.string.cd_focus_mode),
                            tint = CobaltPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = " ${stringResource(R.string.action_exit_focus)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = CobaltPrimary,
                        )
                    }
                }
            }
        }

        // Bottom Status Pill, Batch Accept Chip, Lasso Controls & Page Switcher
        AnimatedVisibility(
            visible = !isFocusMode,
            enter = fadeIn(spring()) + slideInVertically(spring()) { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            CanvasBottomBar(
                currentPageIndex = uiState.currentPageIndex,
                totalPages = uiState.pages.size.coerceAtLeast(1),
                zoom = zoom,
                activeTool = uiState.activeTool,
                isSolving = uiState.isAnySolving,
                isRetryingHighAccuracy = uiState.isRetryingHighAccuracy,
                isConvertingCalligraphy = uiState.isConvertingCalligraphy,
                autoSolveEnabled = settings.autoSolveEnabled,
                hasPairedAi = hasPairedAi,
                activeProviderLabel = uiState.lastSolveProvider ?: activeProviderLabel,
                lastSolveLatencyMs = uiState.lastSolveLatencyMs,
                hasLassoSelection = uiState.hasLassoSelection,
                previewCount = uiState.previewCount,
                hasInkStrokes = uiState.hasInkStrokes,
                stylusOnlyMode = settings.stylusOnlyMode,
                onOpenSettings = { showSettingsDialog = true },
                onPreviousPage = viewModel::goToPreviousPage,
                onNextPage = viewModel::goToNextPage,
                onAddPage = viewModel::addNewPage,
                onResetZoom = {
                    zoom = ViewportTransformMath.DEFAULT_ZOOM
                    panOffset = Offset.Zero
                },
                onStepZoom = { factor ->
                    val pivot = Offset(
                        x = if (canvasWidthPx > 0f) canvasWidthPx * 0.5f else 0f,
                        y = if (canvasHeightPx > 0f) canvasHeightPx * 0.5f else 0f,
                    )
                    val (nextZoom, nextPan) = ViewportTransformMath.stepZoomAroundPoint(
                        currentZoom = zoom,
                        currentPan = panOffset,
                        factor = factor,
                        pivotScreen = pivot,
                    )
                    zoom = nextZoom
                    panOffset = nextPan
                },
                onAcceptAllPreviews = viewModel::acceptAllPreviewRegions,
                onSolveAllEquals = { viewModel.solveAllEqualsOnPage(density, zoom) },
                onReSolveLasso = { viewModel.reSolveLassoSelection(density, zoom) },
                onPlotLassoToGraph = { viewModel.plotFromCanvasPage(lassoOnly = true) },
                onConvertLassoToCalligraphy = viewModel::convertLassoToCalligraphy,
                onDeleteLasso = viewModel::deleteLassoSelection,
                onClearLasso = viewModel::clearLassoSelection,
                onOpenUnitConverter = { viewModel.openUnitConverter() },
            )
        }

        // Interactive 2D Function Graphing Calculator Overlay (live handwriting & equation plotting)
        GraphingCalculatorOverlay(
            uiState = uiState.graphing,
            hasPairedAi = hasPairedAi,
            hasCanvasInk = uiState.hasInkStrokes,
            onClose = viewModel::closeGraphOverlay,
            onToggleExpanded = viewModel::toggleGraphExpanded,
            onSelectTab = viewModel::selectGraphTab,
            onViewportChange = viewModel::updateGraphViewport,
            onStepZoom = viewModel::stepGraphZoom,
            onResetView = viewModel::resetGraphViewport,
            onToggleTrace = viewModel::toggleGraphTrace,
            onToggleKeyPoints = viewModel::toggleGraphKeyPoints,
            onSelectEquation = viewModel::selectGraphEquation,
            onAddEquation = { initial -> viewModel.addGraphEquation(initial) },
            onUpdateEquationText = viewModel::updateGraphEquationText,
            onToggleEquationVisibility = viewModel::toggleGraphEquationVisibility,
            onCycleEquationColor = viewModel::cycleGraphEquationColor,
            onRemoveEquation = viewModel::removeGraphEquation,
            onSetParameter = viewModel::setGraphParameter,
            onApplyPreset = viewModel::applyGraphPreset,
            onScheduleInkRecognition = { strokes -> viewModel.scheduleHandwrittenGraphRecognition(strokes) },
            onRecognizeInkNow = viewModel::recognizeHandwrittenGraphNow,
            onPlotFromCanvasPage = { viewModel.plotFromCanvasPage(lassoOnly = false) },
            onOpenSettings = {
                viewModel.closeGraphOverlay()
                showSettingsDialog = true
            },
        )

        // Quick-Access Unit & Currency Converter Panel
        UnitConverterPanel(
            uiState = uiState.unitConverter,
            onClose = viewModel::closeUnitConverter,
            onSelectCategory = viewModel::selectUnitCategory,
            onUpdateInput = viewModel::updateUnitInput,
            onNegateInput = viewModel::negateUnitInput,
            onSelectFromUnit = viewModel::selectFromUnit,
            onSelectToUnit = viewModel::selectToUnit,
            onSwapUnits = viewModel::swapUnits,
            onRefreshRates = { viewModel.refreshCurrencyRates(silent = false) },
            onInsertToCanvas = viewModel::insertUnitConversionToCanvas,
            onCopiedMessage = viewModel::showToast,
        )

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 84.dp, start = 16.dp, end = 16.dp),
        )
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text(stringResource(R.string.title_rename_note)) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_note_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renameCurrentNote(renameDraft)
                        showRenameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary),
                    modifier = Modifier.testTag("rename_note_confirm"),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.title_clear_page)) },
            text = { Text(stringResource(R.string.msg_clear_page)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearCurrentPage()
                        showClearConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TargetRed),
                    modifier = Modifier.testTag("clear_page_confirm"),
                ) {
                    Text(stringResource(R.string.action_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showExportPdfDialog) {
        ExportPdfDialog(
            noteTitle = uiState.title.ifBlank { "LiveMaths Note" },
            totalPages = uiState.pages.size.coerceAtLeast(1),
            currentPageIndex = uiState.currentPageIndex,
            allowCurrentPageChoice = true,
            isExporting = isExportingPdf,
            viewportWidthPx = canvasWidthPx,
            viewportHeightPx = canvasHeightPx,
            viewportDensity = density,
            onDismiss = { showExportPdfDialog = false },
            onSaveAsPdf = { options ->
                pendingPdfOptions = options
                val fileName = NotePdfExporter.buildSuggestedFileName(
                    title = uiState.title,
                    currentPageOnly = options.currentPageOnly,
                    currentPageIndex = options.currentPageIndex,
                    totalPages = uiState.pages.size.coerceAtLeast(1),
                )
                savePdfLauncher.launch(fileName)
            },
            onSharePdf = { options ->
                val doc = buildCurrentNoteDocument()
                scope.launch {
                    isExportingPdf = true
                    val result = NotePdfExporter.exportToShareUri(
                        context = context,
                        document = doc,
                        options = options,
                        customFonts = customFonts,
                        useCalligraphyFontForMath = settings.useCalligraphyFontForMath,
                        activeCalligraphyFontId = settings.activeCalligraphyFontId,
                    )
                    isExportingPdf = false
                    showExportPdfDialog = false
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
                            viewModel.showToast("No app found to share PDF")
                        }
                    }.onFailure { err ->
                        viewModel.showToast(err.localizedMessage ?: "Failed to create PDF")
                    }
                }
            },
        )
    }

    if (showSettingsDialog) {
        SettingsDialog(
            settings = settings,
            currentPaperStyle = uiState.paperStyle,
            connectionTestState = uiState.connectionTestState,
            scanningProviderId = uiState.scanningProviderId,
            onDismiss = { showSettingsDialog = false },
            onSaveSettings = { updated -> viewModel.updateSettings { updated } },
            onSelectPaperStyle = viewModel::setPaperStyle,
            onAutoPairKey = viewModel::autoPairApiKey,
            onSelectActiveProvider = viewModel::selectActiveProvider,
            onSelectModelForProvider = viewModel::selectModelForProvider,
            onSelectAllFreeForProvider = viewModel::selectAllFreeModelsForProvider,
            onScanModelsForProvider = viewModel::scanModelsForProvider,
            onRemovePairedProvider = viewModel::removePairedProvider,
            onResetConnectionTest = viewModel::resetConnectionTestState,
            onOpenFontStudio = {
                showSettingsDialog = false
                showFontStudioDialog = true
            },
        )
    }

    if (showFontStudioDialog) {
        HandwritingFontStudioDialog(
            customFonts = customFonts,
            activeFontId = settings.activeCalligraphyFontId,
            onDismiss = { showFontStudioDialog = false },
            onSaveDrawnFont = { existingId, name, glyphs, weightScale ->
                viewModel.saveDrawnHandwritingFont(existingId, name, glyphs, weightScale)
                showFontStudioDialog = false
            },
            onRequestImportFontFile = {
                importFontLauncher.launch(
                    arrayOf(
                        "font/ttf",
                        "font/otf",
                        "application/x-font-ttf",
                        "application/x-font-otf",
                        "application/octet-stream",
                        "*/*",
                    ),
                )
            },
            onSelectFont = { fontId ->
                viewModel.selectCalligraphyFont(fontId)
                showFontStudioDialog = false
            },
            onDeleteFont = viewModel::deleteCustomHandwritingFont,
        )
    }

    uiState.editingCalligraphyItem?.let { editingItem ->
        CalligraphyItemEditorDialog(
            item = editingItem,
            customFonts = customFonts,
            onDismiss = viewModel::closeCalligraphyEditor,
            onSave = { newText, newFontId, newColorArgb, newFontSizePx ->
                viewModel.updateCalligraphyItem(
                    itemId = editingItem.id,
                    newText = newText,
                    newFontId = newFontId,
                    newColorArgb = newColorArgb,
                    newFontSizePx = newFontSizePx,
                )
            },
            onDelete = { viewModel.deleteCalligraphyItem(editingItem.id) },
        )
    }
}
