package com.example.ui.canvas

import android.graphics.PointF
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.export.ExportPdfDialog
import com.example.graphing.GraphingCalculatorOverlay
import com.example.model.AppSettings
import com.example.model.DrawingTool
import com.example.model.NotePageData
import com.example.model.Point
import com.example.model.SolveState
import com.example.render.InkPalette
import com.example.ui.components.AppButton
import com.example.ui.components.AppIcons
import com.example.ui.components.ButtonLook
import com.example.ui.components.Island
import com.example.ui.components.MessageBar
import com.example.ui.components.Motion
import com.example.ui.components.PanelHeader
import com.example.ui.components.PanelPlace
import com.example.ui.components.RenameDialog
import com.example.ui.components.ToolButton
import com.example.ui.components.ToolPanel
import com.example.ui.components.copyText
import com.example.ui.components.isCramped
import com.example.ui.components.softShadow
import com.example.ui.maths.MathsPanel
import com.example.ui.theme.Handwritten
import com.example.ui.theme.LocalIsDark
import com.example.ui.viewmodel.CanvasUiState
import com.example.ui.viewmodel.CanvasViewModel
import com.example.ui.viewmodel.MessageAction
import kotlinx.coroutines.delay
import kotlin.math.abs

private enum class Panel { OPTIONS, MORE, PAGES, MATHS }

/** From this width on, title, tools and page buttons fit in one row. */
private val WIDE_FROM = 920.dp

