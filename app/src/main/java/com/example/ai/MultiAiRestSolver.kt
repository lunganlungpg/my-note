package com.example.ai

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.example.math.ContextBitmapRenderer
import com.example.model.AiProviderType
import com.example.model.PairedAiProvider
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
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

private const val TAG = "MultiAiRestSolver"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

/**
 * High-speed HTTP/2 pooled REST vision client supporting multiple AI providers:
 * Google Gemini API, OpenAI, Anthropic Claude, Groq, OpenRouter, and xAI Grok.
 * Automatically detects and pairs pasted API keys via prefix fingerprinting + live verification.
 */
class MultiAiRestSolver {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
        .pingInterval(25, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(26, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun resetConnectionPool() {
        runCatching { client.connectionPool.evictAll() }
    }

    suspend fun solveWithProvider(
        bitmap: Bitmap,
        paired: PairedAiProvider,
        highAccuracy: Boolean,
    ): MathSolveResult = withContext(Dispatchers.IO) {
        val startMs = SystemClock.elapsedRealtime()
        val primaryModelId = if (highAccuracy) paired.accuracyModelId else paired.fastModelId
        val fallbackModelId = if (highAccuracy) paired.fastModelId else paired.accuracyModelId
        val base64Jpeg = ContextBitmapRenderer.bitmapToBase64Jpeg(bitmap, quality = if (highAccuracy) 92 else 84)

        var textResult = executeVisionRequestWithRecovery(
            provider = paired.provider,
            apiKey = paired.apiKey,
            modelId = primaryModelId,
            systemPrompt = MathSolverContract.SYSTEM_PROMPT,
            userPrompt = MathSolverContract.USER_PROMPT,
            base64Jpeg = base64Jpeg,
        )

        // Seamless bidirectional fallback between fast and accuracy models if primary hits
        // rate limit (429), 404, 5xx, or transient timeout — prevents multi-day quota stalls
        if (textResult is RawTextResult.Error && textResult.retryableWithAlternateModel && fallbackModelId != primaryModelId) {
            Log.w(TAG, "${paired.provider.badgeShort} ($primaryModelId) failed: ${textResult.message}; trying fallback model $fallbackModelId")
            val fallbackRes = executeVisionRequestWithRecovery(
                provider = paired.provider,
                apiKey = paired.apiKey,
                modelId = fallbackModelId,
                systemPrompt = MathSolverContract.SYSTEM_PROMPT,
                userPrompt = MathSolverContract.USER_PROMPT,
                base64Jpeg = base64Jpeg,
            )
            if (fallbackRes is RawTextResult.Success) {
                textResult = fallbackRes
            }
        }

        var parsedResult = when (val finalResult = textResult) {
            is RawTextResult.Success -> {
                val elapsed = SystemClock.elapsedRealtime() - startMs
                MathSolverContract.parseSolutionJson(
                    rawJson = finalResult.text,
                    latencyMs = elapsed,
                    providerName = paired.provider.badgeShort,
                )
            }
            is RawTextResult.Error -> MathSolveResult.Error(finalResult.message)
        }

        // If fast model returned unparseable text or failed to read the expression, seamlessly retry accuracy model once
        if (parsedResult is MathSolveResult.Error &&
            textResult is RawTextResult.Success &&
            !highAccuracy &&
            fallbackModelId != primaryModelId
        ) {
            Log.w(TAG, "${paired.provider.badgeShort} ($primaryModelId) parse/read error; retrying with $fallbackModelId")
            val retryText = executeVisionRequestWithRecovery(
                provider = paired.provider,
                apiKey = paired.apiKey,
                modelId = fallbackModelId,
                systemPrompt = MathSolverContract.SYSTEM_PROMPT,
                userPrompt = MathSolverContract.USER_PROMPT,
                base64Jpeg = base64Jpeg,
            )
            if (retryText is RawTextResult.Success) {
                val retryElapsed = SystemClock.elapsedRealtime() - startMs
                val retryParsed = MathSolverContract.parseSolutionJson(
                    rawJson = retryText.text,
                    latencyMs = retryElapsed,
                    providerName = paired.provider.badgeShort,
                )
                if (retryParsed !is MathSolveResult.Error) {
                    parsedResult = retryParsed
                }
            }
        }

        parsedResult
    }

    suspend fun transcribeWithProvider(
        bitmap: Bitmap,
        paired: PairedAiProvider,
    ): HandwritingOcrResult = withContext(Dispatchers.IO) {
        val startMs = SystemClock.elapsedRealtime()
        val base64Jpeg = ContextBitmapRenderer.bitmapToBase64Jpeg(bitmap, quality = 82)

        when (val textResult = executeVisionRequestWithRecovery(
            provider = paired.provider,
            apiKey = paired.apiKey,
            modelId = paired.fastModelId,
            systemPrompt = MathSolverContract.OCR_SYSTEM_PROMPT,
            userPrompt = MathSolverContract.OCR_USER_PROMPT,
            base64Jpeg = base64Jpeg,
        )) {
            is RawTextResult.Success -> {
                val elapsed = SystemClock.elapsedRealtime() - startMs
                HandwritingOcrResult.Success(
                    text = when (val parsed = MathSolverContract.parseOcrJson(textResult.text, elapsed, paired.provider.badgeShort)) {
                        is HandwritingOcrResult.Success -> parsed.text
                        is HandwritingOcrResult.Error -> return@withContext parsed
                    },
                    latencyMs = elapsed,
                    providerName = paired.provider.badgeShort,
                )
            }
            is RawTextResult.Error -> HandwritingOcrResult.Error(textResult.message)
        }
    }

    /**
     * Automatically detects which AI provider owns the given key, tests live connectivity,
     * measures round-trip latency, and returns the paired provider + optimal vision models.
     */
    suspend fun autoDetectAndPairKey(
        rawApiKey: String,
        preferredProvider: AiProviderType? = null,
    ): AutoPairResult = withContext(Dispatchers.IO) {
        val apiKey = rawApiKey.trim()
        if (apiKey.length < 10) {
            return@withContext AutoPairResult.Error("Paste a complete API key first.")
        }

        val prefixDetected = preferredProvider ?: AiProviderDetector.detectFromPrefix(apiKey)

        // Build ordered probe list: prefix match first; if ambiguous, probe all providers cleanly
        val candidates = if (prefixDetected != null) {
            listOf(prefixDetected)
        } else {
            AiProviderDetector.externalProviders
        }

        var lastError = "Could not verify API key with any supported AI provider."
        for (provider in candidates) {
            val probe = pingProvider(provider, apiKey)
            if (probe is AutoPairResult.Success) {
                return@withContext probe
            } else if (probe is AutoPairResult.Error) {
                lastError = probe.message
                if (prefixDetected != null) {
                    return@withContext AutoPairResult.Error(lastError, detectedProvider = provider)
                }
            }
        }
        AutoPairResult.Error(lastError, detectedProvider = prefixDetected)
    }

    private fun pingProvider(provider: AiProviderType, apiKey: String): AutoPairResult {
        val candidateModels = when (provider) {
            AiProviderType.GOOGLE_GEMINI -> listOf(
                "gemini-2.5-flash-lite",
                "gemini-2.5-flash",
                "gemini-2.0-flash",
            ).distinct()
            else -> listOf(provider.defaultFastModel)
        }

        var lastError: AutoPairResult.Error? = null
        for (modelCandidate in candidateModels) {
            val startMs = SystemClock.elapsedRealtime()
            val request = buildTextPingRequest(provider, apiKey, modelCandidate)
            try {
                client.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    val elapsed = SystemClock.elapsedRealtime() - startMs
                    if (response.isSuccessful) {
                        val accModel = when {
                            provider == AiProviderType.GOOGLE_GEMINI && modelCandidate == "gemini-2.5-flash-lite" -> "gemini-2.5-flash"
                            provider == AiProviderType.GOOGLE_GEMINI -> modelCandidate
                            else -> provider.defaultAccuracyModel
                        }
                        return AutoPairResult.Success(
                            provider = provider,
                            fastModelId = modelCandidate,
                            accuracyModelId = accModel,
                            latencyMs = elapsed,
                        )
                    } else {
                        val err = AutoPairResult.Error(
                            message = mapHttpError(provider, response.code, body),
                            detectedProvider = provider,
                        )
                        lastError = err
                        // Try next model candidate on 404 (model not found on this key)
                        if (response.code != 404) return err
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocketTimeoutException) {
                return AutoPairResult.Error("${provider.badgeShort} timed out — check network", provider)
            } catch (e: UnknownHostException) {
                return AutoPairResult.Error("Offline — no internet connection", provider)
            } catch (e: Exception) {
                return AutoPairResult.Error(e.localizedMessage ?: "Failed to connect to ${provider.badgeShort}", provider)
            }
        }
        return lastError ?: AutoPairResult.Error("Failed to verify ${provider.badgeShort} key", provider)
    }

    private sealed interface RawTextResult {
        data class Success(val text: String) : RawTextResult
        data class Error(
            val message: String,
            val retryableSocketOrTransient: Boolean = false,
            val retryableWithAlternateModel: Boolean = false,
        ) : RawTextResult
    }

    /**
     * Executes a vision request and automatically evicts stale HTTP/2 sockets + retries once
     * if a half-open connection or transient 5xx error occurs (common after hours/days in Doze).
     */
    private fun executeVisionRequestWithRecovery(
        provider: AiProviderType,
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        base64Jpeg: String,
    ): RawTextResult {
        val first = executeVisionRequest(provider, apiKey, modelId, systemPrompt, userPrompt, base64Jpeg)
        if (first is RawTextResult.Error && first.retryableSocketOrTransient) {
            Log.w(TAG, "${provider.badgeShort} transient failure (${first.message}); evicting stale sockets and retrying")
            resetConnectionPool()
            return executeVisionRequest(provider, apiKey, modelId, systemPrompt, userPrompt, base64Jpeg)
        }
        return first
    }

    private fun executeVisionRequest(
        provider: AiProviderType,
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        base64Jpeg: String,
    ): RawTextResult {
        val request = when (provider) {
            AiProviderType.GOOGLE_GEMINI -> buildGeminiVisionRequest(apiKey, modelId, systemPrompt, userPrompt, base64Jpeg)
            AiProviderType.ANTHROPIC -> buildAnthropicVisionRequest(apiKey, modelId, systemPrompt, userPrompt, base64Jpeg)
            AiProviderType.OPENAI -> buildOpenAiCompatVisionRequest(
                url = "https://api.openai.com/v1/chat/completions",
                apiKey = apiKey,
                modelId = modelId,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                base64Jpeg = base64Jpeg,
            )
            AiProviderType.GROQ -> buildOpenAiCompatVisionRequest(
                url = "https://api.groq.com/openai/v1/chat/completions",
                apiKey = apiKey,
                modelId = modelId,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                base64Jpeg = base64Jpeg,
            )
            AiProviderType.OPENROUTER -> buildOpenAiCompatVisionRequest(
                url = "https://openrouter.ai/api/v1/chat/completions",
                apiKey = apiKey,
                modelId = modelId,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                base64Jpeg = base64Jpeg,
                extraHeaders = mapOf("HTTP-Referer" to "https://livemathsnote.app", "X-Title" to "LiveMaths Note"),
            )
            AiProviderType.XAI -> buildOpenAiCompatVisionRequest(
                url = "https://api.x.ai/v1/chat/completions",
                apiKey = apiKey,
                modelId = modelId,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                base64Jpeg = base64Jpeg,
            )
        }

        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val code = response.code
                    return RawTextResult.Error(
                        message = mapHttpError(provider, code, body),
                        retryableSocketOrTransient = code in listOf(500, 502, 503, 504),
                        retryableWithAlternateModel = code in listOf(404, 429, 500, 502, 503, 504),
                    )
                }
                val text = extractProviderText(provider, body)
                    ?: return RawTextResult.Error(
                        message = "Empty response from ${provider.badgeShort}",
                        retryableSocketOrTransient = true,
                        retryableWithAlternateModel = true,
                    )
                RawTextResult.Success(text)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            Log.e(TAG, "${provider.badgeShort} vision request timed out", e)
            RawTextResult.Error(
                message = "${provider.badgeShort} timed out",
                retryableSocketOrTransient = true,
                retryableWithAlternateModel = true,
            )
        } catch (e: UnknownHostException) {
            RawTextResult.Error("No internet connection")
        } catch (e: IOException) {
            Log.e(TAG, "${provider.badgeShort} network error", e)
            RawTextResult.Error(
                message = "Network error — check your connection",
                retryableSocketOrTransient = true,
            )
        } catch (e: Exception) {
            Log.e(TAG, "${provider.badgeShort} unexpected error", e)
            RawTextResult.Error(e.localizedMessage ?: "AI request failed")
        }
    }

    private fun buildTextPingRequest(
        provider: AiProviderType,
        apiKey: String,
        modelId: String,
    ): Request = when (provider) {
        AiProviderType.GOOGLE_GEMINI -> {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$apiKey"
            val payload = JSONObject()
                .put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "2+2="))),
                    ),
                )
                .put("generationConfig", JSONObject().put("temperature", 0.0).put("maxOutputTokens", 12))
            Request.Builder().url(url).post(payload.toString().toRequestBody(JSON_MEDIA_TYPE)).build()
        }
        AiProviderType.ANTHROPIC -> {
            val payload = JSONObject()
                .put("model", modelId)
                .put("max_tokens", 12)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Reply 4")))
            Request.Builder()
                .url("https://api.anthropic.com/v1/messages")
                .header("x-api-key", apiKey)
                .header("anthropic-version", "2023-06-01")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
        }
        else -> {
            val url = when (provider) {
                AiProviderType.OPENAI -> "https://api.openai.com/v1/chat/completions"
                AiProviderType.GROQ -> "https://api.groq.com/openai/v1/chat/completions"
                AiProviderType.OPENROUTER -> "https://openrouter.ai/api/v1/chat/completions"
                AiProviderType.XAI -> "https://api.x.ai/v1/chat/completions"
                else -> "https://api.openai.com/v1/chat/completions"
            }
            val payload = JSONObject()
                .put("model", modelId)
                .put("max_tokens", 12)
                .put("temperature", 0.0)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Reply 4")))
            Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $apiKey")
                .apply {
                    if (provider == AiProviderType.OPENROUTER) {
                        header("HTTP-Referer", "https://livemathsnote.app")
                        header("X-Title", "LiveMaths Note")
                    }
                }
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
        }
    }

    private fun buildGeminiVisionRequest(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        base64Jpeg: String,
    ): Request {
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent?key=$apiKey"
        val payload = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))),
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put(
                            "parts",
                            JSONArray()
                                .put(
                                    JSONObject().put(
                                        "inline_data",
                                        JSONObject()
                                            .put("mime_type", "image/jpeg")
                                            .put("data", base64Jpeg),
                                    ),
                                )
                                .put(JSONObject().put("text", userPrompt)),
                        ),
                ),
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.0)
                    .put("responseMimeType", "application/json")
                    .put("maxOutputTokens", 4096),
            )
        }
        return Request.Builder()
            .url(endpoint)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    private fun buildAnthropicVisionRequest(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        base64Jpeg: String,
    ): Request {
        val contentArr = JSONArray()
            .put(
                JSONObject()
                    .put("type", "image")
                    .put(
                        "source",
                        JSONObject()
                            .put("type", "base64")
                            .put("media_type", "image/jpeg")
                            .put("data", base64Jpeg),
                    ),
            )
            .put(JSONObject().put("type", "text").put("text", userPrompt))

        val payload = JSONObject()
            .put("model", modelId)
            .put("max_tokens", 1024)
            .put("temperature", 0.0)
            .put("system", systemPrompt)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", contentArr)))

        return Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    private fun buildOpenAiCompatVisionRequest(
        url: String,
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userPrompt: String,
        base64Jpeg: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Request {
        val userContent = JSONArray()
            .put(
                JSONObject()
                    .put("type", "image_url")
                    .put(
                        "image_url",
                        JSONObject()
                            .put("url", "data:image/jpeg;base64,$base64Jpeg")
                            .put("detail", "auto"),
                    ),
            )
            .put(JSONObject().put("type", "text").put("text", userPrompt))

        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", systemPrompt))
            .put(JSONObject().put("role", "user").put("content", userContent))

        val payload = JSONObject()
            .put("model", modelId)
            .put("temperature", 0.0)
            .put("max_tokens", 1024)
            .put("messages", messages)

        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
            .apply { extraHeaders.forEach { (k, v) -> header(k, v) } }
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
    }

    private fun extractProviderText(provider: AiProviderType, rawResponse: String): String? {
        return runCatching {
            val root = JSONObject(rawResponse)
            when (provider) {
                AiProviderType.GOOGLE_GEMINI -> {
                    val candidates = root.optJSONArray("candidates") ?: return null
                    if (candidates.length() == 0) return null
                    val parts = candidates.getJSONObject(0)
                        .optJSONObject("content")
                        ?.optJSONArray("parts") ?: return null
                    val answerSb = StringBuilder()
                    val fallbackSb = StringBuilder()
                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONObject(i) ?: continue
                        val txt = part.optString("text", "")
                        if (txt.isEmpty()) continue
                        fallbackSb.append(txt)
                        // Skip Gemini 2.5+ internal thinking parts so thoughts never corrupt JSON parsing
                        if (!part.optBoolean("thought", false)) {
                            answerSb.append(txt)
                        }
                    }
                    answerSb.toString().ifBlank { fallbackSb.toString() }.ifBlank { null }
                }
                AiProviderType.ANTHROPIC -> {
                    val content = root.optJSONArray("content") ?: return null
                    val sb = StringBuilder()
                    for (i in 0 until content.length()) {
                        val block = content.optJSONObject(i)
                        if (block?.optString("type") == "text") {
                            sb.append(block.optString("text", ""))
                        }
                    }
                    sb.toString().ifBlank { null }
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

    private fun mapHttpError(provider: AiProviderType, code: Int, body: String): String {
        val apiMsg = runCatching {
            val obj = JSONObject(body)
            obj.optJSONObject("error")?.optString("message", "")
                ?.ifBlank { obj.optString("message", "") }
        }.getOrNull().orEmpty()

        return when (code) {
            401, 403 -> "${provider.badgeShort}: Invalid or unauthorized API key ($code)"
            429 -> "${provider.badgeShort} rate limit (429) — retrying or switch provider"
            500, 502, 503, 504 -> "${provider.badgeShort} busy ($code) — tap ? to retry"
            else -> "${provider.badgeShort} ($code): ${apiMsg.ifBlank { "Request failed" }}"
        }
    }
}
