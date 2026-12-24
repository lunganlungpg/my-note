package com.example

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.calendar.CalendarDateUtil
import com.example.data.backup.NoteBackup
import com.example.render.InkPalette
import com.example.ui.aistudio.AiStudioScreen
import com.example.ui.calendar.CalendarNotesScreen
import com.example.ui.calligraphy.FontStudioScreen
import com.example.ui.canvas.CanvasScreen
import com.example.ui.components.AppFrame
import com.example.ui.components.Motion
import com.example.ui.components.Place
import com.example.ui.components.SheetPlaces
import com.example.ui.components.growingSheet
import com.example.ui.library.LibraryMessageBar
import com.example.ui.library.NotesLibraryScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.LiveMathsNoteTheme
import com.example.ui.theme.LocalIsDark
import com.example.ui.theme.isDarkTheme
import com.example.ui.viewmodel.AiStudioViewModel
import com.example.ui.viewmodel.CalendarNotesViewModel
import com.example.ui.viewmodel.CanvasViewModel
import com.example.ui.viewmodel.NotesLibraryViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val container: AppContainer get() = (application as LiveMathsApp).container

    private val factory by lazy {
        viewModelFactory {
            initializer { CanvasViewModel(applicationContext, container.notes, container.settings, container.fonts, container.solver, container.saveQueue) }
            initializer { NotesLibraryViewModel(container.notes, container.saveQueue, container.backup) }
            initializer { AiStudioViewModel(applicationContext, container.settings, container.studio) }
            initializer { CalendarNotesViewModel(container.notes) }
        }
    }
    private val canvas: CanvasViewModel by viewModels { factory }
    private val library: NotesLibraryViewModel by viewModels { factory }
    private val studio: AiStudioViewModel by viewModels { factory }
    private val calendar: CalendarNotesViewModel by viewModels { factory }

    private var canvasIsOpen = false

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Before the window is shown, or the area around the camera stays black. The colours follow with the theme below.
        enableEdgeToEdge()
        useSmoothestScreenMode()
        QaHooks.handle(intent, container, canvas::openLatestNote)
        setContent {
            val settings by canvas.settings.collectAsStateWithLifecycle()
            val dark = isDarkTheme(settings.themeMode)
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, 0x66000000) { dark },
                )
                onDispose { }
            }
            LiveMathsNoteTheme(settings.themeMode) {
                Surface(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                    // Before Android 9 a screen that opens gives the focus to the first thing that can have it. Without
                    // this speck that is a text field, and the keyboard comes up with every visit to the notes. It must
                    // not be around the screens: the back key would then first move the focus from a field to it.
                    Spacer(Modifier.wrapContentSize(Alignment.TopStart).size(1.dp).focusTarget())
                    Screens(canvas, library, studio, calendar, onCanvasOpen = { canvasIsOpen = it }, onExit = ::finish)
                }
            }
        }
    }

    /** Many phones show apps at 60 pictures a second unless asked. Ink follows the pen better at 90 or 120. */
    private fun useSmoothestScreenMode() {
        @Suppress("DEPRECATION")
        val screen = windowManager.defaultDisplay ?: return
        val now = screen.mode
        val best = screen.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate } ?: return
        if (best.modeId != now.modeId) window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        QaHooks.handle(intent, container, canvas::openLatestNote)
    }

    override fun onResume() {
        super.onResume()
        canvas.onAppResumed()
    }

    override fun onStop() {
        super.onStop()
        // In the app's own scope: it finishes even if this screen is closed right away
        container.scope.launch { container.saveQueue.flush() }
    }

    /**
     * Compose works out where the cursor goes from the last layout of the text. A key that comes before the next layout
     * is ready, on a real keyboard and a slow device, makes it fail with "offset is out of bounds". Nothing has changed
     * by then, so losing that one key is better than losing the app.
     */
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = try {
        super.dispatchKeyEvent(event)
    } catch (e: IllegalArgumentException) {
        if (e.message?.contains("out of bounds") != true) throw e
        Log.w("MainActivity", "A key came before the text was laid out", e)
        true
    }

    /** Shortcuts for tablets and Chromebooks with a keyboard. Text fields handle their own before this is asked. */
    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (canvasIsOpen && event.isCtrlPressed) {
            when (keyCode) {
                KeyEvent.KEYCODE_Z -> if (event.isShiftPressed) canvas.redo() else canvas.undo()
                KeyEvent.KEYCODE_Y -> canvas.redo()
                KeyEvent.KEYCODE_C -> canvas.copySelection()
                KeyEvent.KEYCODE_V -> canvas.paste()
                KeyEvent.KEYCODE_D -> canvas.duplicateSelection()
                KeyEvent.KEYCODE_A -> canvas.selectAll()
                KeyEvent.KEYCODE_ENTER -> canvas.solvePage()
                else -> return super.onKeyShortcut(keyCode, event)
            }
            return true
        }
        return super.onKeyShortcut(keyCode, event)
    }
}