@Composable
fun CanvasScreen(
    viewModel: CanvasViewModel,
    onOpenLibrary: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAiStudio: () -> Unit,
    onOpenFontStudio: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val customFonts by viewModel.customFonts.collectAsStateWithLifecycle()
    val graph by viewModel.graph.state.collectAsStateWithLifecycle()
    // While another note is being fetched there is only paper
    val page = state.currentPage.takeIf { state.isLoaded }
    val palette = if (LocalIsDark.current && settings.darkPaper) InkPalette.DARK else InkPalette.LIGHT
    val fonts = remember(settings.activeCalligraphyFontId, settings.useCalligraphyFontForMath, customFonts) { viewModel.pageFonts() }

    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var toolsHidden by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var exporting by rememberSaveable { mutableStateOf(false) }
    var canvas by remember { mutableStateOf<InkCanvasView?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val aside = remember { StepAside(scope, with(density) { 40.dp.toPx() }) }
    aside.enabled = settings.fadeToolsWhileWriting

    val closePopups by rememberUpdatedState(newValue = { if (panel == Panel.OPTIONS || panel == Panel.MORE) panel = null })
    val listener = remember(viewModel) {
        canvasListener(viewModel, aside, onTouched = { closePopups() }, onZoom = { zoom = it })
    }

    FullScreenWhile(settings.hideSystemBars || toolsHidden)
    LaunchedEffect(state.reveal) {
        state.reveal?.let {
            canvas?.reveal(it)
            viewModel.onRevealed()
        }
    }
    state.message?.let { message ->
        LaunchedEffect(message.id) {
            delay(if (message.action == null) 3500L else 7000L)
            viewModel.dismissMessage(message.id)
        }
    }

    BackHandler {
        when {
            state.openAnswerId != null -> viewModel.closeAnswer()
            state.selectedIds.isNotEmpty() -> viewModel.clearSelection()
            toolsHidden -> toolsHidden = false
            else -> onOpenLibrary()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().testTag("canvas_screen")) {
        val layout = when {
            maxHeight < 480.dp && maxWidth > maxHeight -> ChromeLayout.SIDES
            maxWidth >= WIDE_FROM -> ChromeLayout.WIDE
            else -> ChromeLayout.PHONE
        }
        val safe = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val insets = with(density) {
            val direction = LocalLayoutDirection.current
            val left = safe.getLeft(this, direction)
            val top = safe.getTop(this)
            val right = safe.getRight(this, direction)
            val bottom = safe.getBottom(this)
            when {
                toolsHidden -> ChromeInsets(left, top, right, bottom)
                layout == ChromeLayout.PHONE -> ChromeInsets(left, top + 60.dp.roundToPx(), right, bottom + (CASE_DEPTH + 10.dp).roundToPx())
                layout == ChromeLayout.SIDES -> {
                    val case = (CASE_DEPTH + 10.dp).roundToPx()
                    val bar = 58.dp.roundToPx()
                    if (settings.toolbarOnRight) ChromeInsets(left + bar, top, right + case, bottom) else ChromeInsets(left + case, top, right + bar, bottom)
                }
                else -> ChromeInsets(left, top + (CASE_DEPTH + 12.dp).roundToPx(), right, bottom)
            }
        }
        // Read here: nested layout scopes can't see the size of this one
        val showTitle = maxWidth >= 372.dp
        val compact = maxWidth < 348.dp
        // Room the toolbars take at the bottom, so cards and messages sit above them and above the tip of the tool in use
        val dock = if (layout == ChromeLayout.PHONE && !toolsHidden) CASE_DEPTH + TOOL_RISE + 12.dp else 10.dp
        val sides = if (layout == ChromeLayout.SIDES && !toolsHidden) CASE_DEPTH + TOOL_RISE + 8.dp else 10.dp
        val direction = LocalLayoutDirection.current
        val caseRoom = with(density) {
            when (layout) {
                ChromeLayout.PHONE -> maxWidth - 20.dp - (safe.getLeft(this, direction) + safe.getRight(this, direction)).toDp()
                ChromeLayout.SIDES -> maxHeight - 16.dp - (safe.getTop(this) + safe.getBottom(this)).toDp()
                // The title is on one side, undo and the pages on the other
                ChromeLayout.WIDE -> maxWidth - 580.dp
            }
        }
        // Panels at the side start below the toolbars, so undo and the page buttons stay in reach
        val sidePanelRoom = PaddingValues(
            top = if (toolsHidden || maxWidth < 600.dp) 0.dp else when (layout) { ChromeLayout.PHONE -> 54.dp; ChromeLayout.WIDE -> 60.dp; ChromeLayout.SIDES -> 0.dp },
        )
        val covered = panel != null || state.textDraft != null || graph.isOpen

        if (page != null) {
            val model = remember(page, state.paperStyle, palette, fonts, state.activeTool, state.pen, state.selectedIds, settings) {
                canvasModel(state, page, settings, palette, fonts)
            }
            val turn = rememberPageTurn(state.noteId, page.id, state.currentPageIndex)
            Box(Modifier.fillMaxSize().background(Color(palette.paper))) {
                InkCanvas(
                    model, listener, insets, remember(page, state.pages.size) { describe(page, state) }, onViewReady = { canvas = it },
                    modifier = Modifier.graphicsLayer {
                        translationX = turn.value * size.width * 0.28f
                        alpha = 1f - abs(turn.value) * 0.85f
                    },
                )
            }
            if (state.currentPageIndex == 0 && page.isUnreadable) {
                PageNotice("This page couldn't be read", "Its original data is kept safely on this device. New writing goes on a clean page.")
            } else if (state.pages.size == 1 && page.isBlank() && panel == null && state.textDraft == null) {
                FirstSteps(hasKey = settings.activePairedProvider() != null, onAddKey = onOpenSettings)
            }
        }

        if (page == null) Box(Modifier.fillMaxSize().background(Color(palette.paper)))

        Box(Modifier.fillMaxSize().windowInsetsPadding(safe)) {
            if (toolsHidden) {
                Island(Modifier.align(if (settings.toolbarOnRight) Alignment.TopEnd else Alignment.TopStart).padding(8.dp).stepsAside("show", aside)) {
                    ToolButton(AppIcons.ShowTools, "Show the tools", { toolsHidden = false }, Modifier.testTag("show_tools_button"), size = 44.dp)
                }
            } else {
                CanvasChrome(
                    layout = layout,
                    state = state,
                    palette = palette,
                    toolsOnRight = settings.toolbarOnRight,
                    mathsOpen = panel == Panel.MATHS,
                    showTitle = showTitle,
                    compact = compact,
                    caseRoom = caseRoom,
                    // A tall panel at the bottom covers the tools anyway
                    showTools = layout != ChromeLayout.PHONE || panel == null || panel == Panel.OPTIONS,
                    aside = aside,
                    actions = ChromeActions(
                        back = onOpenLibrary,
                        rename = { renaming = true },
                        pages = { panel = if (panel == Panel.PAGES) null else Panel.PAGES },
                        previousPage = viewModel::goToPreviousPage,
                        nextPage = viewModel::goToNextPage,
                        addPage = viewModel::addNewPage,
                        undo = viewModel::undo,
                        redo = viewModel::redo,
                        more = { panel = if (panel == Panel.MORE) null else Panel.MORE },
                        tool = { tool ->
                            if (state.activeTool == tool) {
                                panel = if (panel == Panel.OPTIONS) null else Panel.OPTIONS
                            } else {
                                closePopups()
                                viewModel.selectTool(tool)
                            }
                        },
                        color = viewModel::setInkColor,
                        maths = { panel = if (panel == Panel.MATHS) null else Panel.MATHS },
                        solve = viewModel::solvePage,
                    ),
                )
            }
            ContextCards(
                viewModel, state, palette, canvas,
                showCards = panel == null && state.textDraft == null,
                showMessage = !covered,
                topPadding = if (toolsHidden || layout == ChromeLayout.SIDES) 10.dp else if (layout == ChromeLayout.WIDE) CASE_DEPTH + TOOL_RISE + 14.dp else 62.dp,
                bottomPadding = dock,
                sidePadding = sides,
                onAddKey = onOpenSettings,
            )
        }

        ToolPanel(
            panel == Panel.OPTIONS && state.textDraft == null, "Tool options", { panel = null }, tag = "tool_options",
            place = when (layout) {
                ChromeLayout.PHONE -> PanelPlace.BOTTOM
                ChromeLayout.WIDE -> PanelPlace.TOP
                ChromeLayout.SIDES -> if (settings.toolbarOnRight) PanelPlace.END else PanelPlace.START
            },
            clear = when {
                toolsHidden -> PaddingValues(0.dp)
                layout == ChromeLayout.PHONE -> PaddingValues(bottom = CASE_DEPTH + TOOL_RISE + 2.dp)
                layout == ChromeLayout.WIDE -> PaddingValues(top = CASE_DEPTH + TOOL_RISE + 4.dp)
                settings.toolbarOnRight -> PaddingValues(end = CASE_DEPTH + TOOL_RISE - 2.dp)
                else -> PaddingValues(start = CASE_DEPTH + TOOL_RISE - 2.dp)
            },
        ) {
            PanelHeader(toolTitle(state.activeTool), { panel = null })
            ToolOptions(
                state, settings, customFonts, palette,
                ToolOptionActions(
                    selectTool = viewModel::selectTool,
                    setColor = viewModel::setInkColor,
                    addColor = viewModel::addCustomColor,
                    setWidth = viewModel::setInkWidth,
                    setEraserMode = viewModel::setEraserMode,
                    setEraserSize = viewModel::setEraserSize,
                    setAutoText = { on -> viewModel.updateSettings { it.copy(autoCalligraphyEnabled = on) } },
                    setFont = viewModel::selectFont,
                    setTextFont = viewModel::selectTextFont,
                    openFontStudio = { panel = null; onOpenFontStudio() },
                    selectAll = { panel = null; viewModel.selectAll() },
                    paste = { panel = null; viewModel.paste() },
                    clearPage = { panel = null; viewModel.clearCurrentPage() },
                ),
            )
        }
        ToolPanel(panel == Panel.MORE, "More", { panel = null }, tag = "more_menu", clear = sidePanelRoom) {
            PanelHeader("More", { panel = null })
            MoreMenu(
                state, zoom,
                MoreActions(
                    setPaper = viewModel::setPaperStyle,
                    zoomIn = { canvas?.zoomBy(1.25f) },
                    zoomOut = { canvas?.zoomBy(0.8f) },
                    resetZoom = { canvas?.resetZoom() },
                    rename = { panel = null; renaming = true },
                    paste = { panel = null; viewModel.paste() },
                    exportPdf = { panel = null; exporting = true },
                    plot = { panel = null; viewModel.plotOnGraph() },
                    hideTools = { panel = null; toolsHidden = true },
                    aiStudio = { panel = null; onOpenAiStudio() },
                    calendar = { panel = null; onOpenCalendar() },
                    settings = { panel = null; onOpenSettings() },
                ),
            )
        }
        ToolPanel(panel == Panel.PAGES, "Pages", { panel = null }, tag = "pages_panel", tall = true, clear = sidePanelRoom) {
            PanelHeader("Pages", { panel = null })
            PagesGrid(
                state, fonts, palette,
                onOpen = { viewModel.selectPage(it); panel = null },
                onAdd = { viewModel.addNewPage(); panel = null },
                onDuplicate = viewModel::duplicatePage,
                onMove = viewModel::movePage,
                onDelete = viewModel::deletePage,
            )
        }
        ToolPanel(panel == Panel.MATHS && !graph.isOpen, "Maths tools", { panel = null }, tag = "maths_panel", tall = true, clear = sidePanelRoom) {
            MathsPanel(
                onClose = { panel = null },
                converter = viewModel.converter,
                inDegrees = settings.angleInDegrees,
                onDegrees = { on -> viewModel.updateSettings { it.copy(angleInDegrees = on) } },
                onInsert = viewModel::insertText,
                onOpenGraph = { equation ->
                    equation?.let { viewModel.graph.add(it) }
                    viewModel.graph.open()
                },
            )
        }
        val cramped = isCramped()
        ToolPanel(
            state.textDraft != null, "Text", viewModel::cancelText, tag = "text_editor",
            place = if (cramped) PanelPlace.BOTTOM else PanelPlace.AUTO, clear = if (cramped) PaddingValues(0.dp) else sidePanelRoom,
            maxWidth = if (cramped) 720.dp else 440.dp,
            // Pulling it down by accident would throw the text away
            pull = false,
        ) {
            val draft = state.textDraft
            if (draft != null) {
                if (!cramped) PanelHeader(if (draft.itemId == null) "New text" else "Text", viewModel::cancelText)
                TextEditor(draft, customFonts, palette, viewModel::saveText, draft.itemId?.let { id -> { viewModel.deleteText(id) } }, viewModel::cancelText)
            }
        }

        GraphingCalculatorOverlay(
            uiState = graph,
            controller = viewModel.graph,
            hasPairedAi = settings.activePairedProvider() != null,
            hasCanvasInk = page?.strokes?.isNotEmpty() == true,
            onPlotFromCanvasPage = viewModel::plotOnGraph,
            onOpenSettings = { viewModel.graph.close(); onOpenSettings() },
        )

        // On top of an open panel, so "Page deleted" can still be undone
        if (covered) {
            Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime)).padding(16.dp)) {
                Message(viewModel, state, onOpenSettings)
            }
        }
    }

    if (renaming) RenameDialog(state.title, { viewModel.renameCurrentNote(it); renaming = false }, { renaming = false })
    if (exporting) {
        ExportPdfDialog(
            document = remember { viewModel.currentDocument() },
            currentPageIndex = state.currentPageIndex,
            fonts = fonts,
            onMessage = { viewModel.showMessage(it) },
            onDismiss = { exporting = false },
        )
    }
}

