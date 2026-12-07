package com.example.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ChatHistoryTurn
import com.example.ai.ChatRolePreset
import com.example.ai.DeepResearchPollResult
import com.example.ai.GeminiChatModel
import com.example.ai.GeminiChatResult
import com.example.ai.GeminiImageResult
import com.example.ai.GeminiStudioClient
import com.example.ai.ResearchCitation
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.data.local.EncryptedSettingsRepository
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CustomHandwritingFont
import com.example.model.NotePageData
import com.example.model.SolveState
import com.example.ui.canvas.PageViewportLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

enum class AiStudioTab(val label: String) {
    CHAT("Chat"),
    IMAGE("Image Studio"),
    RESEARCH("Deep Research"),
}

data class StudioChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val modelUsed: String? = null,
    val latencyMs: Long? = null,
    val imagePreview: Bitmap? = null,
    val imageBase64Jpeg: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class GeneratedImageEntry(
    val id: String = UUID.randomUUID().toString(),
    val prompt: String,
    val isEdit: Boolean,
    val bitmap: Bitmap,
    val caption: String,
    val latencyMs: Long,
    val createdAtMs: Long = System.currentTimeMillis(),
)

enum class ResearchRunStatus {
    IDLE,
    STARTING,
    IN_PROGRESS,
    COMPLETED,
    FAILED,
    CANCELLED,
}

data class AiStudioUiState(
    val activeTab: AiStudioTab = AiStudioTab.CHAT,
    // Chat
    val selectedRole: ChatRolePreset = ChatRolePreset.MATH_TUTOR,
    val selectedModel: GeminiChatModel = GeminiChatModel.HYDROGEN,
    val chatMessages: List<StudioChatMessage> = emptyList(),
    val attachedChatBitmap: Bitmap? = null,
    val attachedChatLabel: String? = null,
    val isSendingChat: Boolean = false,
    val chatError: String? = null,
    // Image Studio (gemini-nano-banana-2.1)
    val imageSourceBitmap: Bitmap? = null,
    val imageSourceLabel: String? = null,
    val generatedImages: List<GeneratedImageEntry> = emptyList(),
    val selectedGeneratedImageId: String? = null,
    val isGeneratingImage: Boolean = false,
    val imageError: String? = null,
    // Deep Research (deep-research-preview-04-2026)
    val researchQuery: String = "",
    val researchInteractionId: String? = null,
    val researchStatus: ResearchRunStatus = ResearchRunStatus.IDLE,
    val researchElapsedSeconds: Int = 0,
    val researchProgressNotes: List<String> = emptyList(),
    val researchReport: String = "",
    val researchCitations: List<ResearchCitation> = emptyList(),
    val researchError: String? = null,
    // Transient feedback
    val snackbarMessage: String? = null,
) {
    val selectedGeneratedImage: GeneratedImageEntry?
        get() = generatedImages.firstOrNull { it.id == selectedGeneratedImageId }
            ?: generatedImages.firstOrNull()
}

