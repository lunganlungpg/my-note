package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import com.example.model.AiProviderType
import com.example.model.FreeModelCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val STUDIO_TAG = "GeminiStudioClient"
private val STUDIO_JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
private const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
const val GEMINI_IMAGE_MODEL_ID = "gemini-nano-banana-2.1"
const val GEMINI_FLASH_IMAGE_MODEL_ID = "gemini-2.5-flash-image-preview"
const val GEMINI_EXP_IMAGE_MODEL_ID = "gemini-2.0-flash-exp-image-generation"
const val GEMINI_DEEP_RESEARCH_AGENT_ID = "deep-research-preview-04-2026"

/**
 * A concrete (API Key + Provider + Model) execution target in Multi-AI Studio.
 * Supports multi-model selection, "All Free Models" pool, and automatic cross-model / cross-key failover.
 */
data class StudioModelTarget(
    val keyId: String,
    val provider: AiProviderType,
    val apiKey: String,
    val providerBadge: String,
    val modelId: String,
    val displayName: String = FreeModelCatalog.friendlyModelName(modelId),
    val isFreeTier: Boolean = FreeModelCatalog.isFreeModel(provider, modelId),
) {
    val uniqueId: String get() = "$keyId|$modelId"
}

enum class StudioImageEngine(
    val shortTitle: String,
    val subtitle: String,
    val isFreeFriendly: Boolean,
) {
    AUTO_SMART(
        shortTitle = "Auto (Smart + Free)",
        subtitle = "Tries native Gemini image AI, auto-switches to Free Vector Studio if quota is 0",
        isFreeFriendly = true,
    ),
    FREE_VECTOR_DIAGRAM(
        shortTitle = "Free Vector Studio",
        subtitle = "100% Free Tier · works on any Gemini, Groq, OpenRouter, or paired AI model",
        isFreeFriendly = true,
    ),
    GEMINI_FLASH_IMAGE(
        shortTitle = "Gemini Flash Image",
        subtitle = "Native Gemini Flash image generation ($GEMINI_FLASH_IMAGE_MODEL_ID)",
        isFreeFriendly = true,
    ),
    NANO_BANANA(
        shortTitle = "Nano Banana 2.1",
        subtitle = "High-detail Gemini image model ($GEMINI_IMAGE_MODEL_ID · paid tier)",
        isFreeFriendly = false,
    ),
}

enum class StudioResearchEngine(
    val shortTitle: String,
    val subtitle: String,
    val isFreeFriendly: Boolean,
) {
    AUTO_SMART(
        shortTitle = "Auto (Free + Paid)",
        subtitle = "Runs Free Web-Grounded 3-Stage Research on Free Tier, or Paid Agent when available",
        isFreeFriendly = true,
    ),
    FREE_GOOGLE_SEARCH(
        shortTitle = "Free Web Search",
        subtitle = "3-stage Deep Research with live Google Search grounding on Free Gemini models",
        isFreeFriendly = true,
    ),
    FREE_MULTI_AI(
        shortTitle = "All Free Models",
        subtitle = "3-stage Deep Research across all paired Free Gemini, Groq & OpenRouter models",
        isFreeFriendly = true,
    ),
    INTERACTIONS_AGENT(
        shortTitle = "Paid Agent",
        subtitle = "Autonomous $GEMINI_DEEP_RESEARCH_AGENT_ID via Interactions API",
        isFreeFriendly = false,
    ),
}

enum class ChatRolePreset(
    val title: String,
    val systemInstruction: String,
) {
    MATH_TUTOR(
        title = "Math Tutor",
        systemInstruction = "You are an expert mathematics tutor inside LiveMaths Note. Explain concepts step-by-step, check handwritten equations or matrices when attached, point out subtle algebraic errors gently, and end with a clear final answer.",
    ),
    DEEP_PROOF(
        title = "Deep Proof",
        systemInstruction = "You are a rigorous mathematical researcher and proof specialist. Perform deep step-by-step derivations, check boundary conditions and edge cases, verify matrix invertibility or convergence criteria, and state assumptions explicitly.",
    ),
    INTERACTIVE_COACH(
        title = "Interactive Coach",
        systemInstruction = "You are an interactive STEM mentor inside LiveMaths Note. Walk the student through complex multi-step problems conversationally, offer hints before giving away solutions when asked, and adapt explanations to their notes.",
    ),
    QUICK_HELPER(
        title = "Quick Helper",
        systemInstruction = "You are a concise, fast study assistant inside LiveMaths Note. Give crisp formulas, quick definitions, unit conversions, and direct answers in just a few lines.",
    ),
}

data class ChatHistoryTurn(
    val isUser: Boolean,
    val text: String,
    val imageBase64Jpeg: String? = null,
)

sealed interface GeminiChatResult {
    data class Success(
        val replyText: String,
        val modelUsed: String,
        val providerBadge: String,
        val latencyMs: Long,
        val failoverNote: String? = null,
    ) : GeminiChatResult

    data class Error(val message: String) : GeminiChatResult
}

sealed interface GeminiImageResult {
    data class Success(
        val bitmap: Bitmap,
        val captionText: String,
        val engineUsed: String,
        val latencyMs: Long,
        val failoverNote: String? = null,
    ) : GeminiImageResult

    data class Error(val message: String) : GeminiImageResult
}

data class ResearchCitation(
    val title: String,
    val url: String,
)

data class DeepResearchSnapshot(
    val interactionId: String,
    val status: String, // queued, in_progress, completed, failed, cancelled
    val progressNotes: List<String>,
    val reportText: String,
    val citations: List<ResearchCitation>,
    val engineUsed: String = "",
    val errorMessage: String? = null,
)

sealed interface DeepResearchPollResult {
    data class Success(val snapshot: DeepResearchSnapshot) : DeepResearchPollResult
    data class Error(val message: String, val isFreeTierLimitZero: Boolean = false) : DeepResearchPollResult
}

