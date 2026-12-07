package com.example.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import android.util.Log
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
import java.util.concurrent.TimeUnit

private const val STUDIO_TAG = "GeminiStudioClient"
private val STUDIO_JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
private const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
const val GEMINI_IMAGE_MODEL_ID = "gemini-nano-banana-2.1"
const val GEMINI_DEEP_RESEARCH_AGENT_ID = "deep-research-preview-04-2026"

enum class GeminiChatModel(
    val modelId: String,
    val shortLabel: String,
    val purposeTag: String,
) {
    CARBON("gemini-4-carbon", "4 Carbon", "Deep reasoning"),
    NEON("gemini-4-neon", "4 Neon", "Complex interactive"),
    HYDROGEN("gemini-4-hydrogen", "4 Hydrogen", "General tasks"),
    FLASH_LITE("gemini-3.5-flash-lite", "3.5 Flash-Lite", "Ultra-fast"),
}

enum class ChatRolePreset(
    val title: String,
    val systemInstruction: String,
    val suggestedModel: GeminiChatModel,
) {
    MATH_TUTOR(
        title = "Math Tutor",
        systemInstruction = "You are an expert mathematics tutor inside LiveMaths Note. Explain concepts step-by-step, check handwritten equations or matrices when attached, point out subtle algebraic errors gently, and end with a clear final answer.",
        suggestedModel = GeminiChatModel.HYDROGEN,
    ),
    DEEP_PROOF(
        title = "Deep Proof",
        systemInstruction = "You are a rigorous mathematical researcher and proof specialist. Perform deep step-by-step derivations, check boundary conditions and edge cases, verify matrix invertibility or convergence criteria, and state assumptions explicitly.",
        suggestedModel = GeminiChatModel.CARBON,
    ),
    INTERACTIVE_COACH(
        title = "Interactive Coach",
        systemInstruction = "You are an interactive STEM mentor inside LiveMaths Note. Walk the student through complex multi-step problems conversationally, offer hints before giving away solutions when asked, and adapt explanations to their notes.",
        suggestedModel = GeminiChatModel.NEON,
    ),
    QUICK_HELPER(
        title = "Quick Helper",
        systemInstruction = "You are a concise, fast study assistant inside LiveMaths Note. Give crisp formulas, quick definitions, unit conversions, and direct answers in just a few lines.",
        suggestedModel = GeminiChatModel.FLASH_LITE,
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
        val latencyMs: Long,
    ) : GeminiChatResult

    data class Error(val message: String) : GeminiChatResult
}

sealed interface GeminiImageResult {
    data class Success(
        val bitmap: Bitmap,
        val captionText: String,
        val latencyMs: Long,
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
    val errorMessage: String? = null,
)

sealed interface DeepResearchPollResult {
    data class Success(val snapshot: DeepResearchSnapshot) : DeepResearchPollResult
    data class Error(val message: String) : DeepResearchPollResult
}

/**
 * Direct OkHttp HTTP/2 REST client for Gemini Studio features (Firebase-free):
 * 1. Multi-turn Gemini Chat (`gemini-4-carbon`, `gemini-4-neon`, `gemini-4-hydrogen`, `gemini-3.1-flash-lite`)
 * 2. Image Creation & Editing (`gemini-nano-banana-2.1`)
 * 3. Autonomous Deep Research via Gemini Interactions API (`deep-research-preview-04-2026`)
 */
class GeminiStudioClient {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
        .pingInterval(25, TimeUnit.SECONDS)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(75, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // --- 1. Multi-Turn Gemini Chatbot ---

    suspend fun sendChatTurn(
        apiKey: String,
        modelId: String,
        fallbackModelId: String?,
        systemInstruction: String,
        history: List<ChatHistoryTurn>,
    ): GeminiChatResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext GeminiChatResult.Error("Pair a Google Gemini API key in Settings first.")
        }

        val startMs = SystemClock.elapsedRealtime()
        val firstAttempt = executeChatCall(cleanKey, modelId, systemInstruction, history)
        if (firstAttempt is InternalChatResp.Success) {
            return@withContext GeminiChatResult.Success(
                replyText = firstAttempt.text,
                modelUsed = modelId,
                latencyMs = SystemClock.elapsedRealtime() - startMs,
            )
        }

        val err = firstAttempt as InternalChatResp.Error
        if (err.httpCode == 404) {
            val fallbacks = listOfNotNull(fallbackModelId, "gemini-3.5-flash-lite", "gemini-4-hydrogen")
                .filter { it.isNotBlank() && it != modelId && !it.startsWith("gemini-2.") }
                .distinct()
            for (alt in fallbacks) {
                Log.w(STUDIO_TAG, "Model $modelId returned 404 on this key; retrying with $alt")
                val retry = executeChatCall(cleanKey, alt, systemInstruction, history)
                if (retry is InternalChatResp.Success) {
                    return@withContext GeminiChatResult.Success(
                        replyText = retry.text,
                        modelUsed = alt,
                        latencyMs = SystemClock.elapsedRealtime() - startMs,
                    )
                }
            }
        }
        GeminiChatResult.Error(err.message)
    }

    private sealed interface InternalChatResp {
        data class Success(val text: String) : InternalChatResp
        data class Error(val message: String, val httpCode: Int = 0) : InternalChatResp
    }