private fun toolTitle(tool: DrawingTool): String = when (tool) {
    DrawingTool.PEN -> "Pen"
    DrawingTool.CALLIGRAPHY -> "Calligraphy pen"
    DrawingTool.HIGHLIGHTER -> "Highlighter"
    DrawingTool.ERASER -> "Eraser"
    DrawingTool.LASSO -> "Select"
    DrawingTool.TEXT -> "Text"
}

private fun canvasModel(
    state: CanvasUiState, page: NotePageData, settings: AppSettings, palette: InkPalette, fonts: com.example.render.PageFonts,
) = CanvasModel(
    page = page,
    paperStyle = state.paperStyle,
    palette = palette,
    fonts = fonts,
    tool = state.activeTool,
    inkColor = state.inkColor,
    inkWidth = state.inkWidth,
    eraserRadiusDp = state.pen.eraserSizeDp / 2f,
    selectedIds = state.selectedIds,
    fingerScrolls = settings.stylusOnlyMode,
    snapShapes = settings.holdToSnapShapes,
    usePressure = settings.pressureEnabled,
)

private fun canvasListener(
    viewModel: CanvasViewModel, aside: StepAside, onTouched: () -> Unit, onZoom: (Float) -> Unit,
) = object : CanvasListener {
    override fun onWritingChanged(isWriting: Boolean) {
        if (isWriting) {
            onTouched()
        } else {
            aside.onPenLifted()
            viewModel.onWritingPaused()
        }
    }
    override fun onPenAt(x: Float, y: Float) = aside.onPenAt(x, y)
    override fun onStrokeStarted(x: Float, y: Float) = viewModel.onStrokeStarted(x, y)
    override fun onStrokeFinished(points: List<Point>, zoom: Float) = viewModel.onStrokeCompleted(points, zoom)
    override fun onEraserStarted() = viewModel.onEraserStarted()
    override fun onErase(fromX: Float, fromY: Float, toX: Float, toY: Float, radius: Float) = viewModel.eraseAlong(fromX, fromY, toX, toY, radius)
    override fun onEraserFinished() = viewModel.onEraserEnded()
    override fun onLasso(polygon: List<PointF>) = viewModel.selectInside(polygon)
    override fun onSelectAt(elementId: String?) = viewModel.selectAt(elementId)
    override fun onSelectionMoved(dx: Float, dy: Float) = viewModel.moveSelection(dx, dy)
    override fun onSelectionScaled(factor: Float, pivotX: Float, pivotY: Float) = viewModel.scaleSelection(factor, pivotX, pivotY)
    override fun onAnswerTapped(regionId: String) = viewModel.onAnswerTapped(regionId)
    override fun onRetryTapped(regionId: String) = viewModel.retryAnswer(regionId)
    override fun onTextTapped(itemId: String) = viewModel.editText(itemId)
    override fun onPlaceText(x: Float, y: Float) = viewModel.startText(x, y)
    override fun onUndoGesture() = viewModel.undo()
    override fun onRedoGesture() = viewModel.redo()
    override fun onViewportChanged(viewport: Viewport, visible: RectF) {
        onZoom(viewport.zoom)
        viewModel.onViewportChanged(viewport, visible)
    }
    override fun onStylusDetected() = viewModel.onStylusDetected()
    override fun rememberedViewport(pageId: String): Viewport? = viewModel.rememberedViewport(pageId)
}