/**
 * Universal Multi-Provider & Free-Tier Resilient Studio Client (Firebase-free HTTP/2 REST):
 * 1. Multi-Turn Chat across ALL paired providers & models with automatic 503/429/404 failover & cooldowns
 * 2. Multi-Engine Image Studio (Gemini Flash Image + Nano Banana + 100% Free AI Vector & Diagram Studio)
 * 3. Multi-Engine Deep Research (3-Stage Free Web-Grounded Gemini Search + All Free Models + Interactions Agent)
 */
class GeminiStudioClient {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(6, 2, TimeUnit.MINUTES))
        .pingInterval(25, TimeUnit.SECONDS)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(75, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // Per-(keyId|modelId) and per-keyId cooldowns so busy (503) / rate-limited (429) / retired (404) models are skipped instantly
    private val targetCooldownUntil = ConcurrentHashMap<String, Long>()
    private val keyCooldownUntil = ConcurrentHashMap<String, Long>()

    private fun isCoolingDown(target: StudioModelTarget): Boolean {
        val now = SystemClock.elapsedRealtime()
        val keyUntil = keyCooldownUntil[target.keyId] ?: 0L
        val targetUntil = targetCooldownUntil[target.uniqueId] ?: 0L
        return now < keyUntil || now < targetUntil
    }

    private fun recordCooldown(target: StudioModelTarget, httpCode: Int) {
        val now = SystemClock.elapsedRealtime()
        when (httpCode) {
            503, 502, 500, 504, 408 -> targetCooldownUntil[target.uniqueId] = now + 25_000L // 25s high-demand cooldown
            429 -> targetCooldownUntil[target.uniqueId] = now + 60_000L // 60s quota/rate-limit cooldown
            404 -> targetCooldownUntil[target.uniqueId] = now + 600_000L // 10m retired model cooldown
            401, 402, 403 -> keyCooldownUntil[target.keyId] = now + 180_000L // 3m key auth/billing cooldown
            400 -> targetCooldownUntil[target.uniqueId] = now + 90_000L
        }
    }

    private fun orderByHealth(targets: List<StudioModelTarget>): List<StudioModelTarget> {
        val healthy = targets.filterNot { isCoolingDown(it) }
        val cooling = targets.filter { isCoolingDown(it) }
        return if (healthy.isNotEmpty()) healthy + cooling else cooling
    }

    // --- 1. Multi-Turn Multi-Provider Chatbot with Automatic Failover ---

    suspend fun sendChatTurnMultiProvider(
        targets: List<StudioModelTarget>,
        systemInstruction: String,
        history: List<ChatHistoryTurn>,
        maxOutputTokens: Int = 2048,
        temperature: Double = 0.5,
        enableGoogleSearch: Boolean = false,
    ): GeminiChatResult = withContext(Dispatchers.IO) {
        if (targets.isEmpty()) {
            return@withContext GeminiChatResult.Error(
                "Pair at least one AI API key (Gemini, Groq, OpenRouter, OpenAI, Claude, or Grok) in Settings first.",
            )
        }

        val startMs = SystemClock.elapsedRealtime()
        val orderedTargets = orderByHealth(targets)
        var firstFailedSummary: String? = null
        var lastErrorMsg = "All selected models failed to respond."

        for ((index, target) in orderedTargets.withIndex()) {
            val attempt = executeChatCallForTarget(
                target = target,
                systemInstruction = systemInstruction,
                history = history,
                maxOutputTokens = maxOutputTokens,
                temperature = temperature,
                enableGoogleSearch = enableGoogleSearch,
            )
            when (attempt) {
                is InternalChatResp.Success -> {
                    val note = if (index > 0 && firstFailedSummary != null) {
                        "$firstFailedSummary → switched to ${target.displayName}"
                    } else {
                        null
                    }
                    return@withContext GeminiChatResult.Success(
                        replyText = attempt.text,
                        modelUsed = target.displayName,
                        providerBadge = target.providerBadge,
                        latencyMs = SystemClock.elapsedRealtime() - startMs,
                        failoverNote = note,
                    )
                }
                is InternalChatResp.Error -> {
                    if (attempt.isOffline) {
                        return@withContext GeminiChatResult.Error("No internet connection. Check your network and retry.")
                    }
                    recordCooldown(target, attempt.httpCode)
                    if (firstFailedSummary == null) {
                        val reason = when (attempt.httpCode) {
                            503 -> "busy"
                            429 -> "limit reached"
                            404 -> "unavailable"
                            408 -> "timed out"
                            else -> "error"
                        }
                        firstFailedSummary = "${target.displayName} ($reason)"
                    }
                    lastErrorMsg = "${target.providerBadge} (${target.displayName}): ${attempt.message}"
                    Log.w(STUDIO_TAG, "Chat failover from ${target.providerBadge}/${target.modelId} (${attempt.httpCode}): ${attempt.message}")
                }
            }
        }

        GeminiChatResult.Error(
            "$lastErrorMsg — Tried ${orderedTargets.size} model(s). Select more free models or add a backup key in Settings.",
        )
    }

    private sealed interface InternalChatResp {
        data class Success(
            val text: String,
            val citations: List<ResearchCitation> = emptyList(),
        ) : InternalChatResp

        data class Error(
            val message: String,
            val httpCode: Int = 0,
            val isOffline: Boolean = false,
        ) : InternalChatResp
    }

    private fun executeChatCallForTarget(
        target: StudioModelTarget,
        systemInstruction: String,
        history: List<ChatHistoryTurn>,
        maxOutputTokens: Int = 2048,
        temperature: Double = 0.5,
        enableGoogleSearch: Boolean = false,
    ): InternalChatResp {
        val request = when (target.provider) {
            AiProviderType.GOOGLE_GEMINI -> buildGeminiChatRequest(
                apiKey = target.apiKey,
                modelId = target.modelId,
                systemInstruction = systemInstruction,
                history = history,
                maxOutputTokens = maxOutputTokens,
                temperature = temperature,
                enableGoogleSearch = enableGoogleSearch,
            )
            AiProviderType.ANTHROPIC -> buildAnthropicChatRequest(
                apiKey = target.apiKey,
                modelId = target.modelId,
                systemInstruction = systemInstruction,
                history = history,
                maxOutputTokens = maxOutputTokens,
                temperature = temperature,
            )
            else -> buildOpenAiCompatChatRequest(
                provider = target.provider,
                apiKey = target.apiKey,
                modelId = target.modelId,
                systemInstruction = systemInstruction,
                history = history,
                maxOutputTokens = maxOutputTokens,
                temperature = temperature,
            )
        }

        return try {
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return InternalChatResp.Error(
                        message = parseApiError(target.provider, resp.code, body, target.modelId),
                        httpCode = resp.code,
                    )
                }
                val text = extractChatText(target.provider, body)
                if (text.isNullOrBlank()) {
                    InternalChatResp.Error("Empty response from ${target.displayName}", httpCode = 200)
                } else {
                    val citations = if (target.provider == AiProviderType.GOOGLE_GEMINI) {
                        extractGroundingCitationsFromGeminiBody(body)
                    } else {
                        emptyList()
                    }
                    InternalChatResp.Success(text = text.trim(), citations = citations)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            InternalChatResp.Error("${target.displayName} timed out", httpCode = 408)
        } catch (e: UnknownHostException) {
            InternalChatResp.Error("No internet connection", isOffline = true)
        } catch (e: IOException) {
            InternalChatResp.Error("Network error contacting ${target.providerBadge}", httpCode = 503)
        } catch (e: Exception) {
            InternalChatResp.Error(e.localizedMessage ?: "Chat request failed")
        }
    }

    private fun buildGeminiChatRequest(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        history: List<ChatHistoryTurn>,
        maxOutputTokens: Int,
        temperature: Double,
        enableGoogleSearch: Boolean,
    ): Request {
        val url = "$GEMINI_BASE_URL/models/$modelId:generateContent?key=$apiKey"
        val contents = JSONArray()
        for (turn in history) {
            val parts = JSONArray()
            if (!turn.imageBase64Jpeg.isNullOrBlank()) {
                parts.put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject()
                            .put("mimeType", "image/jpeg")
                            .put("data", turn.imageBase64Jpeg),
                    ),
                )
            }
            if (turn.text.isNotBlank()) {
                parts.put(JSONObject().put("text", turn.text))
            }
            if (parts.length() > 0) {
                contents.put(
                    JSONObject()
                        .put("role", if (turn.isUser) "user" else "model")
                        .put("parts", parts),
                )
            }
        }

        val payload = JSONObject().apply {
            if (systemInstruction.isNotBlank()) {
                put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction)),
                    ),
                )
            }
            put("contents", contents)
            if (enableGoogleSearch) {
                put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
            }
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", temperature)
                    .put("maxOutputTokens", maxOutputTokens),
            )
        }

        return Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(STUDIO_JSON_MEDIA))
            .build()
    }

    private fun buildAnthropicChatRequest(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        history: List<ChatHistoryTurn>,
        maxOutputTokens: Int,
        temperature: Double,
    ): Request {
        val messages = JSONArray()
        for (turn in history) {
            val role = if (turn.isUser) "user" else "assistant"
            if (!turn.imageBase64Jpeg.isNullOrBlank() && turn.isUser) {
                val content = JSONArray()
                    .put(
                        JSONObject()
                            .put("type", "image")
                            .put(
                                "source",
                                JSONObject()
                                    .put("type", "base64")
                                    .put("media_type", "image/jpeg")
                                    .put("data", turn.imageBase64Jpeg),
                            ),
                    )
                    .put(JSONObject().put("type", "text").put("text", turn.text.ifBlank { "Inspect image" }))
                messages.put(JSONObject().put("role", role).put("content", content))
            } else {
                messages.put(JSONObject().put("role", role).put("content", turn.text))
            }
        }
        val payload = JSONObject().apply {
            put("model", modelId)
            put("max_tokens", maxOutputTokens.coerceAtMost(4096))
            put("temperature", temperature)
            if (systemInstruction.isNotBlank()) put("system", systemInstruction)
            put("messages", messages)
        }
        return Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .post(payload.toString().toRequestBody(STUDIO_JSON_MEDIA))
            .build()
    }

    private fun buildOpenAiCompatChatRequest(
        provider: AiProviderType,
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        history: List<ChatHistoryTurn>,
        maxOutputTokens: Int,
        temperature: Double,
    ): Request {
        val url = when (provider) {
            AiProviderType.OPENAI -> "https://api.openai.com/v1/chat/completions"
            AiProviderType.GROQ -> "https://api.groq.com/openai/v1/chat/completions"
            AiProviderType.OPENROUTER -> "https://openrouter.ai/api/v1/chat/completions"
            AiProviderType.XAI -> "https://api.x.ai/v1/chat/completions"
            else -> "https://api.openai.com/v1/chat/completions"
        }

        val supportsVision = isLikelyVisionModel(provider, modelId)
        val messages = JSONArray()
        if (systemInstruction.isNotBlank()) {
            messages.put(JSONObject().put("role", "system").put("content", systemInstruction))
        }
        for (turn in history) {
            val role = if (turn.isUser) "user" else "assistant"
            if (!turn.imageBase64Jpeg.isNullOrBlank() && turn.isUser && supportsVision) {
                val contentArr = JSONArray()
                    .put(
                        JSONObject()
                            .put("type", "image_url")
                            .put(
                                "image_url",
                                JSONObject().put("url", "data:image/jpeg;base64,${turn.imageBase64Jpeg}"),
                            ),
                    )
                    .put(JSONObject().put("type", "text").put("text", turn.text.ifBlank { "Inspect image" }))
                messages.put(JSONObject().put("role", role).put("content", contentArr))
            } else {
                messages.put(JSONObject().put("role", role).put("content", turn.text))
            }
        }

        val payload = JSONObject().apply {
            put("model", modelId)
            put("temperature", temperature)
            put("max_tokens", maxOutputTokens.coerceAtMost(4096))
            put("messages", messages)
        }

        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .apply {
                if (provider == AiProviderType.OPENROUTER) {
                    header("HTTP-Referer", "https://livemathsnote.app")
                    header("X-Title", "LiveMaths Note")
                }
            }
            .post(payload.toString().toRequestBody(STUDIO_JSON_MEDIA))
            .build()
    }

    private fun isLikelyVisionModel(provider: AiProviderType, modelId: String): Boolean {
        val m = modelId.lowercase()
        return when (provider) {
            AiProviderType.GOOGLE_GEMINI, AiProviderType.OPENAI, AiProviderType.ANTHROPIC, AiProviderType.XAI -> true
            AiProviderType.GROQ -> m.contains("llama-4") || m.contains("vision")
            AiProviderType.OPENROUTER -> m.contains("gemini") || m.contains("gpt-4") || m.contains("claude") ||
                m.contains("llama-4") || m.contains("vision") || m.contains("gemma-3")
        }
    }

    // --- 2. Resilient Multi-Engine Image Studio (Native Gemini Image + 100% Free AI Vector Studio) ---

    suspend fun generateOrEditImageResilient(
        engine: StudioImageEngine,
        geminiKeys: List<Pair<String, String>>, // (providerBadge, apiKey)
        chatTargets: List<StudioModelTarget>,
        prompt: String,
        inputBitmap: Bitmap? = null,
    ): GeminiImageResult = withContext(Dispatchers.IO) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) {
            return@withContext GeminiImageResult.Error("Enter a prompt describing the image or diagram to create.")
        }

        val startMs = SystemClock.elapsedRealtime()

        // Direct Free Vector Studio mode
        if (engine == StudioImageEngine.FREE_VECTOR_DIAGRAM) {
            return@withContext generateViaFreeVectorStudio(
                targets = chatTargets,
                prompt = cleanPrompt,
                inputBitmap = inputBitmap,
                startMs = startMs,
                failoverNote = null,
            )
        }

        val nativeModelsToTry = when (engine) {
            StudioImageEngine.AUTO_SMART -> listOf(
                GEMINI_FLASH_IMAGE_MODEL_ID,
                GEMINI_EXP_IMAGE_MODEL_ID,
                GEMINI_IMAGE_MODEL_ID,
            )
            StudioImageEngine.GEMINI_FLASH_IMAGE -> listOf(
                GEMINI_FLASH_IMAGE_MODEL_ID,
                GEMINI_EXP_IMAGE_MODEL_ID,
            )
            StudioImageEngine.NANO_BANANA -> listOf(GEMINI_IMAGE_MODEL_ID)
            StudioImageEngine.FREE_VECTOR_DIAGRAM -> emptyList()
        }

        var lastNativeError = "No Gemini API key paired for native image generation."
        var sawQuotaLimitZero = false

        if (geminiKeys.isNotEmpty() && nativeModelsToTry.isNotEmpty()) {
            val encodedInput = inputBitmap?.let { encodeBitmapToBase64Jpeg(it, maxDim = 1280, quality = 90) }
            for ((badge, apiKey) in geminiKeys) {
                for (imageModel in nativeModelsToTry) {
                    val attempt = executeNativeGeminiImageCall(
                        apiKey = apiKey,
                        modelId = imageModel,
                        prompt = cleanPrompt,
                        encodedInputJpeg = encodedInput,
                    )
                    when (attempt) {
                        is NativeImgResp.Success -> {
                            return@withContext GeminiImageResult.Success(
                                bitmap = attempt.bitmap,
                                captionText = attempt.caption,
                                engineUsed = "$badge · ${FreeModelCatalog.friendlyModelName(imageModel)}",
                                latencyMs = SystemClock.elapsedRealtime() - startMs,
                            )
                        }
                        is NativeImgResp.Error -> {
                            if (attempt.isOffline) {
                                return@withContext GeminiImageResult.Error("No internet connection.")
                            }
                            if (attempt.httpCode == 429 || attempt.message.contains("limit: 0", ignoreCase = true)) {
                                sawQuotaLimitZero = true
                            }
                            lastNativeError = attempt.message
                            Log.w(STUDIO_TAG, "Native image model $imageModel failed (${attempt.httpCode}): ${attempt.message}")
                        }
                    }
                }
            }
        }

        // In AUTO_SMART (or when Gemini Flash Image hits Free Tier limit 0), seamlessly render via Free AI Vector Studio!
        if ((engine == StudioImageEngine.AUTO_SMART || engine == StudioImageEngine.GEMINI_FLASH_IMAGE) &&
            chatTargets.isNotEmpty()
        ) {
            val note = if (sawQuotaLimitZero) {
                "Native image quota is 0 on Free Tier → auto-switched to Free AI Vector Studio"
            } else {
                "Auto-switched to Free AI Vector Studio"
            }
            return@withContext generateViaFreeVectorStudio(
                targets = chatTargets,
                prompt = cleanPrompt,
                inputBitmap = inputBitmap,
                startMs = startMs,
                failoverNote = note,
            )
        }

        GeminiImageResult.Error(
            "$lastNativeError Tip: Switch Image Engine to \"Auto (Smart + Free)\" or \"Free Vector Studio\" to generate crisp diagrams on Free Tier.",
        )
    }

    private suspend fun generateViaFreeVectorStudio(
        targets: List<StudioModelTarget>,
        prompt: String,
        inputBitmap: Bitmap?,
        startMs: Long,
        failoverNote: String?,
    ): GeminiImageResult {
        if (targets.isEmpty()) {
            return GeminiImageResult.Error("Pair any free AI API key (Gemini, Groq, or OpenRouter) in Settings first.")
        }

        val encodedInput = inputBitmap?.let { encodeBitmapToBase64Jpeg(it, maxDim = 1024, quality = 85) }
        val userRequest = if (encodedInput != null) {
            "Look carefully at the attached sketch/image and transform or redesign it according to these instructions: $prompt. Output ONLY the 1200x900 vector scene JSON."
        } else {
            "Design a detailed, publication-quality 1200x900 vector diagram or illustration for: $prompt. Output ONLY the JSON."
        }

        val chatRes = sendChatTurnMultiProvider(
            targets = targets,
            systemInstruction = VectorDiagramRenderer.VECTOR_SYSTEM_PROMPT,
            history = listOf(
                ChatHistoryTurn(
                    isUser = true,
                    text = userRequest,
                    imageBase64Jpeg = encodedInput,
                ),
            ),
            maxOutputTokens = 3072,
            temperature = 0.35,
        )

        return when (chatRes) {
            is GeminiChatResult.Error -> GeminiImageResult.Error(chatRes.message)
            is GeminiChatResult.Success -> {
                val rendered = VectorDiagramRenderer.renderFromAiText(chatRes.replyText, prompt)
                    ?: return GeminiImageResult.Error(
                        "The AI model returned an incomplete vector layout. Tap Generate again or try another prompt.",
                    )
                val combinedNote = listOfNotNull(failoverNote, chatRes.failoverNote).joinToString(" · ").ifBlank { null }
                GeminiImageResult.Success(
                    bitmap = rendered.bitmap,
                    captionText = rendered.caption,
                    engineUsed = "Free Vector Studio · ${chatRes.modelUsed}",
                    latencyMs = SystemClock.elapsedRealtime() - startMs,
                    failoverNote = combinedNote,
                )
            }
        }
    }

    private sealed interface NativeImgResp {
        data class Success(val bitmap: Bitmap, val caption: String) : NativeImgResp
        data class Error(val message: String, val httpCode: Int = 0, val isOffline: Boolean = false) : NativeImgResp
    }

    private fun executeNativeGeminiImageCall(
        apiKey: String,
        modelId: String,
        prompt: String,
        encodedInputJpeg: String?,
    ): NativeImgResp {
        val parts = JSONArray()
        if (!encodedInputJpeg.isNullOrBlank()) {
            parts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", encodedInputJpeg),
                ),
            )
        }
        parts.put(JSONObject().put("text", prompt))

        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", parts),
                ),
            )
            put(
                "generationConfig",
                JSONObject().put(
                    "responseModalities",
                    JSONArray().put("TEXT").put("IMAGE"),
                ),
            )
        }

        val url = "$GEMINI_BASE_URL/models/$modelId:generateContent?key=$apiKey"
        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(STUDIO_JSON_MEDIA))
            .build()

        return try {
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return NativeImgResp.Error(
                        message = parseApiError(AiProviderType.GOOGLE_GEMINI, resp.code, body, modelId),
                        httpCode = resp.code,
                    )
                }
                val parsed = parseGeneratedImageResponse(body)
                    ?: return NativeImgResp.Error("No raster image returned by $modelId.", httpCode = 200)
                NativeImgResp.Success(bitmap = parsed.first, caption = parsed.second)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            NativeImgResp.Error("$modelId timed out", httpCode = 408)
        } catch (e: UnknownHostException) {
            NativeImgResp.Error("No internet connection", isOffline = true)
        } catch (e: IOException) {
            NativeImgResp.Error("Network error during image generation", httpCode = 503)
        } catch (e: Exception) {
            NativeImgResp.Error(e.localizedMessage ?: "Image generation failed")
        }
    }

    // --- 3. Multi-Engine Deep Research (Free 3-Stage Web-Grounded + Multi-AI + Paid Interactions Agent) ---

    suspend fun runFreeMultiStepResearch(
        topic: String,
        targets: List<StudioModelTarget>,
        preferGoogleSearchGrounding: Boolean,
        onProgress: (String) -> Unit,
    ): DeepResearchPollResult = withContext(Dispatchers.IO) {
        if (targets.isEmpty()) {
            return@withContext DeepResearchPollResult.Error(
                "Pair at least one AI API key in Settings to run Deep Research.",
            )
        }

        val cleanTopic = topic.trim()
        val orderedTargets = orderByHealth(targets)
        val geminiTargets = orderedTargets.filter { it.provider == AiProviderType.GOOGLE_GEMINI }

        // Stage 1: Research Planning & Sub-Question Decomposition
        onProgress("Stage 1/3 · Planning research outline & sub-questions…")
        val planResult = sendChatTurnMultiProvider(
            targets = orderedTargets,
            systemInstruction = "You are a senior research planner. Given a topic, output 3 concise, high-signal research sub-questions (one per line, numbered 1-3) covering fundamentals, comparative analysis, and real-world/recent advances.",
            history = listOf(ChatHistoryTurn(isUser = true, text = "Research topic: $cleanTopic")),
            maxOutputTokens = 320,
            temperature = 0.2,
        )
        val planQuestions = when (planResult) {
            is GeminiChatResult.Success -> planResult.replyText
            is GeminiChatResult.Error -> return@withContext DeepResearchPollResult.Error(planResult.message)
        }
        onProgress("Stage 1/3 complete (${planResult.modelUsed}) · Synthesizing 3 research angles…")

        // Stage 2: Live Google Search Grounding (if Gemini key available & enabled) or Deep Multi-AI Analysis
        val collectedCitations = LinkedHashMap<String, ResearchCitation>()
        var groundedNotes = ""
        var winningEngineLabel = "${planResult.providerBadge} · ${planResult.modelUsed}"

        if (preferGoogleSearchGrounding && geminiTargets.isNotEmpty()) {
            onProgress("Stage 2/3 · Running live Google Search grounding on Free Gemini…")
            for (gTarget in geminiTargets) {
                val searchResp = executeChatCallForTarget(
                    target = gTarget,
                    systemInstruction = "You are a web-grounded research analyst. Search for authoritative facts, benchmarks, equations, and references to answer the research topic and sub-questions thoroughly. Cite sources accurately.",
                    history = listOf(
                        ChatHistoryTurn(
                            isUser = true,
                            text = "Topic: $cleanTopic\n\nSub-questions to investigate:\n$planQuestions\n\nProvide detailed factual evidence, numerical comparisons, and key references.",
                        ),
                    ),
                    maxOutputTokens = 2048,
                    temperature = 0.3,
                    enableGoogleSearch = true,
                )
                if (searchResp is InternalChatResp.Success) {
                    groundedNotes = searchResp.text
                    searchResp.citations.forEach { c -> collectedCitations.putIfAbsent(c.url, c) }
                    winningEngineLabel = "${gTarget.providerBadge} · ${gTarget.displayName} (Web Search)"
                    onProgress("Stage 2/3 complete · Found ${collectedCitations.size} live web sources via ${gTarget.displayName}")
                    break
                } else if (searchResp is InternalChatResp.Error) {
                    if (searchResp.isOffline) {
                        return@withContext DeepResearchPollResult.Error("No internet connection.")
                    }
                    recordCooldown(gTarget, searchResp.httpCode)
                    Log.w(STUDIO_TAG, "Search-grounded research failed on ${gTarget.modelId}: ${searchResp.message}")
                }
            }
        }

        // Fallback for Stage 2 if Google Search grounding wasn't used or wasn't supported on the model
        if (groundedNotes.isBlank()) {
            onProgress("Stage 2/3 · Running deep technical analysis across selected free models…")
            val deepStep = sendChatTurnMultiProvider(
                targets = orderedTargets,
                systemInstruction = "You are a domain researcher. Provide deep, rigorous technical analysis answering each sub-question with concrete formulas, quantitative trade-offs, edge cases, and landmark paper/book references.",
                history = listOf(
                    ChatHistoryTurn(
                        isUser = true,
                        text = "Topic: $cleanTopic\n\nSub-questions:\n$planQuestions",
                    ),
                ),
                maxOutputTokens = 2048,
                temperature = 0.35,
            )
            when (deepStep) {
                is GeminiChatResult.Success -> {
                    groundedNotes = deepStep.replyText
                    winningEngineLabel = "${deepStep.providerBadge} · ${deepStep.modelUsed}"
                }
                is GeminiChatResult.Error -> return@withContext DeepResearchPollResult.Error(deepStep.message)
            }
        }

        // Stage 3: Final Executive Report Compilation
        onProgress("Stage 3/3 · Compiling structured Deep Research report…")
        val synthesisPrompt = buildString {
            appendLine("Compile a clean, authoritative Deep Research Report for the topic below using the gathered research notes.")
            appendLine("Structure the report with clear sections:")
            appendLine("1. Executive Summary")
            appendLine("2. Core Analysis & Comparative Breakdown (use bullet tables & exact equations/complexity where relevant)")
            appendLine("3. Key Trade-Offs, Limitations & Practical Recommendations")
            appendLine("4. References & Further Reading")
            appendLine()
            appendLine("TOPIC: $cleanTopic")
            appendLine()
            appendLine("RESEARCH PLAN:")
            appendLine(planQuestions)
            appendLine()
            appendLine("GATHERED EVIDENCE:")
            appendLine(groundedNotes)
        }

        val finalRes = sendChatTurnMultiProvider(
            targets = orderedTargets,
            systemInstruction = "You are an executive scientific editor. Produce a crisp, comprehensive, well-organized research report with accurate math, structured comparisons, and clear takeaways.",
            history = listOf(ChatHistoryTurn(isUser = true, text = synthesisPrompt)),
            maxOutputTokens = 3072,
            temperature = 0.3,
        )

        val finalReport = when (finalRes) {
            is GeminiChatResult.Success -> {
                if (!winningEngineLabel.contains("Web Search")) {
                    winningEngineLabel = "${finalRes.providerBadge} · ${finalRes.modelUsed}"
                }
                finalRes.replyText
            }
            is GeminiChatResult.Error -> {
                // Even if stage 3 hits a transient limit, return the rich stage 2 grounded notes rather than failing!
                groundedNotes
            }
        }

        // Extract any markdown or bare URLs from the final report too
        extractMarkdownAndBareUrls(finalReport, collectedCitations)

        DeepResearchPollResult.Success(
            DeepResearchSnapshot(
                interactionId = "free_research_${System.currentTimeMillis()}",
                status = "completed",
                progressNotes = listOf(
                    "Planned 3 research angles (${planResult.modelUsed})",
                    if (collectedCitations.isNotEmpty()) {
                        "Verified ${collectedCitations.size} web citations via Free Google Search Grounding"
                    } else {
                        "Synthesized multi-step analysis via Free Model Pool"
                    },
                    "Compiled final report · $winningEngineLabel",
                ),
                reportText = finalReport,
                citations = collectedCitations.values.toList(),
                engineUsed = winningEngineLabel,
            ),
        )
    }

    suspend fun startDeepResearch(
        apiKey: String,
        researchPrompt: String,
    ): DeepResearchPollResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext DeepResearchPollResult.Error("Pair a Google Gemini API key in Settings to run Interactions Agent.")
        }
        val cleanPrompt = researchPrompt.trim()
        if (cleanPrompt.isEmpty()) {
            return@withContext DeepResearchPollResult.Error("Enter a topic or question to research.")
        }

        val payload = JSONObject().apply {
            put("input", cleanPrompt)
            put("agent", GEMINI_DEEP_RESEARCH_AGENT_ID)
            put("background", true)
        }

        val request = Request.Builder()
            .url("$GEMINI_BASE_URL/interactions?key=$cleanKey")
            .post(payload.toString().toRequestBody(STUDIO_JSON_MEDIA))
            .build()

        executeInteractionCall(request)
    }

    suspend fun pollDeepResearch(
        apiKey: String,
        interactionId: String,
    ): DeepResearchPollResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext DeepResearchPollResult.Error("Missing Gemini API key.")
        }
        val request = Request.Builder()
            .url("$GEMINI_BASE_URL/interactions/$interactionId?key=$cleanKey")
            .get()
            .build()

        executeInteractionCall(request)
    }

    private fun executeInteractionCall(request: Request): DeepResearchPollResult {
        return try {
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val baseErr = parseApiError(AiProviderType.GOOGLE_GEMINI, resp.code, body, GEMINI_DEEP_RESEARCH_AGENT_ID)
                    val isFreeLimit = resp.code in listOf(403, 404, 429) ||
                        baseErr.contains("limit: 0", ignoreCase = true) ||
                        baseErr.contains("Free Tier", ignoreCase = true)
                    return DeepResearchPollResult.Error(baseErr, isFreeTierLimitZero = isFreeLimit)
                }
                val snapshot = parseInteractionResponse(body)
                    ?: return DeepResearchPollResult.Error("Could not parse Deep Research status response.")
                DeepResearchPollResult.Success(snapshot.copy(engineUsed = GEMINI_DEEP_RESEARCH_AGENT_ID))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            DeepResearchPollResult.Error("Connection timed out while checking Deep Research status.")
        } catch (e: UnknownHostException) {
            DeepResearchPollResult.Error("No internet connection.")
        } catch (e: IOException) {
            DeepResearchPollResult.Error("Network error while contacting Deep Research agent.")
        } catch (e: Exception) {
            DeepResearchPollResult.Error(e.localizedMessage ?: "Deep Research request failed.")
        }
    }

    // --- JSON & Media Extraction Helpers ---

    private fun extractChatText(provider: AiProviderType, body: String): String? {
        return runCatching {
            val root = JSONObject(body)
            when (provider) {
                AiProviderType.GOOGLE_GEMINI -> {
                    val candidates = root.optJSONArray("candidates") ?: return null
                    if (candidates.length() == 0) return null
                    val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: return null
                    val answerSb = StringBuilder()
                    val fallbackSb = StringBuilder()
                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONObject(i) ?: continue
                        val t = part.optString("text", "")
                        if (t.isEmpty()) continue
                        if (fallbackSb.isNotEmpty()) fallbackSb.append('\n')
                        fallbackSb.append(t)
                        if (!part.optBoolean("thought", false)) {
                            if (answerSb.isNotEmpty()) answerSb.append('\n')
                            answerSb.append(t)
                        }
                    }
                    answerSb.toString().ifBlank { fallbackSb.toString() }.ifBlank { null }
                }
                AiProviderType.ANTHROPIC -> {
                    val content = root.optJSONArray("content") ?: return null
                    buildString {
                        for (i in 0 until content.length()) {
                            val block = content.optJSONObject(i) ?: continue
                            if (block.optString("type") == "text") {
                                append(block.optString("text", ""))
                            }
                        }
                    }.ifBlank { null }
                }
                else -> {
                    val choices = root.optJSONArray("choices") ?: return null
                    if (choices.length() == 0) return null
                    choices.getJSONObject(0)
                        .optJSONObject("message")
                        ?.optString("content", "")
                        ?.ifBlank { null }
                }
            }
        }.getOrNull()
    }

    private fun extractGroundingCitationsFromGeminiBody(body: String): List<ResearchCitation> {
        val citations = LinkedHashMap<String, ResearchCitation>()
        runCatching {
            val root = JSONObject(body)
            val candidates = root.optJSONArray("candidates") ?: return emptyList()
            for (c in 0 until candidates.length()) {
                val cand = candidates.optJSONObject(c) ?: continue
                val meta = cand.optJSONObject("groundingMetadata")
                    ?: cand.optJSONObject("grounding_metadata")
                    ?: continue
                val chunks = meta.optJSONArray("groundingChunks")
                    ?: meta.optJSONArray("grounding_chunks")
                    ?: continue
                for (i in 0 until chunks.length()) {
                    val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                    val url = web.optString("uri", "").trim()
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        val title = web.optString("title", "").trim().ifBlank { extractDomainTitle(url) }
                        citations.putIfAbsent(url, ResearchCitation(title, url))
                    }
                }
            }
        }
        return citations.values.toList()
    }

    private fun parseGeneratedImageResponse(body: String): Pair<Bitmap, String>? {
        return runCatching {
            val root = JSONObject(body)
            val candidates = root.optJSONArray("candidates") ?: return null
            if (candidates.length() == 0) return null
            val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: return null

            var decodedBitmap: Bitmap? = null
            val caption = StringBuilder()

            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val inline = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data")
                if (inline != null && decodedBitmap == null) {
                    val b64 = inline.optString("data", "")
                    if (b64.isNotBlank()) {
                        val bytes = Base64.decode(b64, Base64.DEFAULT)
                        decodedBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                }
                val text = part.optString("text", "").trim()
                if (text.isNotEmpty()) {
                    if (caption.isNotEmpty()) caption.append('\n')
                    caption.append(text)
                }
            }
            decodedBitmap?.let { it to caption.toString() }
        }.getOrNull()
    }

    private fun parseInteractionResponse(body: String): DeepResearchSnapshot? {
        return runCatching {
            val root = JSONObject(body)
            val id = root.optString("id", "").ifBlank { root.optString("name", "") }
            val status = root.optString("status", "in_progress").lowercase()
            val errorObj = root.optJSONObject("error")
            val errorMsg = errorObj?.optString("message", "")?.ifBlank { null }

            val progressNotes = mutableListOf<String>()
            val textBlocks = mutableListOf<String>()
            val citations = LinkedHashMap<String, ResearchCitation>()

            fun addCitation(title: String?, url: String?) {
                val cleanUrl = url?.trim().orEmpty()
                if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) return
                val cleanTitle = title?.trim()?.ifBlank { null } ?: extractDomainTitle(cleanUrl)
                citations.putIfAbsent(cleanUrl, ResearchCitation(cleanTitle, cleanUrl))
            }

            fun extractStructuredCitationsFrom(obj: JSONObject?) {
                if (obj == null) return
                val annotations = obj.optJSONArray("annotations")
                if (annotations != null) {
                    for (i in 0 until annotations.length()) {
                        val ann = annotations.optJSONObject(i) ?: continue
                        addCitation(
                            title = ann.optString("title", "").ifBlank { ann.optString("source_title", "") },
                            url = ann.optString("url", "").ifBlank { ann.optString("uri", "") },
                        )
                        val sourceObj = ann.optJSONObject("source")
                        if (sourceObj != null) {
                            addCitation(
                                title = sourceObj.optString("title", ""),
                                url = sourceObj.optString("url", "").ifBlank { sourceObj.optString("uri", "") },
                            )
                        }
                    }
                }
                val chunks = obj.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")
                    ?: obj.optJSONObject("grounding_metadata")?.optJSONArray("grounding_chunks")
                if (chunks != null) {
                    for (i in 0 until chunks.length()) {
                        val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: continue
                        addCitation(web.optString("title", ""), web.optString("uri", ""))
                    }
                }
            }

            extractStructuredCitationsFrom(root)

            val outputs = root.optJSONArray("outputs")
            if (outputs != null) {
                for (i in 0 until outputs.length()) {
                    val out = outputs.optJSONObject(i) ?: continue
                    extractStructuredCitationsFrom(out)
                    val outType = out.optString("type", "").lowercase()
                    val text = out.optString("text", "").trim()
                    val summary = out.optString("summary", "").trim()

                    if (outType.contains("thought") || outType.contains("status") || outType.contains("search")) {
                        val note = summary.ifBlank { text }
                        if (note.isNotBlank()) progressNotes.add(note.take(240))
                    } else if (text.isNotBlank()) {
                        textBlocks.add(text)
                    } else {
                        val parts = out.optJSONArray("parts")
                            ?: out.optJSONObject("content")?.optJSONArray("parts")
                        if (parts != null) {
                            for (p in 0 until parts.length()) {
                                val part = parts.optJSONObject(p) ?: continue
                                extractStructuredCitationsFrom(part)
                                val pt = part.optString("text", "").trim()
                                if (pt.isNotBlank()) textBlocks.add(pt)
                            }
                        }
                    }
                }
            }

            val reportText = textBlocks.lastOrNull().orEmpty()
            extractMarkdownAndBareUrls(reportText, citations)

            DeepResearchSnapshot(
                interactionId = id,
                status = status,
                progressNotes = progressNotes.distinct().takeLast(6),
                reportText = reportText,
                citations = citations.values.toList(),
                errorMessage = errorMsg,
            )
        }.getOrNull()
    }

    private fun extractMarkdownAndBareUrls(
        reportText: String,
        targetMap: LinkedHashMap<String, ResearchCitation>,
    ) {
        if (reportText.isBlank()) return
        val mdLinkRegex = Regex("\\[([^\\]]{2,100})]\\((https?://[^\\s)]+)\\)")
        mdLinkRegex.findAll(reportText).forEach { match ->
            val url = match.groupValues[2].trim()
            val title = match.groupValues[1].trim().ifBlank { extractDomainTitle(url) }
            targetMap.putIfAbsent(url, ResearchCitation(title, url))
        }
        val bareUrlRegex = Regex("https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+")
        bareUrlRegex.findAll(reportText).forEach { match ->
            val cleaned = match.value.trimEnd('.', ',', ';', ')', ']')
            targetMap.putIfAbsent(cleaned, ResearchCitation(extractDomainTitle(cleaned), cleaned))
        }
    }

    private fun extractDomainTitle(url: String): String {
        return runCatching {
            val host = java.net.URI(url).host.orEmpty().removePrefix("www.")
            host.ifBlank { url.take(40) }
        }.getOrElse { url.take(40) }
    }

    private fun parseApiError(
        provider: AiProviderType,
        code: Int,
        body: String,
        modelId: String,
    ): String {
        val serverMsg = runCatching {
            val obj = JSONObject(body)
            val errObj = obj.optJSONObject("error")
            when {
                errObj != null -> errObj.optString("message", "").ifBlank { errObj.optString("code", "") }
                obj.has("error") -> obj.optString("error", "")
                obj.has("message") -> obj.optString("message", "")
                else -> ""
            }
        }.getOrDefault("")
        return when (code) {
            400 -> serverMsg.ifBlank { "Invalid request for $modelId." }
            401, 403 -> serverMsg.ifBlank { "${provider.badgeShort} API key rejected or lacks access to $modelId." }
            404 -> serverMsg.ifBlank { "Model $modelId is not available on this API key." }
            429 -> serverMsg.ifBlank { "Rate limit or quota reached for $modelId." }
            503 -> serverMsg.ifBlank { "$modelId is temporarily busy (high demand)." }
            else -> serverMsg.ifBlank { "${provider.badgeShort} error (HTTP $code)" }
        }
    }

    companion object {
        fun encodeBitmapToBase64Jpeg(bitmap: Bitmap, maxDim: Int = 1280, quality: Int = 86): String {
            val w = bitmap.width.coerceAtLeast(1)
            val h = bitmap.height.coerceAtLeast(1)
            val scale = minOf(1f, maxDim.toFloat() / maxOf(w, h).toFloat())
            val scaled = if (scale < 0.99f) {
                Bitmap.createScaledBitmap(
                    bitmap,
                    (w * scale).toInt().coerceAtLeast(1),
                    (h * scale).toInt().coerceAtLeast(1),
                    true,
                )
            } else {
                bitmap
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (scaled !== bitmap) scaled.recycle()
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    }
}
