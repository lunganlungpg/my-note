package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.FreeModelCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

enum class StudioImageMode(val label: String, val explanation: String) {
    DIAGRAM("Diagram", "Free with any key. Labelled shapes, graphs and flowcharts."),
    PICTURE("Picture", "Made by Gemini's image model. Usually needs billing on your Google key."),
}

enum class StudioResearchMode(val label: String, val explanation: String) {
    WEB_SEARCH("Web research", "Free. Searches the web through Gemini and writes a report with its sources."),
    AGENT("Deep Research", "Google's own research agent. Slower, more thorough, and needs billing."),
}

enum class ChatRolePreset(val title: String, val systemInstruction: String) {
    MATH_TUTOR(
        "Tutor",
        "You are a patient tutor for any subject: maths, science, languages, history and everything else a student may ask. Explain step by step in short steps. If a picture of handwritten work is attached, check each line, say exactly where a mistake is and how to fix it, then give the final answer. $PLAIN_MATHS",
    ),
    HINTS_ONLY(
        "Hints only",
        "You help a student find answers themselves, in maths and any other subject. Give one hint or question at a time and don't reveal the answer unless they ask for it directly. $PLAIN_MATHS",
    ),
    DEEP_PROOF(
        "Proofs",
        "You are a careful mathematician. State assumptions, prove each step, check special cases and say where a claim fails. $PLAIN_MATHS",
    ),
    QUICK_HELPER(
        "Quick answers",
        "You are a fast study helper for any subject. Reply in a few lines: the formula, the definition or the answer. $PLAIN_MATHS",
    ),
}

private const val PLAIN_MATHS =
    "Write maths as plain text with symbols such as x², √, ≤, π and fractions like (a+b)/c. Don't use LaTeX or dollar signs."

data class ChatHistoryTurn(val isUser: Boolean, val text: String, val imageBase64Jpeg: String? = null)

data class ResearchCitation(val title: String, val url: String)

sealed interface StudioReply {
    /** @param note tells the person when a different model had to step in. */
    data class Text(
        val text: String,
        val badge: String,
        val latencyMs: Long,
        val note: String? = null,
        val sources: List<ResearchCitation> = emptyList(),
        val cutOff: Boolean = false,
    ) : StudioReply

    data class Failed(val message: String, val needsKey: Boolean = false) : StudioReply
}

sealed interface StudioImageResult {
    data class Success(val bitmap: Bitmap, val caption: String, val badge: String, val latencyMs: Long) : StudioImageResult

    /** @param tryDiagram the free diagram mode is likely to work instead. */
    data class Failed(val message: String, val needsKey: Boolean = false, val tryDiagram: Boolean = false) : StudioImageResult
}

data class ResearchReport(val text: String, val sources: List<ResearchCitation>, val badge: String, val usedWeb: Boolean)

sealed interface ResearchResult {
    data class Done(val report: ResearchReport) : ResearchResult
    data class Failed(val message: String, val needsKey: Boolean = false) : ResearchResult
}

/** Chat, drawings and research. Everything uses the same keys, limits and backup rules as the note page. */
class AiStudioClient(private val client: AiClient = AiClient()) {
    private val router = AiRouter()

