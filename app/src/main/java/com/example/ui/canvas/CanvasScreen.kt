package com.example.ui.canvas

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.settings.SettingsDialog
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.TargetRed
import com.example.ui.viewmodel.CanvasViewModel

@Composable
fun CanvasScreen(
    viewModel: CanvasViewModel,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val density = LocalDensity.current.density

    var zoom by remember(uiState.noteId, uiState.currentPageIndex) { mutableFloatStateOf(1f) }
    var panOffset by remember(uiState.noteId, uiState.currentPageIndex) { mutableStateOf(Offset.Zero) }

    var showRenameDialog by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf("") }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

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
            paperStyle = uiState.paperStyle,
            activeTool = uiState.activeTool,
            penColorArgb = uiState.penColorArgb,
            penWidthPx = uiState.penWidthPx,
            highlighterColorArgb = uiState.highlighterColorArgb,
            highlighterWidthPx = uiState.highlighterWidthPx,
            selectedStrokeIds = uiState.selectedStrokeIds,
            selectedRegionIds = uiState.selectedRegionIds,
            zoom = zoom,
            panOffset = panOffset,
            onViewportChange = { newZoom, newPan ->
                zoom = newZoom
                panOffset = newPan
            },
            onStrokeStarted = viewModel::onStrokeStarted,
            onStrokeCompleted = viewModel::onStrokeCompleted,
            onEraserStarted = viewModel::onEraserStarted,
            onEraseAt = viewModel::eraseAt,
            onEraserEnded = viewModel::onEraserEnded,
            onAcceptRegion = viewModel::acceptMathRegion,
            onRetryRegion = viewModel::retryMathRegion,
            onCompleteLasso = viewModel::completeLassoPolygon,
            onClearLasso = viewModel::clearLassoSelection,
            onStartLassoDrag = viewModel::startLassoDrag,
            onDragLasso = viewModel::dragLassoSelection,
            onEndLassoDrag = viewModel::endLassoDrag,
            modifier = Modifier.fillMaxSize(),
        )

        // Top Floating Pill Toolbar
        CanvasTopToolbar(
            title = uiState.title,
            createdAt = uiState.createdAt,
            paperStyle = uiState.paperStyle,
            activeTool = uiState.activeTool,
            penColorArgb = uiState.penColorArgb,
            penWidthPx = uiState.penWidthPx,
            highlighterColorArgb = uiState.highlighterColorArgb,
            highlighterWidthPx = uiState.highlighterWidthPx,
            canUndo = uiState.canUndo,
            canRedo = uiState.canRedo,
            onBackClick = onOpenLibrary,
            onTitleClick = {
                renameDraft = uiState.title
                showRenameDialog = true
            },
            onUndo = viewModel::undo,
            onRedo = viewModel::redo,
            onSelectTool = viewModel::selectTool,
            onSelectPenColor = viewModel::setPenColor,
            onPenWidthChange = viewModel::setPenWidth,
            onSelectHighlighterColor = viewModel::setHighlighterColor,
            onHighlighterWidthChange = viewModel::setHighlighterWidth,
            onClearPageClick = { showClearConfirm = true },
            onSelectPaperStyle = viewModel::setPaperStyle,
            onOpenSettings = { showSettingsDialog = true },
            modifier = Modifier.align(Alignment.TopCenter),
        )

        // Bottom Status Pill, Lasso Controls & Page Switcher
        CanvasBottomBar(
            currentPageIndex = uiState.currentPageIndex,
            totalPages = uiState.pages.size.coerceAtLeast(1),
            zoom = zoom,
            isSolving = uiState.isAnySolving,
            isRetryingHighAccuracy = uiState.isRetryingHighAccuracy,
            autoSolveEnabled = settings.autoSolveEnabled,
            hasLassoSelection = uiState.hasLassoSelection,
            onPreviousPage = viewModel::goToPreviousPage,
            onNextPage = viewModel::goToNextPage,
            onAddPage = viewModel::addNewPage,
            onResetZoom = {
                zoom = 1f
                panOffset = Offset.Zero
            },
            onReSolveLasso = { viewModel.reSolveLassoSelection(density) },
            onDeleteLasso = viewModel::deleteLassoSelection,
            onClearLasso = viewModel::clearLassoSelection,
            modifier = Modifier.align(Alignment.BottomCenter),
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

    if (showSettingsDialog) {
        SettingsDialog(
            settings = settings,
            currentPaperStyle = uiState.paperStyle,
            connectionTestState = uiState.connectionTestState,
            onDismiss = { showSettingsDialog = false },
            onSaveSettings = { updated -> viewModel.updateSettings { updated } },
            onSelectPaperStyle = viewModel::setPaperStyle,
            onTestConnection = viewModel::testCustomApiKeyConnection,
            onResetConnectionTest = viewModel::resetConnectionTestState,
        )
    }
}
