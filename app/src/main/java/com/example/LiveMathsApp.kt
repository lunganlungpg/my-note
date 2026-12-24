package com.example

import android.app.Application
import android.content.Context
import com.example.ai.AiClient
import com.example.ai.AiStudioClient
import com.example.ai.HybridMathSolver
import com.example.ai.MathSolverEngine
import com.example.calligraphy.CustomHandwritingFontRepository
import com.example.data.PageSaveQueue
import com.example.data.backup.NoteBackup
import com.example.data.local.AppDatabase
import com.example.data.local.EncryptedSettingsRepository
import com.example.data.local.NoteRepository
import com.example.model.PageSpace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class LiveMathsApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}

/** Everything that lives as long as the app itself, created once and shared by all screens. */
class AppContainer(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val database = AppDatabase.getInstance(context)
    val settings = EncryptedSettingsRepository(context)
    val fonts = CustomHandwritingFontRepository(context)
    val notes = NoteRepository(
        noteDao = database.noteDao(),
        recoveryDir = File(context.filesDir, "recovery"),
        legacyScale = 1f / PageSpace.baseScale(context.resources.displayMetrics.density),
    )
    val saveQueue = PageSaveQueue(notes::savePage, scope)
    val backup = NoteBackup(database.noteDao(), notes, fonts)

    private val aiClient = AiClient()
    val solver: MathSolverEngine = HybridMathSolver(aiClient)
    val studio = AiStudioClient(aiClient)

    init {
        scope.launch { runCatching { notes.purgeExpiredTrash() } }
    }
}
