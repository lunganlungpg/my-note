package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.ai.AiEndpoints
import com.example.calendar.CalendarDateUtil
import com.example.data.backup.NoteBackup
import com.example.render.InkPalette
import com.example.ui.aistudio.AiStudioScreen
import com.example.ui.calendar.CalendarNotesScreen
import com.example.ui.calligraphy.FontStudioScreen
import com.example.ui.canvas.CanvasScreen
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
        useTestServer(intent)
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
                    Screens(canvas, library, studio, calendar, onCanvasOpen = { canvasIsOpen = it }, onExit = ::finish)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        useTestServer(intent)
    }

    /** Only the QA build has a switch for this; see [AiEndpoints]. */
    private fun useTestServer(intent: Intent?) {
        if (BuildConfig.ALLOW_TEST_SERVER) intent?.getStringExtra("qa_ai_base")?.let(AiEndpoints::useTestServer)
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
    fun openCanvas() { stack = listOf(Screen.LIBRARY, Screen.CANVAS) }

    val settings by canvas.settings.collectAsStateWithLifecycle()
    val customFonts by canvas.customFonts.collectAsStateWithLifecycle()
    val fonts = remember(settings.activeCalligraphyFontId, settings.useCalligraphyFontForMath, customFonts) { canvas.pageFonts() }
    val palette = if (LocalIsDark.current && settings.darkPaper) InkPalette.DARK else InkPalette.LIGHT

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
    val restores by library.restores.collectAsStateWithLifecycle()
    LaunchedEffect(restores) { if (restores > 0) canvas.reloadOpenNote() }

    // Screens with their own back behaviour register after this one and win
    BackHandler(enabled = stack.size > 1, onBack = ::back)

    val holder = rememberSaveableStateHolder()
    Crossfade(current, label = "screens") { screen ->
        holder.SaveableStateProvider(screen.name) {
            when (screen) {
                Screen.LIBRARY -> NotesLibraryScreen(
                    library, fonts, palette,
                    onOpenNote = { canvas.loadNote(it); openCanvas() },
                    onNewNote = { canvas.createAndOpenNewNote(); openCanvas() },
                    onOpenToday = { canvas.openDailyNote(); openCanvas() },
                    onOpenCalendar = { open(Screen.CALENDAR) },
                    onOpenAiStudio = { open(Screen.AI_STUDIO) },
                    onOpenSettings = { open(Screen.SETTINGS) },
                    onSaveBackup = onSaveBackup,
                    onRestoreBackup = onRestoreBackup,
                )
                Screen.CANVAS -> CanvasScreen(
                    canvas,
                    onOpenLibrary = { stack = listOf(Screen.LIBRARY) },
                    onOpenCalendar = { open(Screen.CALENDAR) },
                    onOpenSettings = { open(Screen.SETTINGS) },
                    onOpenAiStudio = { open(Screen.AI_STUDIO) },
                    onOpenFontStudio = { open(Screen.FONTS) },
                )
                Screen.AI_STUDIO -> {
                    val state by canvas.uiState.collectAsStateWithLifecycle()
                    AiStudioScreen(
                        studio, state.currentPage, fonts, onBack = ::back,
                        onOpenSettings = { open(Screen.SETTINGS) },
                        onPutOnPage = { canvas.insertText(it); openCanvas() },
                    )
                }
                Screen.CALENDAR -> CalendarNotesScreen(
                    calendar, onBack = ::back,
                    onOpenDailyNote = { canvas.openDailyNote(it); openCanvas() },
                    onOpenNote = { canvas.loadNote(it); openCanvas() },
                    onCreateNoteForDate = { canvas.createAndOpenNoteForDate(it); openCanvas() },
                )
                Screen.SETTINGS -> Box(Modifier.fillMaxSize()) {
                    SettingsScreen(canvas, onBack = ::back, onOpenFontStudio = { open(Screen.FONTS) }, onSaveBackup = onSaveBackup, onRestoreBackup = onRestoreBackup)
                    LibraryMessageBar(library, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp))
                }
                Screen.FONTS -> FontStudioScreen(canvas, onBack = ::back)
            }
        }
    }
}