class AiStudioViewModel(
    private val appContext: Context,
    private val settingsRepository: EncryptedSettingsRepository,
    private val studioClient: GeminiStudioClient = GeminiStudioClient(),
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settings

    private val _uiState = MutableStateFlow(AiStudioUiState())
    val uiState: StateFlow<AiStudioUiState> = _uiState.asStateFlow()

    private var chatJob: Job? = null
    private var imageJob: Job? = null
    private var researchJob: Job? = null
    private var researchTimerJob: Job? = null

    fun selectTab(tab: AiStudioTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun showMessage(msg: String) {
        _uiState.update { it.copy(snackbarMessage = msg) }
    }

    private fun resolveGeminiKeyAndFallback(): Pair<String, String?> {
        val current = settings.value
        val geminiProvider = current.pairedProviders.firstOrNull {
            it.provider == AiProviderType.GOOGLE_GEMINI && it.apiKey.isNotBlank()
        }
        if (geminiProvider != null) {
            return geminiProvider.apiKey.trim() to geminiProvider.accuracyModelId.ifBlank { geminiProvider.fastModelId }
        }
        val legacyKey = current.customApiKey.trim()
        if (legacyKey.startsWith("AIza")) {
            return legacyKey to current.defaultModel.modelId
        }
        return "" to null
    }

    fun hasGeminiKey(): Boolean = resolveGeminiKeyAndFallback().first.isNotEmpty()

    // --- 1. Multi-Turn Gemini Chatbot ---

    fun selectChatRole(role: ChatRolePreset) {
        _uiState.update {
            it.copy(
                selectedRole = role,
                selectedModel = role.suggestedModel,
                chatError = null,
            )
        }
    }

    fun selectChatModel(model: GeminiChatModel) {
        _uiState.update { it.copy(selectedModel = model, chatError = null) }
    }

    fun attachNotePageToChat(
        page: NotePageData?,
        customFonts: List<CustomHandwritingFont>,
        useCalligraphyForMath: Boolean,
        activeCalligraphyFontId: String,
    ) {
        if (page == null || (page.strokes.isEmpty() && page.mathRegions.isEmpty() && page.calligraphyItems.isEmpty())) {
            showMessage("Current note page is empty — write something first.")
            return
        }
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.Default) {
                renderNotePageSnapshot(
                    context = appContext,
                    page = page,
                    customFonts = customFonts,
                    mathFontId = if (useCalligraphyForMath) activeCalligraphyFontId else BuiltinCalligraphyFont.CAVEAT.id,
                )
            }
            if (bmp != null) {
                _uiState.update {
                    it.copy(
                        attachedChatBitmap = bmp,
                        attachedChatLabel = "Page ${page.pageIndex + 1} snapshot",
                        chatError = null,
                    )
                }
            }
        }
    }

    fun clearChatAttachment() {
        _uiState.update { it.copy(attachedChatBitmap = null, attachedChatLabel = null) }
    }

    fun clearChatConversation() {
        chatJob?.cancel()
        _uiState.update {
            it.copy(
                chatMessages = emptyList(),
                isSendingChat = false,
                chatError = null,
                attachedChatBitmap = null,
                attachedChatLabel = null,
            )
        }
    }

    fun sendChatMessage(rawText: String) {
        val text = rawText.trim()
        val state = _uiState.value
        if (text.isEmpty() && state.attachedChatBitmap == null) return
        if (state.isSendingChat) return

        val (apiKey, fallbackModel) = resolveGeminiKeyAndFallback()
        if (apiKey.isEmpty()) {
            _uiState.update {
                it.copy(chatError = "Pair a Google Gemini API key in Settings to chat with Gemini.")
            }
            return
        }

        val attachmentBmp = state.attachedChatBitmap
        val promptText = text.ifEmpty { "Please inspect my attached handwritten note page and help me with it." }

        chatJob?.cancel()
        chatJob = viewModelScope.launch {
            val encodedImg = attachmentBmp?.let { bmp ->
                withContext(Dispatchers.Default) {
                    GeminiStudioClient.encodeBitmapToBase64Jpeg(bmp, maxDim = 1280, quality = 85)
                }
            }

            val userMsg = StudioChatMessage(
                isUser = true,
                text = promptText,
                imagePreview = attachmentBmp,
                imageBase64Jpeg = encodedImg,
            )

            val updatedMessages = _uiState.value.chatMessages + userMsg
            _uiState.update {
                it.copy(
                    chatMessages = updatedMessages,
                    attachedChatBitmap = null,
                    attachedChatLabel = null,
                    isSendingChat = true,
                    chatError = null,
                )
            }

            // Build full multi-turn history (keep last 20 turns for fast context)
            val historyTurns = updatedMessages.takeLast(20).map { msg ->
                ChatHistoryTurn(
                    isUser = msg.isUser,
                    text = msg.text,
                    imageBase64Jpeg = msg.imageBase64Jpeg,
                )
            }

            val activeRole = _uiState.value.selectedRole
            val activeModel = _uiState.value.selectedModel

            when (val res = studioClient.sendChatTurn(
                apiKey = apiKey,
                modelId = activeModel.modelId,
                fallbackModelId = fallbackModel,
                systemInstruction = activeRole.systemInstruction,
                history = historyTurns,
            )) {
                is GeminiChatResult.Success -> {
                    val assistantMsg = StudioChatMessage(
                        isUser = false,
                        text = res.replyText,
                        modelUsed = res.modelUsed,
                        latencyMs = res.latencyMs,
                    )
                    _uiState.update {
                        it.copy(
                            chatMessages = it.chatMessages + assistantMsg,
                            isSendingChat = false,
                        )
                    }
                }
                is GeminiChatResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isSendingChat = false,
                            chatError = res.message,
                        )
                    }
                }
            }
        }
    }

    // --- 2. Image Creation & Editing (gemini-nano-banana-2.1) ---

    fun loadImageSourceFromUri(uri: Uri) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }.getOrNull()
            }
            if (bmp != null) {
                _uiState.update {
                    it.copy(
                        imageSourceBitmap = bmp,
                        imageSourceLabel = "Selected photo",
                        imageError = null,
                    )
                }
            } else {
                showMessage("Could not load selected image")
            }
        }
    }

    fun useNotePageAsImageSource(
        page: NotePageData?,
        customFonts: List<CustomHandwritingFont>,
        useCalligraphyForMath: Boolean,
        activeCalligraphyFontId: String,
    ) {
        if (page == null || (page.strokes.isEmpty() && page.mathRegions.isEmpty() && page.calligraphyItems.isEmpty())) {
            showMessage("Current note page is empty — sketch or write something first.")
            return
        }
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.Default) {
                renderNotePageSnapshot(
                    context = appContext,
                    page = page,
                    customFonts = customFonts,
                    mathFontId = if (useCalligraphyForMath) activeCalligraphyFontId else BuiltinCalligraphyFont.CAVEAT.id,
                )
            }
            if (bmp != null) {
                _uiState.update {
                    it.copy(
                        imageSourceBitmap = bmp,
                        imageSourceLabel = "Note Page ${page.pageIndex + 1}",
                        imageError = null,
                    )
                }
            }
        }
    }

    fun clearImageSource() {
        _uiState.update { it.copy(imageSourceBitmap = null, imageSourceLabel = null) }
    }

    fun selectGeneratedImage(id: String) {
        _uiState.update { it.copy(selectedGeneratedImageId = id) }
    }

    fun useSelectedResultAsEditSource() {
        val current = _uiState.value.selectedGeneratedImage ?: return
        _uiState.update {
            it.copy(
                imageSourceBitmap = current.bitmap,
                imageSourceLabel = "Editing previous result",
                imageError = null,
            )
        }
        showMessage("Loaded image as edit input — type your edit prompt")
    }

    fun generateOrEditImage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || _uiState.value.isGeneratingImage) return

        val (apiKey, _) = resolveGeminiKeyAndFallback()
        if (apiKey.isEmpty()) {
            _uiState.update {
                it.copy(imageError = "Pair a Google Gemini API key in Settings to use Image Studio.")
            }
            return
        }

        val inputBmp = _uiState.value.imageSourceBitmap
        imageJob?.cancel()
        imageJob = viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingImage = true, imageError = null) }
            when (val res = studioClient.generateOrEditImage(apiKey, prompt, inputBmp)) {
                is GeminiImageResult.Success -> {
                    val entry = GeneratedImageEntry(
                        prompt = prompt,
                        isEdit = inputBmp != null,
                        bitmap = res.bitmap,
                        caption = res.captionText,
                        latencyMs = res.latencyMs,
                    )
                    _uiState.update {
                        it.copy(
                            generatedImages = (listOf(entry) + it.generatedImages).take(12),
                            selectedGeneratedImageId = entry.id,
                            isGeneratingImage = false,
                        )
                    }
                }
                is GeminiImageResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isGeneratingImage = false,
                            imageError = res.message,
                        )
                    }
                }
            }
        }
    }

    fun saveSelectedImageToUri(uri: Uri) {
        val entry = _uiState.value.selectedGeneratedImage ?: return
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openOutputStream(uri)?.use { out ->
                        entry.bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                        out.flush()
                    } ?: error("Cannot open output stream")
                }
            }
            saved.onSuccess {
                showMessage("Saved image as PNG")
            }.onFailure { err ->
                showMessage(err.localizedMessage ?: "Failed to save image")
            }
        }
    }

    suspend fun createShareUriForSelectedImage(): Result<Uri> = withContext(Dispatchers.IO) {
        val entry = _uiState.value.selectedGeneratedImage
            ?: return@withContext Result.failure(IllegalStateException("No generated image selected"))
        runCatching {
            val dir = File(appContext.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, "LiveMaths_AI_${entry.id.take(8)}.png")
            FileOutputStream(file).use { out ->
                entry.bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
            }
            FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
        }
    }

    // --- 3. Autonomous Deep Research (deep-research-preview-04-2026) ---

    fun startDeepResearch(rawQuery: String) {
        val query = rawQuery.trim()
        if (query.isEmpty()) return

        val (apiKey, _) = resolveGeminiKeyAndFallback()
        if (apiKey.isEmpty()) {
            _uiState.update {
                it.copy(researchError = "Pair a Google Gemini API key in Settings to run Autonomous Deep Research.")
            }
            return
        }

        cancelDeepResearch(silent = true)

        _uiState.update {
            it.copy(
                researchQuery = query,
                researchInteractionId = null,
                researchStatus = ResearchRunStatus.STARTING,
                researchElapsedSeconds = 0,
                researchProgressNotes = listOf("Launching deep-research-preview-04-2026 via Interactions API…"),
                researchReport = "",
                researchCitations = emptyList(),
                researchError = null,
            )
        }

        researchTimerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000L)
                val st = _uiState.value.researchStatus
                if (st == ResearchRunStatus.STARTING || st == ResearchRunStatus.IN_PROGRESS) {
                    _uiState.update { it.copy(researchElapsedSeconds = it.researchElapsedSeconds + 1) }
                } else {
                    break
                }
            }
        }

        researchJob = viewModelScope.launch {
            try {
                when (val started = studioClient.startDeepResearch(apiKey, query)) {
                    is DeepResearchPollResult.Error -> {
                        researchTimerJob?.cancel()
                        _uiState.update {
                            it.copy(
                                researchStatus = ResearchRunStatus.FAILED,
                                researchError = started.message,
                            )
                        }
                        return@launch
                    }
                    is DeepResearchPollResult.Success -> {
                        val initial = started.snapshot
                        applyResearchSnapshot(initial)
                        if (isTerminalStatus(initial.status)) {
                            researchTimerJob?.cancel()
                            return@launch
                        }

                        val interactionId = initial.interactionId
                        if (interactionId.isBlank()) {
                            researchTimerJob?.cancel()
                            _uiState.update {
                                it.copy(
                                    researchStatus = ResearchRunStatus.FAILED,
                                    researchError = "Interactions API did not return a research session ID.",
                                )
                            }
                            return@launch
                        }

                        var consecutiveErrors = 0
                        while (isActive) {
                            delay(3000L)
                            when (val polled = studioClient.pollDeepResearch(apiKey, interactionId)) {
                                is DeepResearchPollResult.Success -> {
                                    consecutiveErrors = 0
                                    applyResearchSnapshot(polled.snapshot)
                                    if (isTerminalStatus(polled.snapshot.status)) {
                                        researchTimerJob?.cancel()
                                        break
                                    }
                                }
                                is DeepResearchPollResult.Error -> {
                                    consecutiveErrors++
                                    if (consecutiveErrors >= 4) {
                                        researchTimerJob?.cancel()
                                        _uiState.update {
                                            it.copy(
                                                researchStatus = ResearchRunStatus.FAILED,
                                                researchError = polled.message,
                                            )
                                        }
                                        break
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun cancelDeepResearch(silent: Boolean = false) {
        researchJob?.cancel()
        researchTimerJob?.cancel()
        researchJob = null
        researchTimerJob = null
        if (!silent) {
            _uiState.update {
                if (it.researchStatus == ResearchRunStatus.STARTING || it.researchStatus == ResearchRunStatus.IN_PROGRESS) {
                    it.copy(researchStatus = ResearchRunStatus.CANCELLED)
                } else {
                    it
                }
            }
        }
    }

    private fun isTerminalStatus(status: String): Boolean {
        return status in setOf("completed", "failed", "cancelled", "canceled")
    }

    private fun applyResearchSnapshot(snapshot: com.example.ai.DeepResearchSnapshot) {
        val mappedStatus = when (snapshot.status) {
            "completed" -> ResearchRunStatus.COMPLETED
            "failed" -> ResearchRunStatus.FAILED
            "cancelled", "canceled" -> ResearchRunStatus.CANCELLED
            else -> ResearchRunStatus.IN_PROGRESS
        }
        val mergedProgress = if (snapshot.progressNotes.isNotEmpty()) {
            snapshot.progressNotes
        } else if (mappedStatus == ResearchRunStatus.IN_PROGRESS) {
            listOf("Research agent is autonomously searching sources and synthesizing cited findings…")
        } else {
            _uiState.value.researchProgressNotes
        }

        _uiState.update {
            it.copy(
                researchInteractionId = snapshot.interactionId.ifBlank { it.researchInteractionId },
                researchStatus = mappedStatus,
                researchProgressNotes = mergedProgress,
                researchReport = snapshot.reportText.ifBlank { it.researchReport },
                researchCitations = if (snapshot.citations.isNotEmpty()) snapshot.citations else it.researchCitations,
                researchError = snapshot.errorMessage,
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        chatJob?.cancel()
        imageJob?.cancel()
        researchJob?.cancel()
        researchTimerJob?.cancel()
    }

    companion object {
        /**
         * Renders the current note page's handwritten strokes, calligraphy, and solved math/matrices
         * into a clean crisp white JPEG-ready Bitmap so users can send their page to Gemini Chat or Image Studio.
         */
        fun renderNotePageSnapshot(
            context: Context,
            page: NotePageData,
            customFonts: List<CustomHandwritingFont>,
            mathFontId: String,
        ): Bitmap? {
            val regions = page.mathRegions.filter {
                it.state == SolveState.ACCEPTED || it.state == SolveState.PREVIEW
            }
            if (page.strokes.isEmpty() && regions.isEmpty() && page.calligraphyItems.isEmpty()) return null

            val bounds = RectF()
            var initialized = false
            fun include(r: RectF) {
                if (!initialized) {
                    bounds.set(r)
                    initialized = true
                } else {
                    bounds.union(r)
                }
            }
            page.strokes.forEach { include(it.bounds) }
            regions.forEach { include(it.estimatedAnswerBounds()) }
            page.calligraphyItems.forEach { include(it.estimatedBounds()) }
            if (!initialized) return null

            val pad = 42f
            val srcW = max(bounds.width() + pad * 2f, 320f)
            val srcH = max(bounds.height() + pad * 2f, 240f)
            val maxOut = 1024f
            val scale = min(maxOut / max(srcW, srcH), 1.4f)
            val outW = (srcW * scale).toInt().coerceIn(240, 1024)
            val outH = (srcH * scale).toInt().coerceIn(200, 1024)

            val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)

            canvas.save()
            canvas.translate((pad - bounds.left) * scale, (pad - bounds.top) * scale)
            canvas.scale(scale, scale)

            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            for (stroke in page.strokes) {
                strokePaint.color = stroke.color
                strokePaint.strokeWidth = stroke.width
                val pts = stroke.points
                if (pts.size == 1) {
                    canvas.drawPoint(pts[0].x, pts[0].y, strokePaint)
                } else if (pts.size > 1) {
                    val path = Path()
                    path.moveTo(pts[0].x, pts[0].y)
                    for (i in 1 until pts.size) {
                        val prev = pts[i - 1]
                        val curr = pts[i]
                        path.quadTo(prev.x, prev.y, (prev.x + curr.x) * 0.5f, (prev.y + curr.y) * 0.5f)
                    }
                    path.lineTo(pts.last().x, pts.last().y)
                    canvas.drawPath(path, strokePaint)
                }
            }

            for (item in page.calligraphyItems) {
                CalligraphyFontRenderer.drawStyledText(
                    canvas = canvas,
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

            for (region in regions) {
                val layout = PageViewportLayout.computeMathRegionLayout(
                    context = context,
                    region = region,
                    mathFontId = mathFontId,
                    customFonts = customFonts,
                    pageWidthPx = 0f,
                    pageHeightPx = 0f,
                    density = 2f,
                )
                val inkColor = if (region.state == SolveState.ACCEPTED) 0xFF1A1A1A.toInt() else 0xFF666666.toInt()
                if (region.isMatrix && region.matrixRows.isNotEmpty() && layout.matrixMetrics != null) {
                    val m = layout.matrixMetrics
                    val tf = CalligraphyFontRenderer.resolveTypeface(context, mathFontId, customFonts)
                    val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = inkColor
                        typeface = tf
                        textSize = m.textSizePx
                        textAlign = Paint.Align.CENTER
                    }
                    val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = inkColor
                        style = Paint.Style.STROKE
                        strokeWidth = m.strokeWidthPx
                        strokeCap = Paint.Cap.ROUND
                    }
                    canvas.drawLine(m.left + m.hook, m.top, m.left, m.top, bp)
                    canvas.drawLine(m.left, m.top, m.left, m.bottom, bp)
                    canvas.drawLine(m.left, m.bottom, m.left + m.hook, m.bottom, bp)
                    canvas.drawLine(m.right - m.hook, m.top, m.right, m.top, bp)
                    canvas.drawLine(m.right, m.top, m.right, m.bottom, bp)
                    canvas.drawLine(m.right, m.bottom, m.right - m.hook, m.bottom, bp)
                    val fm = tp.fontMetrics
                    val adj = -(fm.ascent + fm.descent) / 2f
                    for (r in region.matrixRows.indices) {
                        val row = region.matrixRows[r]
                        val cy = m.top + m.innerPadY + (r + 0.5f) * m.cellH
                        for (c in row.indices) {
                            val cx = m.left + m.innerPadX + (c + 0.5f) * m.cellW
                            canvas.drawText(row[c], cx, cy + adj, tp)
                        }
                    }
                } else {
                    val display = region.formattedAnswerText()
                    if (display.isNotBlank()) {
                        CalligraphyFontRenderer.drawStyledText(
                            canvas = canvas,
                            context = context,
                            text = display,
                            anchorX = layout.anchorX,
                            anchorY = layout.anchorY,
                            fontSizePx = layout.fontSizePx,
                            colorArgb = inkColor,
                            fontId = mathFontId,
                            customFonts = customFonts,
                        )
                    }
                }
            }

            canvas.restore()
            return bitmap
        }
    }
}