    /** @param chosen a model the person picked, or null to let the app choose. */
    suspend fun chat(
        settings: AppSettings,
        chosen: AiRoute?,
        system: String,
        history: List<ChatHistoryTurn>,
        effort: AiEffort = AiEffort.FAST,
        answerTokens: Int = 3000,
        json: Boolean = false,
        webSearch: Boolean = false,
    ): StudioReply {
        val automatic = router.routes(settings, effort)
        val routes = when {
            chosen == null -> automatic
            settings.autoFailoverEnabled -> (listOf(chosen) + automatic).distinctBy { it.id }
            else -> listOf(chosen)
        }.let { all -> if (webSearch) all.filter { it.key.provider == AiProviderType.GOOGLE_GEMINI } else all }
        if (routes.isEmpty()) return StudioReply.Failed(AiRouter.NO_KEY, needsKey = true)

        val started = SystemClock.elapsedRealtime()
        var firstFailure: Pair<AiRoute, AiReply.Failed>? = null
        for (route in routes) {
            val reply = client.send(
                AiCall(
                    provider = route.key.provider,
                    apiKey = route.key.apiKey,
                    modelId = route.modelId,
                    system = system,
                    messages = history.map { AiMessage(it.isUser, it.text, it.imageBase64Jpeg) },
                    effort = effort,
                    answerTokens = answerTokens,
                    json = json,
                    webSearch = webSearch,
                ),
                timeoutMs = 150_000L,
            )
            when (reply) {
                is AiReply.Text -> {
                    router.reportSuccess(route)
                    val failed = firstFailure
                    return StudioReply.Text(
                        text = reply.text,
                        badge = AiRouter.shortBadge(route.key.provider, AiRouter.badge(route, settings)),
                        latencyMs = SystemClock.elapsedRealtime() - started,
                        note = failed?.let { (first, why) -> "${FreeModelCatalog.friendlyModelName(first.modelId)} ${why.reason.inWords()}, so another model answered." },
                        sources = if (webSearch) AiResponses.groundingSources(reply.body).map { (title, url) -> ResearchCitation(title.ifBlank { siteName(url) }, url) } else emptyList(),
                        cutOff = reply.cutOff,
                    )
                }
                is AiReply.Failed -> {
                    router.reportFailure(route, reply.reason)
                    if (firstFailure == null) firstFailure = route to reply
                    if (reply.reason == AiFailure.OFFLINE) break
                }
            }
        }
        val failure = firstFailure?.second
        return StudioReply.Failed(failure?.message ?: "No model answered. Try again in a moment.", needsKey = failure?.reason == AiFailure.BAD_KEY)
    }

    private fun AiFailure.inWords(): String = when (this) {
        AiFailure.RATE_LIMIT -> "reached its limit"
        AiFailure.SERVER_BUSY -> "was busy"
        AiFailure.TIMEOUT -> "was too slow"
        AiFailure.MODEL_UNAVAILABLE -> "is no longer offered"
        else -> "did not answer"
    }

    // --- Images ---

    suspend fun createImage(
        mode: StudioImageMode,
        settings: AppSettings,
        chosen: AiRoute?,
        prompt: String,
        input: Bitmap?,
    ): StudioImageResult {
        val jpeg = input?.let { withContext(Dispatchers.Default) { it.toBase64Jpeg(maxDim = 1280, quality = 88) } }
        return if (mode == StudioImageMode.PICTURE) picture(settings, prompt, jpeg) else diagram(settings, chosen, prompt, jpeg)
    }

    private suspend fun diagram(settings: AppSettings, chosen: AiRoute?, prompt: String, jpeg: String?): StudioImageResult {
        val request = if (jpeg != null) {
            "Redraw the attached sketch as a clean diagram. Instructions: $prompt"
        } else {
            "Draw a diagram of: $prompt"
        }
        val reply = chat(
            settings, chosen, VectorDiagramRenderer.VECTOR_SYSTEM_PROMPT,
            listOf(ChatHistoryTurn(isUser = true, text = request, imageBase64Jpeg = jpeg)),
            answerTokens = 6000, json = true,
        )
        return when (reply) {
            is StudioReply.Failed -> StudioImageResult.Failed(reply.message, reply.needsKey)
            is StudioReply.Text -> {
                val drawn = withContext(Dispatchers.Default) { VectorDiagramRenderer.renderFromAiText(reply.text, prompt) }
                    ?: return StudioImageResult.Failed("The drawing came back incomplete. Try again, or ask for something simpler.")
                StudioImageResult.Success(drawn.bitmap, drawn.caption, reply.badge, reply.latencyMs)
            }
        }
    }