private fun NotePageData.isBlank() = strokes.isEmpty() && mathRegions.isEmpty() && calligraphyItems.isEmpty()

/** What a screen reader says about the page. */
private fun describe(page: NotePageData, state: CanvasUiState): String = buildString {
    append("Page ${state.pages.indexOfFirst { it.id == page.id } + 1} of ${state.pages.size}")
    if (page.isBlank()) append(", blank")
    val notes = page.mathRegions.mapNotNull { region -> region.note?.let { "${region.expression.orEmpty()}: ${it.text}" } }
    if (notes.isNotEmpty()) append(". Explanations: ").append(notes.joinToString("; "))
    val answers = page.mathRegions.filter { it.state == SolveState.PREVIEW || it.state == SolveState.ACCEPTED }
        .mapNotNull { region -> region.answerText?.let { a -> region.expression?.let { "$it $a" } ?: a } }
    if (answers.isNotEmpty()) append(". Answers: ").append(answers.joinToString("; "))
    val texts = page.calligraphyItems.map { it.text }
    if (texts.isNotEmpty()) append(". Text: ").append(texts.joinToString("; "))
}

/** The next page slides in from the side it lies on, like the next sheet of a pad. */
@Composable
private fun rememberPageTurn(noteId: String, pageId: String, index: Int): Animatable<Float, AnimationVector1D> {
    val last = remember { LastPage() }
    val turn = remember(pageId) {
        val turned = last.noteId == noteId && last.pageId != pageId
        Animatable(if (!turned) 0f else if (index >= last.index) 1f else -1f)
    }
    SideEffect {
        last.noteId = noteId
        last.pageId = pageId
        last.index = index
    }
    LaunchedEffect(turn) { turn.animateTo(0f, Motion.soft()) }
    return turn
}

