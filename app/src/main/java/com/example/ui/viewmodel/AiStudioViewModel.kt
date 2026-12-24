package com.example.ui.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiEffort
import com.example.ai.AiRoute
import com.example.ai.AiRouter
import com.example.ai.AiStudioClient
import com.example.ai.ChatHistoryTurn
import com.example.ai.ChatRolePreset
import com.example.ai.ResearchReport
import com.example.ai.ResearchResult
import com.example.ai.StudioImageMode
import com.example.ai.StudioImageResult
import com.example.ai.StudioReply
import com.example.ai.StudioResearchMode
import com.example.ai.loadPhoto
import com.example.ai.toBase64Jpeg
import com.example.data.local.EncryptedSettingsRepository
import com.example.model.AppSettings
import com.example.model.NotePageData
import com.example.render.PageFonts
import com.example.render.PagePreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class StudioTab(val label: String) { CHAT("Chat"), DRAW("Draw"), RESEARCH("Research") }

data class StudioMessage(
    val isUser: Boolean,
    val text: String,
    val picture: Bitmap? = null,
    val badge: String? = null,
    val note: String? = null,
    val failed: Boolean = false,
    val needsKey: Boolean = false,
    val id: String = UUID.randomUUID().toString(),
)

/** A message about a failed request, and whether adding a key would help. */
data class StudioProblem(val text: String, val needsKey: Boolean = false, val tryDiagram: Boolean = false)

data class AiStudioUiState(
    val tab: StudioTab = StudioTab.CHAT,
    /** [AiRoute.id] of the model the person picked, or null to let the app choose. */
    val chosenModel: String? = null,
    val messages: List<StudioMessage> = emptyList(),
    val role: ChatRolePreset = ChatRolePreset.MATH_TUTOR,
    val thinkLonger: Boolean = false,
    /** Picture that goes with the next message or drawing. */
    val attachment: Bitmap? = null,
    val attachmentLabel: String = "",
    val isReplying: Boolean = false,
    val imageMode: StudioImageMode = StudioImageMode.DIAGRAM,
    val isDrawing: Boolean = false,
    val drawing: StudioImageResult.Success? = null,
    val drawProblem: StudioProblem? = null,
    val researchMode: StudioResearchMode = StudioResearchMode.WEB_SEARCH,
    val isResearching: Boolean = false,
    val researchStep: String? = null,
    val report: ResearchReport? = null,
    val reportTopic: String = "",
    val researchProblem: StudioProblem? = null,
)