private enum class Screen { LIBRARY, CANVAS, AI_STUDIO, CALENDAR, SETTINGS, FONTS }

private val Screen.place: Place?
    get() = when (this) {
        Screen.LIBRARY -> Place.NOTES
        Screen.CALENDAR -> Place.CALENDAR
        Screen.AI_STUDIO -> Place.ASSISTANT
        Screen.SETTINGS -> Place.SETTINGS
        Screen.CANVAS, Screen.FONTS -> null
    }

private val Place.screen: Screen
    get() = when (this) {
        Place.NOTES -> Screen.LIBRARY
        Place.CALENDAR -> Screen.CALENDAR
        Place.ASSISTANT -> Screen.AI_STUDIO
        Place.SETTINGS -> Screen.SETTINGS
    }

/** What lies on top: the desk with the bar of places, an open page, or the workshop for fonts. */
private enum class Layer { DESK, PAGE, FONTS }

/** Not the id of any note, so a new page comes up from below instead of growing out of a sheet. */
private const val NEW_NOTE = ""

/** The app opens on the last note, with the library behind it. */
@Composable
private fun Screens(
    canvas: CanvasViewModel,
    library: NotesLibraryViewModel,
    studio: AiStudioViewModel,
    calendar: CalendarNotesViewModel,
    onCanvasOpen: (Boolean) -> Unit,
    onExit: () -> Unit,
) {
    var stack by rememberSaveable { mutableStateOf(listOf(Screen.LIBRARY, Screen.CANVAS)) }
    val current = stack.last()
    fun open(screen: Screen) { stack = stack.filterNot { it == screen } + screen }
    fun back() { if (stack.size > 1) stack = stack.dropLast(1) else onExit() }
    fun go(place: Place) { stack = if (place == Place.NOTES) listOf(Screen.LIBRARY) else stack.filter { it == Screen.LIBRARY || it == Screen.CANVAS } + place.screen }

    val settings by canvas.settings.collectAsStateWithLifecycle()
    val customFonts by canvas.customFonts.collectAsStateWithLifecycle()
    val fonts = remember(settings.activeCalligraphyFontId, settings.useCalligraphyFontForMath, customFonts) { canvas.pageFonts() }
    val palette = if (LocalIsDark.current && settings.darkPaper) InkPalette.DARK else InkPalette.LIGHT

    // The sheet a page grows out of: the one that was tapped, later the one of the open note
    val places = remember { SheetPlaces() }
    var tapped by remember { mutableStateOf<String?>(null) }
    fun openCanvas(from: String = NEW_NOTE) {
        tapped = from
        stack = listOf(Screen.LIBRARY, Screen.CANVAS)
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let { library.saveBackup(context, it) } }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { library.restoreBackup(context, it) } }
    val noFilesApp = "This device has no app for choosing files."
    val onSaveBackup = { runCatching { saveBackup.launch(NoteBackup.suggestedFileName(CalendarDateUtil.todayKey())) }.onFailure { library.say(noFilesApp) }; Unit }
    val onRestoreBackup = { runCatching { openBackup.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }.onFailure { library.say(noFilesApp) }; Unit }

    LaunchedEffect(current) {
        onCanvasOpen(current == Screen.CANVAS)
        // The note may have been renamed, deleted or restored from another screen in the meantime
        if (current == Screen.CANVAS) canvas.refreshOpenNote() else canvas.saveNow()
    }
    // The notes are read once in the background, so their sheets are there the moment someone looks for them
    LaunchedEffect(library) {
        delay(900)
        library.uiState.first { it.isLoaded }.notes.take(8).forEach { library.preview(it) }
    }
    val restores by library.restores.collectAsStateWithLifecycle()
    LaunchedEffect(restores) { if (restores > 0) canvas.reloadOpenNote() }

    // Screens with their own back behaviour register after this one and win
    BackHandler(enabled = stack.size > 1, onBack = ::back)

    val holder = rememberSaveableStateHolder()
    // Only offered where there is a page to go back to; the bar leads everywhere else
    val backToPage: (() -> Unit)? = if (Screen.CANVAS in stack) ::back else null

    val desk: @Composable (Screen) -> Unit = { screen ->
        AppFrame(screen.place ?: Place.NOTES, ::go, onNew = { canvas.createAndOpenNewNote(); openCanvas() }) {
            AnimatedContent(
                screen,
                transitionSpec = {
                    val way = if ((targetState.place?.ordinal ?: 0) > (initialState.place?.ordinal ?: 0)) 1 else -1
                    (fadeIn(tween(190, delayMillis = 40)) + slideInHorizontally(Motion.soft()) { way * it / 16 }) togetherWith fadeOut(tween(90))
                },
                label = "places",
            ) { shown ->
                holder.SaveableStateProvider(shown.name) {
                    when (shown) {
                        Screen.CALENDAR -> CalendarNotesScreen(
                            calendar, onBack = backToPage,
                            onOpenDailyNote = { canvas.openDailyNote(it); openCanvas() },
                            onOpenNote = { canvas.loadNote(it); openCanvas() },
                            onCreateNoteForDate = { canvas.createAndOpenNoteForDate(it); openCanvas() },
                        )
                        Screen.AI_STUDIO -> {
                            val state by canvas.uiState.collectAsStateWithLifecycle()
                            AiStudioScreen(
                                studio, state.currentPage, fonts, onBack = backToPage,
                                onOpenSettings = { go(Place.SETTINGS) },
                                onPutOnPage = { canvas.insertText(it); openCanvas() },
                            )
                        }
                        Screen.SETTINGS -> Box(Modifier.fillMaxSize()) {
                            SettingsScreen(canvas, onBack = backToPage, onOpenFontStudio = { open(Screen.FONTS) }, onSaveBackup = onSaveBackup, onRestoreBackup = onRestoreBackup)
                            LibraryMessageBar(library, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp))
                        }
                        else -> NotesLibraryScreen(
                            library, fonts, palette,
                            onOpenNote = { canvas.loadNote(it); openCanvas(from = it) },
                            onNewNote = { canvas.createAndOpenNewNote(); openCanvas() },
                            onOpenToday = { canvas.openDailyNote(); openCanvas() },
                            onSaveBackup = onSaveBackup,
                            onRestoreBackup = onRestoreBackup,
                            places = places,
                        )
                    }
                }
            }
        }
    }

    // The desk keeps showing its last place while a page grows over it
    var lastPlace by rememberSaveable { mutableStateOf(Screen.LIBRARY) }
    if (current.place != null) lastPlace = current
    val layer = when (current) { Screen.CANVAS -> Layer.PAGE; Screen.FONTS -> Layer.FONTS; else -> Layer.DESK }
    AnimatedContent(
        layer,
        transitionSpec = {
            // Pages and the font workshop always lie above the desk, coming and going
            when {
                targetState == Layer.FONTS -> ContentTransform(slideInHorizontally(Motion.soft()) { it / 5 } + fadeIn(tween(180)), fadeOut(tween(1, delayMillis = 220)), 2f, null)
                initialState == Layer.FONTS -> ContentTransform(EnterTransition.None, slideOutHorizontally(tween(200)) { it / 5 } + fadeOut(tween(180)), 0f, null)
                else -> ContentTransform(EnterTransition.None, ExitTransition.None, if (targetState == Layer.PAGE) 1f else 0f, null)
            }
        },
        label = "layers",
    ) { shown ->
        when (shown) {
            Layer.DESK -> {
                // Holds the desk in place until the page covers it
                val here = transition.animateFloat({ tween(420) }, label = "desk") { if (it == EnterExitState.Visible) 1f else 0f }
                Box(Modifier.graphicsLayer { alpha = 0.55f + 0.45f * here.value }) { desk(if (current.place != null) current else lastPlace) }
            }
            Layer.PAGE -> {
                val grown = transition.animateFloat({ Motion.soft() }, label = "page") { if (it == EnterExitState.Visible) 1f else 0f }
                Box(Modifier.growingSheet(open = { grown.value }, from = { places[tapped ?: canvas.uiState.value.noteId] })) {
                    holder.SaveableStateProvider(Screen.CANVAS.name) {
                        CanvasScreen(
                            canvas,
                            onOpenLibrary = { tapped = null; go(Place.NOTES) },
                            onOpenCalendar = { open(Screen.CALENDAR) },
                            onOpenSettings = { open(Screen.SETTINGS) },
                            onOpenAiStudio = { open(Screen.AI_STUDIO) },
                            onOpenFontStudio = { open(Screen.FONTS) },
                        )
                    }
                }
            }
            Layer.FONTS -> holder.SaveableStateProvider(Screen.FONTS.name) { FontStudioScreen(canvas, onBack = ::back) }
        }
    }
}
