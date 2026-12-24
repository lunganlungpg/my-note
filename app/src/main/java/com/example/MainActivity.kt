package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.HybridMathSolver
import com.example.calligraphy.CustomHandwritingFontRepository
import com.example.data.local.AppDatabase
import com.example.data.local.EncryptedSettingsRepository
import com.example.data.local.NoteRepository
import com.example.ui.aistudio.AiStudioScreen
import com.example.ui.calendar.CalendarNotesScreen
import com.example.ui.canvas.CanvasScreen
import com.example.ui.library.NotesLibraryScreen
import com.example.ui.settings.SettingsDialog
import com.example.ui.theme.LiveMathsNoteTheme
import com.example.ui.viewmodel.AiStudioViewModel
import com.example.ui.viewmodel.CalendarNotesViewModel
import com.example.ui.viewmodel.CanvasViewModel
import com.example.ui.viewmodel.NotesLibraryViewModel

private enum class AppScreen {
    CANVAS,
    LIBRARY,
    AI_STUDIO,
    CALENDAR,
}

class MainActivity : ComponentActivity() {

    private lateinit var canvasViewModel: CanvasViewModel
    private lateinit var libraryViewModel: NotesLibraryViewModel
    private lateinit var aiStudioViewModel: AiStudioViewModel
    private lateinit var calendarViewModel: CalendarNotesViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        val db = AppDatabase.getInstance(applicationContext)
        val noteRepository = NoteRepository(db.noteDao())
        val settingsRepository = EncryptedSettingsRepository(applicationContext)
        val customFontRepository = CustomHandwritingFontRepository(applicationContext)
        val mathSolver = HybridMathSolver()

        canvasViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return CanvasViewModel(
                        appContext = applicationContext,
                        noteRepository = noteRepository,
                        settingsRepository = settingsRepository,
                        customFontRepository = customFontRepository,
                        mathSolver = mathSolver,
                    ) as T
                }
            },
        )[CanvasViewModel::class.java]

        libraryViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return NotesLibraryViewModel(noteRepository) as T
                }
            },
        )[NotesLibraryViewModel::class.java]

        aiStudioViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return AiStudioViewModel(
                        appContext = applicationContext,
                        settingsRepository = settingsRepository,
                    ) as T
                }
            },
        )[AiStudioViewModel::class.java]

        calendarViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return CalendarNotesViewModel(noteRepository) as T
                }
            },
        )[CalendarNotesViewModel::class.java]

        setContent {
            LiveMathsNoteTheme {
                @OptIn(ExperimentalComposeUiApi::class)
                Surface(modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                    LiveMathsAppRoot(
                        canvasViewModel = canvasViewModel,
                        libraryViewModel = libraryViewModel,
                        aiStudioViewModel = aiStudioViewModel,
                        calendarViewModel = calendarViewModel,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::canvasViewModel.isInitialized) {
            canvasViewModel.onAppResumed()
        }
    }
}

@Composable
private fun LiveMathsAppRoot(
    canvasViewModel: CanvasViewModel,
    libraryViewModel: NotesLibraryViewModel,
    aiStudioViewModel: AiStudioViewModel,
    calendarViewModel: CalendarNotesViewModel,
) {
    // Canvas-first launch; Back button opens Notes Library; Sparkle opens AI Studio; Calendar opens Daily Notes
    var currentScreen by rememberSaveable { mutableStateOf(AppScreen.CANVAS) }
    var aiReturnScreen by rememberSaveable { mutableStateOf(AppScreen.CANVAS) }
    var calendarReturnScreen by rememberSaveable { mutableStateOf(AppScreen.CANVAS) }
    var showStudioSettings by remember { mutableStateOf(false) }

    val canvasUiState by canvasViewModel.uiState.collectAsStateWithLifecycle()
    val settings by canvasViewModel.settings.collectAsStateWithLifecycle()
    val customFonts by canvasViewModel.customFonts.collectAsStateWithLifecycle()

    Crossfade(
        targetState = currentScreen,
        label = "screen_crossfade",
    ) { screen ->
        when (screen) {
            AppScreen.CANVAS -> {
                CanvasScreen(
                    viewModel = canvasViewModel,
                    onOpenLibrary = { currentScreen = AppScreen.LIBRARY },
                    onOpenAiStudio = {
                        aiReturnScreen = AppScreen.CANVAS
                        currentScreen = AppScreen.AI_STUDIO
                    },
                    onOpenCalendar = {
                        calendarReturnScreen = AppScreen.CANVAS
                        currentScreen = AppScreen.CALENDAR
                    },
                )
            }
            AppScreen.LIBRARY -> {
                NotesLibraryScreen(
                    viewModel = libraryViewModel,
                    activeNoteId = canvasUiState.noteId,
                    customFonts = customFonts,
                    onSelectNote = { noteId ->
                        canvasViewModel.loadNote(noteId)
                        currentScreen = AppScreen.CANVAS
                    },
                    onCreateNote = {
                        canvasViewModel.createAndOpenNewNote()
                        currentScreen = AppScreen.CANVAS
                    },
                    onBackToCanvas = {
                        // Reload latest note if active note was deleted while in library
                        if (canvasUiState.noteId.isNotEmpty()) {
                            canvasViewModel.loadNote(canvasUiState.noteId)
                        } else {
                            canvasViewModel.loadOrCreateLatestNote()
                        }
                        currentScreen = AppScreen.CANVAS
                    },
                    onOpenAiStudio = {
                        aiReturnScreen = AppScreen.LIBRARY
                        currentScreen = AppScreen.AI_STUDIO
                    },
                    onOpenCalendar = {
                        calendarReturnScreen = AppScreen.LIBRARY
                        currentScreen = AppScreen.CALENDAR
                    },
                    onOpenTodayDailyNote = {
                        canvasViewModel.openDailyNote()
                        currentScreen = AppScreen.CANVAS
                    },
                )
            }
            AppScreen.AI_STUDIO -> {
                AiStudioScreen(
                    viewModel = aiStudioViewModel,
                    currentNotePage = canvasUiState.currentPage,
                    customFonts = customFonts,
                    onBack = { currentScreen = aiReturnScreen },
                    onOpenSettings = { showStudioSettings = true },
                )
            }
            AppScreen.CALENDAR -> {
                CalendarNotesScreen(
                    viewModel = calendarViewModel,
                    onBack = { currentScreen = calendarReturnScreen },
                    onOpenDailyNote = { dateKey ->
                        canvasViewModel.openDailyNote(dateKey)
                        currentScreen = AppScreen.CANVAS
                    },
                    onOpenNote = { noteId ->
                        canvasViewModel.loadNote(noteId)
                        currentScreen = AppScreen.CANVAS
                    },
                    onCreateNoteForDate = { dateKey ->
                        canvasViewModel.createAndOpenNoteForDate(dateKey)
                        currentScreen = AppScreen.CANVAS
                    },
                )
            }
        }
    }

    if (showStudioSettings) {
        SettingsDialog(
            settings = settings,
            currentPaperStyle = canvasUiState.paperStyle,
            connectionTestState = canvasUiState.connectionTestState,
            scanningProviderId = canvasUiState.scanningProviderId,
            onDismiss = { showStudioSettings = false },
            onSaveSettings = { updated -> canvasViewModel.updateSettings { updated } },
            onSelectPaperStyle = canvasViewModel::setPaperStyle,
            onAutoPairKey = canvasViewModel::autoPairApiKey,
            onSelectActiveProvider = canvasViewModel::selectActiveProvider,
            onSelectModelForProvider = canvasViewModel::selectModelForProvider,
            onSelectAllFreeForProvider = canvasViewModel::selectAllFreeModelsForProvider,
            onScanModelsForProvider = canvasViewModel::scanModelsForProvider,
            onRemovePairedProvider = canvasViewModel::removePairedProvider,
            onResetConnectionTest = canvasViewModel::resetConnectionTestState,
            onOpenFontStudio = {
                showStudioSettings = false
                currentScreen = AppScreen.CANVAS
            },
        )
    }
}