/** Everything the AI assistant screen does. Work carries on while other screens are open. */
class AiStudioViewModel(
    private val appContext: Context,
    settingsRepository: EncryptedSettingsRepository,
    private val client: AiStudioClient,
) : ViewModel() {
    val settings: StateFlow<AppSettings> = settingsRepository.settings
    private val _state = MutableStateFlow(AiStudioUiState())
    val uiState: StateFlow<AiStudioUiState> = _state.asStateFlow()

    private var chatJob: Job? = null
    private var drawJob: Job? = null
    private var researchJob: Job? = null

    /** Every model on every key, for the model menu. */
    fun models(): List<Pair<String, String>> = settings.value.let { s ->
        s.pairedProviders.flatMap { key -> key.effectiveAllModels().map { AiRoute(key, it) } }
            .map { it.id to AiRouter.shortBadge(it.key.provider, AiRouter.badge(it, s)) }
    }

    private fun chosenRoute(): AiRoute? = _state.value.chosenModel?.let { id ->
        settings.value.pairedProviders.flatMap { key -> key.effectiveAllModels().map { AiRoute(key, it) } }.firstOrNull { it.id == id }
    }

    fun setTab(tab: StudioTab) = _state.update { it.copy(tab = tab) }
    fun chooseModel(id: String?) = _state.update { it.copy(chosenModel = id) }
    fun setRole(role: ChatRolePreset) = _state.update { it.copy(role = role) }
    fun setThinkLonger(on: Boolean) = _state.update { it.copy(thinkLonger = on) }
    fun setImageMode(mode: StudioImageMode) = _state.update { it.copy(imageMode = mode, drawProblem = null) }
    fun setResearchMode(mode: StudioResearchMode) = _state.update { it.copy(researchMode = mode, researchProblem = null) }
    fun removeAttachment() = _state.update { it.copy(attachment = null) }

    /** @param onBlank called when the page has nothing on it. */
    fun attachPage(page: NotePageData, fonts: PageFonts, onBlank: () -> Unit) {
        viewModelScope.launch {
            val picture = withContext(Dispatchers.Default) { PagePreview.snapshot(appContext, page, fonts) }
            if (picture == null) onBlank() else _state.update { it.copy(attachment = picture, attachmentLabel = "Your page") }
        }
    }

    /** Sends [question] together with a picture of the page. */
    fun askAboutPage(question: String, page: NotePageData, fonts: PageFonts, onBlank: () -> Unit) {
        viewModelScope.launch {
            val picture = withContext(Dispatchers.Default) { PagePreview.snapshot(appContext, page, fonts) } ?: return@launch onBlank()
            _state.update { it.copy(attachment = picture, attachmentLabel = "Your page") }
            send(question)
        }
    }

    fun attachPhoto(uri: Uri, onUnreadable: () -> Unit) {
        viewModelScope.launch {
            val picture = withContext(Dispatchers.IO) { appContext.contentResolver.loadPhoto(uri) }
            if (picture == null) onUnreadable() else _state.update { it.copy(attachment = picture, attachmentLabel = "Photo") }
        }
    }

    // --- Chat ---

    fun send(text: String) {
        val state = _state.value
        val words = text.trim()
        if (state.isReplying || (words.isEmpty() && state.attachment == null)) return
        val question = StudioMessage(isUser = true, text = words.ifEmpty { "Please check this and explain it." }, picture = state.attachment)
        _state.update { it.copy(messages = it.messages + question, attachment = null) }
        reply()
    }

    fun askAgain() {
        if (_state.value.isReplying) return
        _state.update { s -> s.copy(messages = s.messages.dropLastWhile { !it.isUser }) }
        if (_state.value.messages.isNotEmpty()) reply()
    }

    private fun reply() {
        val state = _state.value
        _state.update { it.copy(isReplying = true) }
        chatJob = viewModelScope.launch {
            try {
                val recent = state.messages.filterNot { it.failed }.takeLast(HISTORY).dropWhile { !it.isUser }
                val withPictures = recent.filter { it.picture != null }.takeLast(2).map { it.id }
                val history = withContext(Dispatchers.Default) {
                    recent.map { ChatHistoryTurn(it.isUser, it.text, if (it.id in withPictures) it.picture?.toBase64Jpeg() else null) }
                }
                val answer = client.chat(
                    settings.value, chosenRoute(), state.role.systemInstruction, history,
                    effort = if (state.thinkLonger) AiEffort.ACCURATE else AiEffort.FAST,
                )
                val message = when (answer) {
                    is StudioReply.Text -> StudioMessage(
                        false, answer.text, badge = answer.badge,
                        note = listOfNotNull(answer.note, "The answer was cut off. Ask it to continue.".takeIf { answer.cutOff }).joinToString(" ").ifBlank { null },
                    )
                    is StudioReply.Failed -> StudioMessage(false, answer.message, failed = true, needsKey = answer.needsKey)
                }
                _state.update { it.copy(messages = it.messages + message) }
            } finally {
                _state.update { it.copy(isReplying = false) }
            }
        }
    }

    fun stopReply() { chatJob?.cancel() }

    fun clearChat() {
        chatJob?.cancel()
        _state.update { it.copy(messages = emptyList()) }
    }

    // --- Drawings ---

    fun draw(prompt: String) {
        val state = _state.value
        if (state.isDrawing || prompt.isBlank()) return
        _state.update { it.copy(isDrawing = true, drawProblem = null) }
        drawJob = viewModelScope.launch {
            try {
                when (val result = client.createImage(state.imageMode, settings.value, chosenRoute(), prompt.trim(), state.attachment)) {
                    is StudioImageResult.Success -> _state.update { it.copy(drawing = result, attachment = null) }
                    is StudioImageResult.Failed -> _state.update {
                        it.copy(drawProblem = StudioProblem(result.message, result.needsKey, result.tryDiagram && it.imageMode == StudioImageMode.PICTURE))
                    }
                }
            } finally {
                _state.update { it.copy(isDrawing = false) }
            }
        }
    }

    fun stopDrawing() { drawJob?.cancel() }

    // --- Research ---

    fun research(topic: String) {
        val state = _state.value
        if (state.isResearching || topic.isBlank()) return
        _state.update { it.copy(isResearching = true, researchProblem = null, researchStep = null, report = null, reportTopic = topic.trim()) }
        researchJob = viewModelScope.launch {
            val progress: (String) -> Unit = { step -> _state.update { it.copy(researchStep = step) } }
            try {
                val result = when (state.researchMode) {
                    StudioResearchMode.WEB_SEARCH -> client.webResearch(settings.value, chosenRoute(), topic.trim(), progress)
                    StudioResearchMode.AGENT -> client.agentResearch(settings.value, topic.trim(), progress)
                }
                when (result) {
                    is ResearchResult.Done -> _state.update { it.copy(report = result.report) }
                    is ResearchResult.Failed -> _state.update { it.copy(researchProblem = StudioProblem(result.message, result.needsKey)) }
                }
            } finally {
                _state.update { it.copy(isResearching = false, researchStep = null) }
            }
        }
    }

    fun stopResearch() { researchJob?.cancel() }

    private companion object {
        const val HISTORY = 16
    }
}