    private fun executeChatCall(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        history: List<ChatHistoryTurn>,
    ): InternalChatResp {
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
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.5)
                    .put("maxOutputTokens", 2048),
            )
        }

        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(STUDIO_JSON_MEDIA))
            .build()

        return try {
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return InternalChatResp.Error(parseApiError(resp.code, body, modelId), resp.code)
                }
                val text = extractCandidateText(body)
                if (text.isNullOrBlank()) {
                    InternalChatResp.Error("Gemini returned an empty response.")
                } else {
                    InternalChatResp.Success(text.trim())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            InternalChatResp.Error("Gemini timed out — try again or pick a faster model.")
        } catch (e: UnknownHostException) {
            InternalChatResp.Error("No internet connection.")
        } catch (e: IOException) {
            InternalChatResp.Error("Network error while contacting Gemini.")
        } catch (e: Exception) {
            InternalChatResp.Error(e.localizedMessage ?: "Chat request failed.")
        }
    }

    // --- 2. Image Creation & Editing (gemini-nano-banana-2.1) ---

    suspend fun generateOrEditImage(
        apiKey: String,
        prompt: String,
        inputBitmap: Bitmap? = null,
    ): GeminiImageResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext GeminiImageResult.Error("Pair a Google Gemini API key in Settings first.")
        }
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) {
            return@withContext GeminiImageResult.Error("Enter a prompt describing the image to create or edit.")
        }

        val startMs = SystemClock.elapsedRealtime()
        val parts = JSONArray()
        if (inputBitmap != null) {
            val encoded = encodeBitmapToBase64Jpeg(inputBitmap, maxDim = 1280, quality = 90)
            parts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", encoded),
                ),
            )
        }
        parts.put(JSONObject().put("text", cleanPrompt))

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

        val url = "$GEMINI_BASE_URL/models/$GEMINI_IMAGE_MODEL_ID:generateContent?key=$cleanKey"
        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(STUDIO_JSON_MEDIA))
            .build()

        try {
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext GeminiImageResult.Error(parseApiError(resp.code, body, GEMINI_IMAGE_MODEL_ID))
                }
                val parsed = parseGeneratedImageResponse(body)
                    ?: return@withContext GeminiImageResult.Error(
                        "No image was returned by $GEMINI_IMAGE_MODEL_ID. Try refining your prompt.",
                    )
                GeminiImageResult.Success(
                    bitmap = parsed.first,
                    captionText = parsed.second,
                    latencyMs = SystemClock.elapsedRealtime() - startMs,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            GeminiImageResult.Error("Image generation timed out — please try again.")
        } catch (e: UnknownHostException) {
            GeminiImageResult.Error("No internet connection.")
        } catch (e: IOException) {
            GeminiImageResult.Error("Network error during image generation.")
        } catch (e: Exception) {
            GeminiImageResult.Error(e.localizedMessage ?: "Image generation failed.")
        }
    }

    // --- 3. Autonomous Deep Research via Gemini Interactions API ---

    suspend fun startDeepResearch(
        apiKey: String,
        researchPrompt: String,
    ): DeepResearchPollResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext DeepResearchPollResult.Error("Pair a Google Gemini API key in Settings to run Deep Research.")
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
                    val baseErr = parseApiError(resp.code, body, GEMINI_DEEP_RESEARCH_AGENT_ID)
                    val helpful = if (resp.code == 403 || resp.code == 404 || resp.code == 429) {
                        "$baseErr (Deep Research requires a Gemini API key with Interactions API / paid tier enabled.)"
                    } else {
                        baseErr
                    }
                    return DeepResearchPollResult.Error(helpful)
                }
                val snapshot = parseInteractionResponse(body)
                    ?: return DeepResearchPollResult.Error("Could not parse Deep Research status response.")
                DeepResearchPollResult.Success(snapshot)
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

    // --- JSON & Media Helpers ---

    private fun extractCandidateText(body: String): String? {
        return runCatching {
            val root = JSONObject(body)
            val candidates = root.optJSONArray("candidates") ?: return null
            if (candidates.length() == 0) return null
            val parts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts") ?: return null
            buildString {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val t = part.optString("text", "")
                    if (t.isNotEmpty()) {
                        if (isNotEmpty()) append('\n')
                        append(t)
                    }
                }
            }.ifBlank { null }
        }.getOrNull()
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
                        // Some Interactions API shapes nest content -> parts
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

            // Also parse Markdown links [Title](https://...) and bare URLs from the report for clickable citations
            if (reportText.isNotBlank()) {
                val mdLinkRegex = Regex("\\[([^\\]]{2,100})]\\((https?://[^\\s)]+)\\)")
                mdLinkRegex.findAll(reportText).forEach { match ->
                    addCitation(match.groupValues[1], match.groupValues[2])
                }
                val bareUrlRegex = Regex("https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+")
                bareUrlRegex.findAll(reportText).forEach { match ->
                    val cleaned = match.value.trimEnd('.', ',', ';', ')', ']')
                    addCitation(null, cleaned)
                }
            }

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

    private fun extractDomainTitle(url: String): String {
        return runCatching {
            val host = java.net.URI(url).host.orEmpty().removePrefix("www.")
            host.ifBlank { url.take(40) }
        }.getOrElse { url.take(40) }
    }

    private fun parseApiError(code: Int, body: String, modelId: String): String {
        val serverMsg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message", "").orEmpty()
        }.getOrDefault("")
        return when (code) {
            400 -> serverMsg.ifBlank { "Invalid request for $modelId." }
            401, 403 -> serverMsg.ifBlank { "Gemini API key rejected or lacks access to $modelId." }
            404 -> serverMsg.ifBlank { "Model $modelId is not available on this API key." }
            429 -> serverMsg.ifBlank { "Rate limit or quota reached for $modelId." }
            else -> serverMsg.ifBlank { "Gemini error (HTTP $code)" }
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
