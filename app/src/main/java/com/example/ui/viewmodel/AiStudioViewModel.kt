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
import com.example.ai.DeepResearchSnapshot
import com.example.ai.GeminiChatResult
import com.example.ai.GeminiImageResult
import com.example.ai.GeminiStudioClient
import com.example.ai.ResearchCitation
import com.example.ai.StudioImageEngine
import com.example.ai.StudioModelTarget
import com.example.ai.StudioResearchEngine
import com.example.calligraphy.CalligraphyFontRenderer
import com.example.data.local.EncryptedSettingsRepository
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.BuiltinCalligraphyFont
import com.example.model.CustomHandwritingFont
import com.example.model.FreeModelCatalog
import com.example.model.NotePageData
import com.example.model.PairedAiProvider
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

enum class StudioModelPoolMode {
    AUTO_ALL,
    ALL_FREE,
    CUSTOM_MULTI,
}

data class StudioChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val modelUsed: String? = null,
    val providerBadge: String? = null,
    val failoverNote: String? = null,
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
    val engineUsed: String,
    val failoverNote: String? = null,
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
    // Universal Multi-Model & Free-Model Pool Selector
    val modelPoolMode: StudioModelPoolMode = StudioModelPoolMode.ALL_FREE,
    val selectedTargetIds: Set<String> = emptySet(),
    val isModelPickerExpanded: Boolean = true,
    // Chat
    val selectedRole: ChatRolePreset = ChatRolePreset.MATH_TUTOR,
    val chatMessages: List<StudioChatMessage> = emptyList(),
    val attachedChatBitmap: Bitmap? = null,
    val attachedChatLabel: String? = null,
    val isSendingChat: Boolean = false,
    val chatError: String? = null,
    // Image Studio (Multi-Engine + Free Vector Studio)
    val selectedImageEngine: StudioImageEngine = StudioImageEngine.AUTO_SMART,
    val imageSourceBitmap: Bitmap? = null,
    val imageSourceLabel: String? = null,
    val generatedImages: List<GeneratedImageEntry> = emptyList(),
    val selectedGeneratedImageId: String? = null,
    val isGeneratingImage: Boolean = false,
    val imageError: String? = null,
    // Deep Research (Free 3-Stage Web Search + Multi-AI + Paid Interactions Agent)
    val selectedResearchEngine: StudioResearchEngine = StudioResearchEngine.AUTO_SMART,
    val researchQuery: String = "",
    val researchInteractionId: String? = null,
    val researchStatus: ResearchRunStatus = ResearchRunStatus.IDLE,
    val researchElapsedSeconds: Int = 0,
    val researchProgressNotes: List<String> = emptyList(),
    val researchReport: String = "",
    val researchEngineUsed: String = "",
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

    fun toggleModelPickerExpanded() {
        _uiState.update { it.copy(isModelPickerExpanded = !it.isModelPickerExpanded) }
    }

    fun selectAutoAllModels() {
        _uiState.update {
            it.copy(
                modelPoolMode = StudioModelPoolMode.AUTO_ALL,
                selectedTargetIds = emptySet(),
                chatError = null,
            )
        }
    }

    fun selectAllFreeModels() {
        val allFreeIds = buildAllAvailableTargets(settings.value)
            .filter { it.isFreeTier }
            .map { it.uniqueId }
            .toSet()
        _uiState.update {
            it.copy(
                modelPoolMode = StudioModelPoolMode.ALL_FREE,
                selectedTargetIds = allFreeIds,
                chatError = null,
            )
        }
    }

    fun toggleStudioModelTarget(targetId: String) {
        _uiState.update { current ->
            val available = buildAllAvailableTargets(settings.value).map { it.uniqueId }.toSet()
            val seed = when (current.modelPoolMode) {
                StudioModelPoolMode.CUSTOM_MULTI -> current.selectedTargetIds.intersect(available).toMutableSet()
                StudioModelPoolMode.ALL_FREE -> current.selectedTargetIds.intersect(available).toMutableSet()
                StudioModelPoolMode.AUTO_ALL -> mutableSetOf()
            }
            if (targetId in seed) {
                seed.remove(targetId)
            } else {
                seed.add(targetId)
            }
            if (seed.isEmpty()) {
                current.copy(
                    modelPoolMode = StudioModelPoolMode.AUTO_ALL,
                    selectedTargetIds = emptySet(),
                    chatError = null,
                )
            } else {
                current.copy(
                    modelPoolMode = StudioModelPoolMode.CUSTOM_MULTI,
                    selectedTargetIds = seed,
                    chatError = null,
                )
            }
        }
    }

    /**
     * Builds the full catalog of selectable (API Key + Model) targets across ALL paired providers,
     * including all discovered responsive models + all Free Tier models for Gemini, Groq, and OpenRouter.
     */
    fun buildAllAvailableTargets(currentSettings: AppSettings): List<StudioModelTarget> {
        val providers = resolveEffectivePairedProviders(currentSettings)
        if (providers.isEmpty()) return emptyList()

        // Order active provider first, then backups
        val orderedProviders = buildList {
            currentSettings.activePairedProvider()?.let { add(it) }
            providers.filterNot { it.id == currentSettings.activeProviderId }.forEach { add(it) }
        }.ifEmpty { providers }

        val result = mutableListOf<StudioModelTarget>()
        val seen = HashSet<String>()

        for (prov in orderedProviders) {
            val badge = prov.shortBadge(providers)
            val keyModels = (prov.effectiveSelectedModels() + prov.effectiveAllModels())
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()

            for (modelId in keyModels) {
                val target = StudioModelTarget(
                    keyId = prov.id,
                    provider = prov.provider,
                    apiKey = prov.apiKey.trim(),
                    providerBadge = badge,
                    modelId = modelId,
                )
                if (seen.add(target.uniqueId)) {
                    result.add(target)
                }
            }
        }
        return result
    }

    /**
     * Resolves the ordered execution queue based on the user's current selection mode
     * (Auto All | All Free | Custom Multi-Select) with seamless backup failover appended when enabled.
     */
    fun resolveActiveExecutionQueue(currentSettings: AppSettings, state: AiStudioUiState): List<StudioModelTarget> {
        val all = buildAllAvailableTargets(currentSettings)
        if (all.isEmpty()) return emptyList()

        val primary = when (state.modelPoolMode) {
            StudioModelPoolMode.AUTO_ALL -> all
            StudioModelPoolMode.ALL_FREE -> all.filter { it.isFreeTier }.ifEmpty { all }
            StudioModelPoolMode.CUSTOM_MULTI -> {
                val chosen = all.filter { it.uniqueId in state.selectedTargetIds }
                chosen.ifEmpty { all }
            }
        }

        return if (currentSettings.autoFailoverEnabled) {
            val primaryIds = primary.map { it.uniqueId }.toSet()
            val backupFreeFirst = all
                .filterNot { it.uniqueId in primaryIds }
                .sortedByDescending { it.isFreeTier }
            primary + backupFreeFirst
        } else {
            primary
        }
    }

    private fun resolveEffectivePairedProviders(current: AppSettings): List<PairedAiProvider> {
        if (current.pairedProviders.isNotEmpty()) {
            return current.pairedProviders.filter { it.apiKey.isNotBlank() }
        }
        val legacyKey = current.customApiKey.trim()
        if (legacyKey.startsWith("AIza")) {
            return listOf(
                PairedAiProvider(
                    id = "legacy_gemini",
                    provider = AiProviderType.GOOGLE_GEMINI,
                    apiKey = legacyKey,
                    fastModelId = AiProviderType.GOOGLE_GEMINI.defaultFastModel,
                    accuracyModelId = AiProviderType.GOOGLE_GEMINI.defaultAccuracyModel,
                    availableModels = FreeModelCatalog.geminiFreeModels,
                ),
            )
        }
        return emptyList()
    }

    private fun resolveAllGeminiKeys(current: AppSettings): List<Pair<String, String>> {
        val all = resolveEffectivePairedProviders(current)
        val geminiProviders = all.filter { it.provider == AiProviderType.GOOGLE_GEMINI && it.apiKey.isNotBlank() }
        // Put active Gemini key first if active
        val ordered = buildList {
            geminiProviders.firstOrNull { it.id == current.activeProviderId }?.let { add(it) }
            geminiProviders.filterNot { it.id == current.activeProviderId }.forEach { add(it) }
        }
        return ordered.map { it.shortBadge(all) to it.apiKey.trim() }
    }

    // --- 1. Multi-Turn Multi-AI Chatbot ---

    fun selectChatRole(role: ChatRolePreset) {
        _uiState.update {
            it.copy(
                selectedRole = role,
                chatError = null,
            )
        }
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

    fun retryLastChatMessage() {
        val state = _uiState.value
        if (state.isSendingChat || state.chatMessages.isEmpty()) return
        val lastUserIdx = state.chatMessages.indexOfLast { it.isUser }
        if (lastUserIdx < 0) return
        val trimmedHistory = state.chatMessages.subList(0, lastUserIdx + 1)
        executeChatHistory(trimmedHistory)
    }

    fun sendChatMessage(rawText: String) {
        val text = rawText.trim()
        val state = _uiState.value
        if (text.isEmpty() && state.attachedChatBitmap == null) return
        if (state.isSendingChat) return

        val queue = resolveActiveExecutionQueue(settings.value, state)
        if (queue.isEmpty()) {
            _uiState.update {
                it.copy(chatError = "Pair at least one AI API key (Gemini, Groq, OpenRouter, OpenAI, Claude, or Grok) in Settings first.")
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
            runChatRequestInternal(updatedMessages)
        }
    }

    private fun executeChatHistory(messages: List<StudioChatMessage>) {
        chatJob?.cancel()
        chatJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    chatMessages = messages,
                    isSendingChat = true,
                    chatError = null,
                )
            }
            runChatRequestInternal(messages)
        }
    }

    private suspend fun runChatRequestInternal(messages: List<StudioChatMessage>) {
        val currentState = _uiState.value
        val targets = resolveActiveExecutionQueue(settings.value, currentState)
        if (targets.isEmpty()) {
            _uiState.update {
                it.copy(
                    isSendingChat = false,
                    chatError = "Pair an AI API key in Settings first.",
                )
            }
            return
        }

        val historyTurns = messages.takeLast(20).map { msg ->
            ChatHistoryTurn(
                isUser = msg.isUser,
                text = msg.text,
                imageBase64Jpeg = msg.imageBase64Jpeg,
            )
        }

        val activeRole = currentState.selectedRole

        when (val res = studioClient.sendChatTurnMultiProvider(
            targets = targets,
            systemInstruction = activeRole.systemInstruction,
            history = historyTurns,
        )) {
            is GeminiChatResult.Success -> {
                val assistantMsg = StudioChatMessage(
                    isUser = false,
                    text = res.replyText,
                    modelUsed = res.modelUsed,
                    providerBadge = res.providerBadge,
                    failoverNote = res.failoverNote,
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

    // --- 2. Multi-Engine Image Studio (Auto Smart + Free AI Vector Studio + Gemini Flash Image + Nano Banana) ---

    fun selectImageEngine(engine: StudioImageEngine) {
        _uiState.update { it.copy(selectedImageEngine = engine, imageError = null) }
    }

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
        val state = _uiState.value
        if (prompt.isEmpty() || state.isGeneratingImage) return

        val geminiKeys = resolveAllGeminiKeys(settings.value)
        val chatTargets = resolveActiveExecutionQueue(settings.value, state)

        if (geminiKeys.isEmpty() && chatTargets.isEmpty()) {
            _uiState.update {
                it.copy(imageError = "Pair at least one AI API key in Settings to use Image Studio.")
            }
            return
        }

        val inputBmp = state.imageSourceBitmap
        val engine = state.selectedImageEngine
        imageJob?.cancel()
        imageJob = viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingImage = true, imageError = null) }
            when (
                val res = studioClient.generateOrEditImageResilient(
                    engine = engine,
                    geminiKeys = geminiKeys,
                    chatTargets = chatTargets,
                    prompt = prompt,
                    inputBitmap = inputBmp,
                )
            ) {
                is GeminiImageResult.Success -> {
                    val entry = GeneratedImageEntry(
                        prompt = prompt,
                        isEdit = inputBmp != null,
                        bitmap = res.bitmap,
                        caption = res.captionText,
                        engineUsed = res.engineUsed,
                        failoverNote = res.failoverNote,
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

    // --- 3. Multi-Engine Deep Research (Free 3-Stage Web Search + All Free Models + Paid Interactions Agent) ---

    fun selectResearchEngine(engine: StudioResearchEngine) {
        _uiState.update { it.copy(selectedResearchEngine = engine, researchError = null) }
    }

    fun startDeepResearch(rawQuery: String) {
        val query = rawQuery.trim()
        if (query.isEmpty()) return

        val state = _uiState.value
        val engine = state.selectedResearchEngine
        val targets = resolveActiveExecutionQueue(settings.value, state)
        val geminiKeys = resolveAllGeminiKeys(settings.value)

        if (targets.isEmpty() && geminiKeys.isEmpty()) {
            _uiState.update {
                it.copy(researchError = "Pair at least one AI API key in Settings to run Deep Research.")
            }
            return
        }

        cancelDeepResearch(silent = true)

        val initialNote = when (engine) {
            StudioResearchEngine.FREE_GOOGLE_SEARCH -> "Launching Free Web-Grounded 3-Stage Deep Research…"
            StudioResearchEngine.FREE_MULTI_AI -> "Launching Free Multi-Model Deep Research…"
            StudioResearchEngine.INTERACTIONS_AGENT -> "Launching deep-research-preview-04-2026 via Interactions API…"
            StudioResearchEngine.AUTO_SMART -> "Launching Smart Deep Research (Free Web-Grounded + auto-failover)…"
        }

        _uiState.update {
            it.copy(
                researchQuery = query,
                researchInteractionId = null,
                researchStatus = ResearchRunStatus.STARTING,
                researchElapsedSeconds = 0,
                researchProgressNotes = listOf(initialNote),
                researchReport = "",
                researchEngineUsed = "",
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
                when (engine) {
                    StudioResearchEngine.FREE_GOOGLE_SEARCH -> {
                        runFreeResearchPipeline(query, targets, preferSearch = true)
                    }
                    StudioResearchEngine.FREE_MULTI_AI -> {
                        runFreeResearchPipeline(query, targets, preferSearch = false)
                    }
                    StudioResearchEngine.AUTO_SMART -> {
                        // In AUTO_SMART, run Free 3-Stage Web-Grounded Research immediately (fast, reliable, 0 free-tier limit errors!)
                        runFreeResearchPipeline(query, targets, preferSearch = geminiKeys.isNotEmpty())
                    }
                    StudioResearchEngine.INTERACTIONS_AGENT -> {
                        val firstGeminiKey = geminiKeys.firstOrNull()?.second.orEmpty()
                        if (firstGeminiKey.isEmpty()) {
                            appendResearchProgress("No Gemini key found for Interactions API → switching to Free Multi-Model Research…")
                            runFreeResearchPipeline(query, targets, preferSearch = false)
                            return@launch
                        }
                        runPaidInteractionsAgentWithFallback(firstGeminiKey, query, targets)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    private suspend fun runFreeResearchPipeline(
        query: String,
        targets: List<StudioModelTarget>,
        preferSearch: Boolean,
    ) {
        _uiState.update { it.copy(researchStatus = ResearchRunStatus.IN_PROGRESS) }
        val result = studioClient.runFreeMultiStepResearch(
            topic = query,
            targets = targets,
            preferGoogleSearchGrounding = preferSearch,
            onProgress = { step -> appendResearchProgress(step) },
        )
        researchTimerJob?.cancel()
        when (result) {
            is DeepResearchPollResult.Success -> applyResearchSnapshot(result.snapshot)
            is DeepResearchPollResult.Error -> {
                _uiState.update {
                    it.copy(
                        researchStatus = ResearchRunStatus.FAILED,
                        researchError = result.message,
                    )
                }
            }
        }
    }

    private suspend fun runPaidInteractionsAgentWithFallback(
        apiKey: String,
        query: String,
        fallbackTargets: List<StudioModelTarget>,
    ) {
        when (val started = studioClient.startDeepResearch(apiKey, query)) {
            is DeepResearchPollResult.Error -> {
                if (started.isFreeTierLimitZero && fallbackTargets.isNotEmpty()) {
                    appendResearchProgress("Paid Interactions Agent unavailable on Free Tier → auto-switching to Free Web-Grounded Research…")
                    runFreeResearchPipeline(query, fallbackTargets, preferSearch = true)
                    return
                }
                researchTimerJob?.cancel()
                _uiState.update {
                    it.copy(
                        researchStatus = ResearchRunStatus.FAILED,
                        researchError = started.message,
                    )
                }
            }
            is DeepResearchPollResult.Success -> {
                val initial = started.snapshot
                applyResearchSnapshot(initial)
                if (isTerminalStatus(initial.status)) {
                    researchTimerJob?.cancel()
                    return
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
                    return
                }

                var consecutiveErrors = 0
                while (viewModelScope.isActive) {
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
    }

    private fun appendResearchProgress(note: String) {
        _uiState.update { current ->
            val updated = (current.researchProgressNotes + note).distinct().takeLast(6)
            current.copy(
                researchStatus = ResearchRunStatus.IN_PROGRESS,
                researchProgressNotes = updated,
            )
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

    private fun applyResearchSnapshot(snapshot: DeepResearchSnapshot) {
        val mappedStatus = when (snapshot.status) {
            "completed" -> ResearchRunStatus.COMPLETED
            "failed" -> ResearchRunStatus.FAILED
            "cancelled", "canceled" -> ResearchRunStatus.CANCELLED
            else -> ResearchRunStatus.IN_PROGRESS
        }
        val mergedProgress = if (snapshot.progressNotes.isNotEmpty()) {
            snapshot.progressNotes
        } else if (mappedStatus == ResearchRunStatus.IN_PROGRESS) {
            listOf("Research agent is searching sources and synthesizing cited findings…")
        } else {
            _uiState.value.researchProgressNotes
        }

        _uiState.update {
            it.copy(
                researchInteractionId = snapshot.interactionId.ifBlank { it.researchInteractionId },
                researchStatus = mappedStatus,
                researchProgressNotes = mergedProgress,
                researchReport = snapshot.reportText.ifBlank { it.researchReport },
                researchEngineUsed = snapshot.engineUsed.ifBlank { it.researchEngineUsed },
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