    private suspend fun picture(settings: AppSettings, prompt: String, jpeg: String?): StudioImageResult {
        val keys = settings.pairedProviders.filter { it.provider == AiProviderType.GOOGLE_GEMINI }
            .sortedByDescending { it.id == settings.activeProviderId }
        if (keys.isEmpty()) return StudioImageResult.Failed("Pictures need a Gemini key. Diagrams work with any key.", needsKey = true, tryDiagram = true)
        val started = SystemClock.elapsedRealtime()
        var failure: AiReply.Failed? = null
        for (key in keys) for (model in PICTURE_MODELS) {
            // The Interactions API is the documented way; generateContent still serves some keys
            for (request in listOf(interactionsPicture(key.apiKey, model, prompt, jpeg), generateContentPicture(key.apiKey, model, prompt, jpeg))) {
                when (val reply = client.exchange(request, timeoutMs = 120_000L)) {
                    is AiClient.Exchange.Broken -> {
                        failure = reply.asFailure("Gemini")
                        if (reply.reason == AiFailure.OFFLINE) return StudioImageResult.Failed("No internet connection.")
                    }
                    is AiClient.Exchange.Done -> {
                        if (reply.code in 200..299) {
                            val image = withContext(Dispatchers.Default) { StudioParsing.image(reply.body) }
                            if (image != null) {
                                return StudioImageResult.Success(
                                    image.first, image.second, "Gemini · ${FreeModelCatalog.friendlyModelName(model)}",
                                    SystemClock.elapsedRealtime() - started,
                                )
                            }
                            failure = AiReply.Failed(AiFailure.EMPTY, "Gemini answered without a picture. Try describing it differently.")
                        } else {
                            failure = AiResponses.failure(AiProviderType.GOOGLE_GEMINI, reply.code, reply.body)
                        }
                    }
                }
                if (failure?.reason !in listOf(AiFailure.BAD_REQUEST, AiFailure.MODEL_UNAVAILABLE)) break
            }
            if (failure?.reason == AiFailure.BAD_KEY) break
        }
        val message = when (failure?.reason) {
            AiFailure.RATE_LIMIT, AiFailure.NO_CREDIT -> "This Gemini key has no picture allowance left. Pictures usually need billing switched on. Diagrams are free."
            else -> failure?.message ?: "Gemini could not make a picture."
        }
        return StudioImageResult.Failed(message, needsKey = failure?.reason == AiFailure.BAD_KEY, tryDiagram = true)
    }

    private fun post(path: String, apiKey: String, body: JSONObject): Request = Request.Builder()
        .url(AiEndpoints.root(AiProviderType.GOOGLE_GEMINI) + path)
        .authorised(AiProviderType.GOOGLE_GEMINI, apiKey)
        .post(body.toString().toRequestBody(JSON_BODY))
        .build()

    private fun interactionsPicture(apiKey: String, model: String, prompt: String, jpeg: String?): Request {
        val input: Any = if (jpeg == null) {
            prompt
        } else {
            JSONArray()
                .put(JSONObject().put("type", "text").put("text", prompt))
                .put(JSONObject().put("type", "image").put("mime_type", "image/jpeg").put("data", jpeg))
        }
        return post("/interactions", apiKey, JSONObject().put("model", model).put("input", input))
    }

