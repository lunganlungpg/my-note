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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.HybridMathSolver
import com.example.ai.configureAppCheck
import com.example.calligraphy.CustomHandwritingFontRepository
import com.example.data.local.AppDatabase
import com.example.data.local.EncryptedSettingsRepository
import com.example.data.local.NoteRepository
import com.example.ui.canvas.CanvasScreen
import com.example.ui.library.NotesLibraryScreen
import com.example.ui.theme.LiveMathsNoteTheme
import com.example.ui.viewmodel.CanvasViewModel
import com.example.ui.viewmodel.NotesLibraryViewModel

private enum class AppScreen {
    CANVAS,
    LIBRARY,
}

class MainActivity : ComponentActivity() {

    private lateinit var canvasViewModel: CanvasViewModel
    private lateinit var libraryViewModel: NotesLibraryViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent BEFORE UI, ViewModels, or Firebase ops
        configureAppCheck(this, intent)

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

        setContent {
            LiveMathsNoteTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LiveMathsAppRoot(
                        canvasViewModel = canvasViewModel,
                        libraryViewModel = libraryViewModel,
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveMathsAppRoot(
    canvasViewModel: CanvasViewModel,
    libraryViewModel: NotesLibraryViewModel,
) {
    // Canvas-first launch; Back button in top toolbar opens Notes Library
    var currentScreen by rememberSaveable { mutableStateOf(AppScreen.CANVAS) }
    val canvasUiState by canvasViewModel.uiState.collectAsStateWithLifecycle()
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
                )
            }
        }
    }
}