private class LastPage(var noteId: String = "", var pageId: String = "", var index: Int = 0)

/** Hides the clock and navigation bar while writing. A swipe from the edge shows them for a moment. */
@Composable
private fun FullScreenWhile(active: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    // Before Android 11 the bars come back for good after the keyboard or a dialog was open, so hide them again
    val focused = LocalWindowInfo.current.isWindowFocused
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    LaunchedEffect(controller, active, focused, typing) {
        if (active && focused && !typing) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(controller, active) {
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable
private fun BoxScope.PageNotice(title: String, detail: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.align(Alignment.Center).padding(32.dp).widthIn(max = 380.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Text(detail, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** Shown on an empty note only, so a new user knows what to do first: an example, written like it will look. */
@Composable
private fun BoxScope.FirstSteps(hasKey: Boolean, onAddKey: () -> Unit) {
    val pencil = MaterialTheme.colorScheme.outline
    val blue = MaterialTheme.colorScheme.primary
    Column(
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.align(Alignment.Center).padding(horizontal = 40.dp, vertical = 24.dp).widthIn(max = 360.dp).testTag("first_steps"),
    ) {
        // One sum and one question, so nobody thinks that "=" is only for numbers
        for ((written, answer) in listOf("7 × 8 = " to "56", "capital of France = " to "Paris")) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = pencil)) { append(written) }
                    withStyle(SpanStyle(color = blue)) { append(answer) }
                },
                fontFamily = Handwritten, fontSize = 36.sp, lineHeight = 42.sp, textAlign = TextAlign.Center,
            )
        }
        Text(
            "Write anything and end it with =", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            if (hasKey) "The answer comes in blue. For the name of a theorem or a law you get the statement and the proof."
            else "To read handwriting the app needs a free AI key. Getting one takes about a minute.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        if (!hasKey) AppButton("Add a free key", onAddKey, Modifier.padding(top = 6.dp).testTag("first_steps_add_key"), ButtonLook.MAIN, AppIcons.Key)
    }
}

@Composable
private fun Message(viewModel: CanvasViewModel, state: CanvasUiState, onAddKey: () -> Unit) {
    val message = state.message
    AnimatedVisibility(message != null, enter = fadeIn() + slideInVertically(Motion.soft()) { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
        if (message != null) {
            MessageBar(message.text, message.action?.label, onAction = {
                val action = message.action ?: return@MessageBar
                viewModel.dismissMessage(message.id)
                if (action == MessageAction.ADD_KEY) onAddKey() else viewModel.onMessageAction(action)
            })
        }
    }
}

/** Cards that depend on what is happening on the page: a selection, an opened answer, new suggestions, messages. */
@Composable
private fun BoxScope.ContextCards(
    viewModel: CanvasViewModel,
    state: CanvasUiState,
    palette: InkPalette,
    canvas: InkCanvasView?,
    showCards: Boolean,
    showMessage: Boolean,
    topPadding: androidx.compose.ui.unit.Dp,
    bottomPadding: androidx.compose.ui.unit.Dp,
    sidePadding: androidx.compose.ui.unit.Dp,
    onAddKey: () -> Unit,
) {
    val context = LocalContext.current
    val answer = state.openAnswer
    val page = state.currentPage
    // A card goes to the half of the screen where it doesn't cover what it is about
    val atTop = remember(state.selectedIds, state.openAnswerId) {
        val subject = answer?.anchorPoint?.y ?: page?.let { p ->
            (p.strokes.filter { it.id in state.selectedIds }.map { it.bounds.centerY() } +
                p.calligraphyItems.filter { it.id in state.selectedIds }.map { it.anchorPoint.y } +
                p.mathRegions.filter { it.id in state.selectedIds }.map { it.anchorPoint.y }).maxOrNull()
        }
        subject != null && canvas != null && canvas.height > 0 && canvas.screenY(subject) > canvas.height * 0.55f
    }
    val keyboard = Modifier.windowInsetsPadding(WindowInsets.ime)

    val card: @Composable () -> Unit = {
        if (showCards && answer != null) {
            AnswerCard(
                answer,
                AnswerActions(
                    close = viewModel::closeAnswer,
                    retry = { viewModel.retryAnswer(answer.id) },
                    edit = { viewModel.editAnswer(answer.id, it); viewModel.closeAnswer() },
                    copy = { context.copyText(it); viewModel.showMessage("Copied") },
                    rewrite = { viewModel.rewriteExplanation(answer.id, it) },
                    delete = { viewModel.deleteAnswer(answer.id) },
                ),
            )
        } else if (showCards && state.selectedIds.isNotEmpty()) {
            SelectionBar(
                SelectionActions(
                    delete = viewModel::deleteSelection,
                    copy = viewModel::copySelection,
                    duplicate = viewModel::duplicateSelection,
                    solve = viewModel::solveSelection,
                    toText = viewModel::convertSelectionToText,
                    plot = viewModel::plotOnGraph,
                    recolor = viewModel::setInkColor,
                    clear = viewModel::clearSelection,
                ),
                palette,
            )
        }
    }

    if (atTop) Box(Modifier.align(Alignment.TopCenter).padding(top = topPadding, start = sidePadding, end = sidePadding)) { card() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.align(Alignment.BottomCenter).then(keyboard).fillMaxWidth().padding(start = sidePadding, end = sidePadding, bottom = bottomPadding),
    ) {
        if (showMessage) Message(viewModel, state, onAddKey)
        if (showCards && answer == null && state.selectedIds.isEmpty() && state.suggestionCount >= 2) {
            AppButton("Keep all ${state.suggestionCount} answers", viewModel::acceptAllAnswers, Modifier.softShadow(RoundedCornerShape(14.dp)).testTag("keep_all_answers"), ButtonLook.PAPER, AppIcons.Check)
        }
        if (!atTop) card()
    }
}