    private fun generateContentPicture(apiKey: String, model: String, prompt: String, jpeg: String?): Request {
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        jpeg?.let { parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", it))) }
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE")))
        return post("/models/$model:generateContent", apiKey, body)
    }

    // --- Research ---

    suspend fun webResearch(
        settings: AppSettings,
        chosen: AiRoute?,
        topic: String,
        onProgress: (String) -> Unit,
    ): ResearchResult {
        onProgress("Planning the questions to answer")
        val plan = when (
            val reply = chat(
                settings, chosen,
                "You plan research. List the 3 to 5 most useful questions to answer about the topic, one per line, nothing else.",
                listOf(ChatHistoryTurn(isUser = true, text = topic)), answerTokens = 500,
            )
        ) {
            is StudioReply.Text -> reply.text
            is StudioReply.Failed -> return ResearchResult.Failed(reply.message, reply.needsKey)
        }

        onProgress("Searching the web")
        val searched = chat(
            settings, chosen,
            "Search the web and report facts, figures and dates that answer the questions. Say when sources disagree or something can't be confirmed.",
            listOf(ChatHistoryTurn(isUser = true, text = "Topic: $topic\n\nQuestions:\n$plan")),
            answerTokens = 4000, webSearch = true,
        )
        val usedWeb = searched is StudioReply.Text && searched.sources.isNotEmpty()
        val notes = when (searched) {
            is StudioReply.Text -> searched.text
            is StudioReply.Failed -> {
                onProgress("Web search is not available, using the model's own knowledge")
                when (
                    val reply = chat(
                        settings, chosen,
                        "Answer the questions from what you know. Say clearly where you are unsure or where facts may have changed.",
                        listOf(ChatHistoryTurn(isUser = true, text = "Topic: $topic\n\nQuestions:\n$plan")), answerTokens = 4000,
                    )
                ) {
                    is StudioReply.Text -> reply.text
                    is StudioReply.Failed -> return ResearchResult.Failed(reply.message, reply.needsKey)
                }
            }
        }

        onProgress("Writing the report")
        val sources = (searched as? StudioReply.Text)?.sources.orEmpty()
        val report = chat(
            settings, chosen,
            "Write a clear report from the notes. Start with a short answer, then sections with plain headings on their own line, then what is still uncertain. Use only facts from the notes. Don't invent references. $PLAIN_REPORT",
            listOf(ChatHistoryTurn(isUser = true, text = "Topic: $topic\n\nNotes:\n$notes")),
            effort = AiEffort.ACCURATE, answerTokens = 5000,
        )
        return when (report) {
            is StudioReply.Text -> ResearchResult.Done(ResearchReport(report.text, sources, report.badge, usedWeb))
            // The notes are already useful on their own
            is StudioReply.Failed -> ResearchResult.Done(ResearchReport(notes, sources, "Notes only", usedWeb))
        }
    }

    suspend fun agentResearch(settings: AppSettings, topic: String, onProgress: (String) -> Unit): ResearchResult {
        val key = settings.pairedProviders.filter { it.provider == AiProviderType.GOOGLE_GEMINI }
            .maxByOrNull { it.id == settings.activeProviderId }
            ?: return ResearchResult.Failed("Deep Research needs a Gemini key.", needsKey = true)
        onProgress("Starting Google's research agent")
        val create = post(
            "/interactions", key.apiKey,
            JSONObject().put("input", topic).put("agent", RESEARCH_AGENT).put("background", true),
        )
        var state = when (val reply = client.exchange(create, 60_000L)) {
            is AiClient.Exchange.Broken -> return ResearchResult.Failed(reply.asFailure("Gemini").message)
            is AiClient.Exchange.Done -> {
                if (reply.code !in 200..299) return ResearchResult.Failed(agentProblem(reply.code, reply.body))
                StudioParsing.interaction(reply.body) ?: return ResearchResult.Failed("Google's reply could not be understood.")
            }
        }
        val id = state.id.ifBlank { return ResearchResult.Failed("Google did not start the research.") }
        val poll = Request.Builder().url(AiEndpoints.root(AiProviderType.GOOGLE_GEMINI) + "/interactions/$id")
            .authorised(AiProviderType.GOOGLE_GEMINI, key.apiKey).get().build()
        val started = SystemClock.elapsedRealtime()
        var misses = 0
        while (!state.isFinished) {
            if (SystemClock.elapsedRealtime() - started > AGENT_LIMIT_MS) {
                return ResearchResult.Failed("Google's agent has not finished after an hour. Try web research instead.")
            }
            delay(8_000)
            val reply = client.exchange(poll, 30_000L)
            val next = (reply as? AiClient.Exchange.Done)?.takeIf { it.code in 200..299 }?.let { StudioParsing.interaction(it.body) }
            if (next == null) {
                if (++misses >= 5) return ResearchResult.Failed("Lost contact with Google's research agent.")
                continue
            }
            misses = 0
            state = next
            state.progress.lastOrNull()?.let(onProgress)
        }
        if (state.status != "completed" || state.text.isBlank()) return ResearchResult.Failed(state.error ?: "Google's agent stopped without a report.")
        return ResearchResult.Done(ResearchReport(state.text, state.sources, "Google Deep Research", usedWeb = true))
    }

    private fun agentProblem(code: Int, body: String): String {
        val failure = AiResponses.failure(AiProviderType.GOOGLE_GEMINI, code, body)
        return if (failure.reason in listOf(AiFailure.RATE_LIMIT, AiFailure.NO_CREDIT) || code == 403) {
            "Deep Research is not included with this key. It needs billing on your Google account. Web research is free."
        } else {
            failure.message
        }
    }

    companion object {
        val PICTURE_MODELS = listOf("gemini-3.1-flash-lite-image", "gemini-nano-banana-2.1")
        const val RESEARCH_AGENT = "deep-research-preview-04-2026"
        private const val AGENT_LIMIT_MS = 60 * 60_000L
        private const val PLAIN_REPORT = "Plain text only: no Markdown symbols except \"- \" for lists, no LaTeX."

        internal fun siteName(url: String): String =
            runCatching { java.net.URI(url).host.orEmpty().removePrefix("www.") }.getOrDefault("").ifBlank { url.take(40) }
    }
}

/** State of a Google "interaction", which is how long-running agents report back. */
internal class InteractionState(
    val id: String,
    val status: String,
    val text: String,
    val sources: List<ResearchCitation>,
    val progress: List<String>,
    val error: String?,
) {
    val isFinished: Boolean get() = status in setOf("completed", "failed", "cancelled", "canceled", "incomplete")
}

internal object StudioParsing {

    fun interaction(body: String): InteractionState? = runCatching {
        val root = JSONObject(body)
        val sources = LinkedHashMap<String, ResearchCitation>()
        val progress = mutableListOf<String>()
        var text = ""
        for (step in root.optJSONArray("steps").objects()) {
            when (step.optString("type")) {
                "thought" -> step.optJSONArray("summary").objects().mapTo(progress) { it.optString("text").lineSequence().first().trim('*', ' ', '#') }
                "google_search_call" -> step.optJSONObject("arguments")?.optJSONArray("queries")?.optString(0)
                    ?.takeIf { it.isNotBlank() }?.let { progress += "Searching: $it" }
                "model_output" -> {
                    val content = step.optJSONArray("content").objects()
                    val written = content.filter { it.optString("type", "text") == "text" }.joinToString("") { it.optString("text") }
                    if (written.isNotBlank()) text = written
                    for (note in content.flatMap { it.optJSONArray("annotations").objects() }) {
                        val url = note.optString("url").ifBlank { note.optString("source") }
                        if (url.startsWith("http")) {
                            sources.getOrPut(url) { ResearchCitation(note.optString("title").ifBlank { AiStudioClient.siteName(url) }, url) }
                        }
                    }
                }
            }
        }
        InteractionState(
            id = root.optString("id").ifBlank { root.optString("name") },
            status = root.optString("status", "in_progress").lowercase(),
            text = text.trim(),
            sources = sources.values.toList(),
            progress = progress.filter { it.isNotBlank() }.map { if (it.length > 120) it.take(117) + "…" else it },
            error = root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() },
        )
    }.getOrNull()

    /** Finds the picture in either reply format, with any words that came along with it. */
    fun image(body: String): Pair<Bitmap, String>? {
        val (data, caption) = imageData(body) ?: return null
        val bytes = runCatching { Base64.decode(data, Base64.DEFAULT) }.getOrNull() ?: return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { it to caption }
    }

    fun imageData(body: String): Pair<String, String>? = runCatching {
        val root = JSONObject(body)
        val blocks = root.optJSONArray("steps").objects().filter { it.optString("type") == "model_output" }
            .flatMap { it.optJSONArray("content").objects() }
        val parts = root.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts").objects()
        val data = root.optJSONObject("output_image")?.optString("data")?.takeIf { it.isNotBlank() }
            ?: blocks.lastOrNull { it.optString("type") == "image" }?.optString("data")?.takeIf { it.isNotBlank() }
            ?: parts.firstNotNullOfOrNull { part -> (part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data"))?.optString("data")?.takeIf { it.isNotBlank() } }
            ?: return null
        val words = (blocks.map { it.optString("text") } + parts.filterNot { it.optBoolean("thought") }.map { it.optString("text") })
            .filter { it.isNotBlank() }.joinToString("\n").trim()
        data to words
    }.getOrNull()
}
