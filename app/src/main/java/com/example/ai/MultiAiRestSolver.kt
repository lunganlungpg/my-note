package com.example.ai

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.example.math.ContextBitmapRenderer
import com.example.model.AiProviderType
import com.example.model.PairedAiProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val TAG = "MultiAiRestSolver"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

/**
 * High-speed HTTP/2 pooled Multi-AI REST vision client supporting:
 * Google Gemini API, OpenAI, Anthropic Claude, Groq, OpenRouter, and xAI Grok.
 *
 * Features:
 * - Parallel live responsive-model discovery per API key (filters out retired/404 models automatically)
 * - Manual model selection OR Auto (fastest responsive) mode per key
 * - Smart per-(key, model) & per-key cooldown tracking so exhausted/429 models or keys are skipped
 *   instantly on subsequent requests and automatically rotate to healthy backup models & keys.
 */
class MultiAiRestSolver {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(6, 2, TimeUnit.MINUTES))
        .pingInterval(25, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(26, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // Cooldown maps keyed by "${keyId}|${modelId}" and "${keyId}" -> elapsedRealtime deadline
    private val modelCooldownUntil = ConcurrentHashMap<String, Long>()
    private val keyCooldownUntil = ConcurrentHashMap<String, Long>()

    fun resetConnectionPool() {
        runCatching { client.connectionPool.evictAll() }
    }

    fun isKeyInCooldown(keyId: String): Boolean {
        val until = keyCooldownUntil[keyId] ?: return false
        return SystemClock.elapsedRealtime() < until
    }

    fun clearCooldownsForKey(keyId: String) {
        keyCooldownUntil.remove(keyId)
        val prefix = "$keyId|"
        modelCooldownUntil.keys.removeAll { it.startsWith(prefix) }
    }

    private fun isModelInCooldown(keyId: String, modelId: String): Boolean {
        val until = modelCooldownUntil["$keyId|$modelId"] ?: return false
        return SystemClock.elapsedRealtime() < until
    }

    private fun recordFailureCooldown(keyId: String, modelId: String, httpCode: Int) {
        val now = SystemClock.elapsedRealtime()
        when (httpCode) {
            429 -> modelCooldownUntil["$keyId|$modelId"] = now + 60_000L // 60s rate-limit cooldown
            404 -> modelCooldownUntil["$keyId|$modelId"] = now + 600_000L // 10m retired/missing model cooldown
            400 -> modelCooldownUntil["$keyId|$modelId"] = now + 120_000L // 2m incompatible model cooldown
            401, 402, 403 -> keyCooldownUntil[keyId] = now + 180_000L // 3m key auth/billing cooldown
            500, 502, 503, 504, 408 -> modelCooldownUntil["$keyId|$modelId"] = now + 15_000L
        }
    }

    private fun isDeprecatedGeminiModel(modelId: String): Boolean {
        val m = modelId.lowercase()
        return m.startsWith("gemini-1.") || m.startsWith("gemini-2.")
    }

    private fun buildModelChain(paired: PairedAiProvider, highAccuracy: Boolean): List<String> {
        val manualPool = paired.effectiveSelectedModels()
        val discovered = paired.availableModels.filter { it.isNotBlank() }

        val rawOrder = if (paired.provider == AiProviderType.GOOGLE_GEMINI) {
            val savedFast = paired.fastModelId.takeIf { it.isNotBlank() && !isDeprecatedGeminiModel(it) }
            val savedAcc = paired.accuracyModelId.takeIf { it.isNotBlank() && !isDeprecatedGeminiModel(it) }
            val orderedDiscovered = if (highAccuracy && discovered.size > 1) {
                discovered.sortedBy { modelPriorityForAccuracy(it) }
            } else {
                discovered
            }
            val defaults = if (highAccuracy) {
                listOf("gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-4-neon", "gemini-3.1-flash-lite", "gemini-3.5-flash")
            } else {
                listOf("gemini-3.5-flash-lite", "gemini-4-hydrogen", "gemini-3.1-flash-lite", "gemini-4-neon", "gemini-3.5-flash")
            }
            (manualPool + orderedDiscovered + listOfNotNull(savedAcc, savedFast) + defaults).distinct()
        } else {
            val primary = if (highAccuracy) paired.accuracyModelId else paired.fastModelId
            val secondary = if (highAccuracy) paired.fastModelId else paired.accuracyModelId
            (manualPool + discovered + listOf(primary, secondary))
                .filter { it.isNotBlank() }
                .distinct()
        }

        // Prioritize non-cooled-down models first so exhausted/429/503 models are bypassed immediately
        val healthy = rawOrder.filterNot { isModelInCooldown(paired.id, it) }
        val cooling = rawOrder.filter { isModelInCooldown(paired.id, it) }
        return if (healthy.isNotEmpty()) healthy else cooling
    }

    private fun modelPriorityForAccuracy(modelId: String): Int {
        val m = modelId.lowercase()
        return when {
            m.contains("carbon") -> 0
            m.contains("pro") -> 1
            m.contains("neon") -> 2
            m.contains("hydrogen") -> 3
            m.contains("flash") && !m.contains("lite") -> 4
            m.contains("flash-lite") -> 5
            else -> 6
        }
    }

    private fun shortModelLabel(modelId: String): String {
        return modelId
            .removePrefix("models/")
            .removePrefix("meta-llama/")
            .removePrefix("google/")
            .removePrefix("openai/")
            .removePrefix("anthropic/")
            .removePrefix("gemini-")
            .take(20)
    }

    suspend fun solveWithProvider(
        bitmap: Bitmap,
        paired: PairedAiProvider,
        highAccuracy: Boolean,
        keyDisplayBadge: String = paired.provider.badgeShort,
    ): MathSolveResult = withContext(Dispatchers.IO) {
        val startMs = SystemClock.elapsedRealtime()
        val modelChain = buildModelChain(paired, highAccuracy)
        val base64Jpeg = ContextBitmapRenderer.bitmapToBase64Jpeg(bitmap, quality = if (highAccuracy) 92 else 84)

        var textResult: RawTextResult = RawTextResult.Error("No responsive model available for $keyDisplayBadge")
        var winningModelId = modelChain.firstOrNull().orEmpty()

        for ((idx, modelId) in modelChain.withIndex()) {
            val attempt = executeVisionRequestWithRecovery(
                provider = paired.provider,
                apiKey = paired.apiKey,
                modelId = modelId,
                systemPrompt = MathSolverContract.SYSTEM_PROMPT,
                userPrompt = MathSolverContract.USER_PROMPT,
                base64Jpeg = base64Jpeg,
            )
            textResult = attempt
            if (attempt is RawTextResult.Success) {
                winningModelId = modelId
                break
            }
            val err = attempt as RawTextResult.Error
            recordFailureCooldown(paired.id, modelId, err.httpCode)
            // Stop trying other models on the same key if key itself is invalid/offline
            if (err.httpCode in listOf(401, 402, 403) || !err.retryableWithAlternateModel || idx == modelChain.lastIndex) {
                break
            }
            Log.w(TAG, "$keyDisplayBadge ($modelId) failed (${err.httpCode}): ${err.message}; rotating to next model")
        }

        val providerTag = if (winningModelId.isNotBlank()) {
            "$keyDisplayBadge · ${shortModelLabel(winningModelId)}"
        } else {
            keyDisplayBadge
        }

        var parsedResult = when (val finalResult = textResult) {
            is RawTextResult.Success -> {
                val elapsed = SystemClock.elapsedRealtime() - startMs
                MathSolverContract.parseSolutionJson(
                    rawJson = finalResult.text,
                    latencyMs = elapsed,
                    providerName = providerTag,
                )
            }
            is RawTextResult.Error -> MathSolveResult.Error(finalResult.message)
        }

        // If fast model returned unparseable text or failed to read the expression, seamlessly retry an alternate model once
        val altAccuracyModel = buildModelChain(paired, highAccuracy = true)
            .firstOrNull { it != winningModelId }
        if (parsedResult is MathSolveResult.Error &&
            textResult is RawTextResult.Success &&
            !highAccuracy &&
            altAccuracyModel != null
        ) {
            Log.w(TAG, "$keyDisplayBadge ($winningModelId) parse/read error; retrying with $altAccuracyModel")
            val retryText = executeVisionRequestWithRecovery(
                provider = paired.provider,
                apiKey = paired.apiKey,
                modelId = altAccuracyModel,
                systemPrompt = MathSolverContract.SYSTEM_PROMPT,
                userPrompt = MathSolverContract.USER_PROMPT,
                base64Jpeg = base64Jpeg,
            )
            if (retryText is RawTextResult.Success) {
                val retryElapsed = SystemClock.elapsedRealtime() - startMs
                val retryTag = "$keyDisplayBadge · ${shortModelLabel(altAccuracyModel)}"
                val retryParsed = MathSolverContract.parseSolutionJson(
                    rawJson = retryText.text,
                    latencyMs = retryElapsed,
                    providerName = retryTag,
                )
                if (retryParsed !is MathSolveResult.Error) {
                    parsedResult = retryParsed
                }
            } else if (retryText is RawTextResult.Error) {
                recordFailureCooldown(paired.id, altAccuracyModel, retryText.httpCode)
            }
        }

        parsedResult
    }

    suspend fun transcribeWithProvider(
        bitmap: Bitmap,
        paired: PairedAiProvider,
        keyDisplayBadge: String = paired.provider.badgeShort,
    ): HandwritingOcrResult = withContext(Dispatchers.IO) {
        val startMs = SystemClock.elapsedRealtime()
        val base64Jpeg = ContextBitmapRenderer.bitmapToBase64Jpeg(bitmap, quality = 82)
        val modelChain = buildModelChain(paired, highAccuracy = false)

        var textResult: RawTextResult = RawTextResult.Error("No responsive model available for $keyDisplayBadge")
        var winningModelId = modelChain.firstOrNull().orEmpty()

        for ((idx, modelId) in modelChain.withIndex()) {
            val attempt = executeVisionRequestWithRecovery(
                provider = paired.provider,
                apiKey = paired.apiKey,
                modelId = modelId,
                systemPrompt = MathSolverContract.OCR_SYSTEM_PROMPT,
                userPrompt = MathSolverContract.OCR_USER_PROMPT,
                base64Jpeg = base64Jpeg,
            )
            textResult = attempt
            if (attempt is RawTextResult.Success) {
                winningModelId = modelId
                break
            }
            val err = attempt as RawTextResult.Error
            recordFailureCooldown(paired.id, modelId, err.httpCode)
            if (err.httpCode in listOf(401, 402, 403) || !err.retryableWithAlternateModel || idx == modelChain.lastIndex) {
                break
            }
        }

        val providerTag = if (winningModelId.isNotBlank()) {
            "$keyDisplayBadge · ${shortModelLabel(winningModelId)}"
        } else {
            keyDisplayBadge
        }

        when (val finalResult = textResult) {
            is RawTextResult.Success -> {
                val elapsed = SystemClock.elapsedRealtime() - startMs
                HandwritingOcrResult.Success(
                    text = when (val parsed = MathSolverContract.parseOcrJson(finalResult.text, elapsed, providerTag)) {
                        is HandwritingOcrResult.Success -> parsed.text
                        is HandwritingOcrResult.Error -> return@withContext parsed
                    },
                    latencyMs = elapsed,
                    providerName = providerTag,
                )
            }
            is RawTextResult.Error -> HandwritingOcrResult.Error(finalResult.message)
        }
    }

    suspend fun extractGraphEquationsWithProvider(
        bitmap: Bitmap,
        paired: PairedAiProvider,
        keyDisplayBadge: String = paired.provider.badgeShort,
    ): GraphEquationsOcrResult = withContext(Dispatchers.IO) {
        val startMs = SystemClock.elapsedRealtime()
        val base64Jpeg = ContextBitmapRenderer.bitmapToBase64Jpeg(bitmap, quality = 86)
        val modelChain = buildModelChain(paired, highAccuracy = false)

        var textResult: RawTextResult = RawTextResult.Error("No responsive model available for $keyDisplayBadge")
        var winningModelId = modelChain.firstOrNull().orEmpty()

        for ((idx, modelId) in modelChain.withIndex()) {
            val attempt = executeVisionRequestWithRecovery(
                provider = paired.provider,
                apiKey = paired.apiKey,
                modelId = modelId,
                systemPrompt = MathSolverContract.GRAPH_OCR_SYSTEM_PROMPT,
                userPrompt = MathSolverContract.GRAPH_OCR_USER_PROMPT,
                base64Jpeg = base64Jpeg,
            )
            textResult = attempt
            if (attempt is RawTextResult.Success) {
                winningModelId = modelId
                break
            }
            val err = attempt as RawTextResult.Error
            recordFailureCooldown(paired.id, modelId, err.httpCode)
            if (err.httpCode in listOf(401, 402, 403) || !err.retryableWithAlternateModel || idx == modelChain.lastIndex) {
                break
            }
        }

        val providerTag = if (winningModelId.isNotBlank()) {
            "$keyDisplayBadge · ${shortModelLabel(winningModelId)}"
        } else {
            keyDisplayBadge
        }

        when (val finalResult = textResult) {
            is RawTextResult.Success -> {
                val elapsed = SystemClock.elapsedRealtime() - startMs
                MathSolverContract.parseGraphEquationsJson(
                    rawJson = finalResult.text,
                    latencyMs = elapsed,
                    providerName = providerTag,
                )
            }
            is RawTextResult.Error -> GraphEquationsOcrResult.Error(finalResult.message)
        }
    }

    /**
     * Automatically detects which AI provider owns the given key, discovers ALL live responsive
     * vision/math models for that key in parallel, measures latency, and returns them fastest-first.
     */
    suspend fun autoDetectAndPairKey(
        rawApiKey: String,
        preferredProvider: AiProviderType? = null,
    ): AutoPairResult = withContext(Dispatchers.IO) {
        val apiKey = AiProviderDetector.sanitizeApiKey(rawApiKey)
        if (apiKey.length < 10) {
            return@withContext AutoPairResult.Error("Paste a complete API key first.")
        }

        val prefixDetected = preferredProvider ?: AiProviderDetector.detectFromPrefix(apiKey)
        val candidates = if (prefixDetected != null) {
            listOf(prefixDetected)
        } else {
            AiProviderDetector.externalProviders
        }

        var lastError = "Could not verify API key with any supported AI provider."
        var sawOffline = false
        for (provider in candidates) {
            val scan = discoverResponsiveModels(provider, apiKey)
            when (scan) {
                is ModelScanResult.Success -> {
                    return@withContext AutoPairResult.Success(
                        provider = provider,
                        fastModelId = scan.fastModelId,
                        accuracyModelId = scan.accuracyModelId,
                        availableModels = scan.responsiveModels,
                        latencyMs = scan.fastestLatencyMs,
                    )
                }
                is ModelScanResult.Error -> {
                    if (scan.message.contains("Offline", ignoreCase = true) ||
                        scan.message.contains("No internet", ignoreCase = true)
                    ) {
                        sawOffline = true
                    }
                    lastError = scan.message
                    if (prefixDetected != null) {
                        return@withContext AutoPairResult.Error(lastError, detectedProvider = provider)
                    }
                }
            }
        }

        val finalMsg = when {
            sawOffline -> "Offline — check your internet connection and try again."
            prefixDetected == null ->
                "Key not recognized by Gemini, OpenAI, Claude, Groq, OpenRouter, or xAI. Tap your provider chip above to see its exact error or check for typos."
            else -> lastError
        }
        AutoPairResult.Error(finalMsg, detectedProvider = prefixDetected)
    }

    /**
     * Queries the provider's model catalog (where supported) and live-probes top candidate vision/math
     * models in parallel so ONLY genuinely responsive models on this API key are returned, sorted fastest-first.
     */
    suspend fun discoverResponsiveModels(
        provider: AiProviderType,
        rawApiKey: String,
    ): ModelScanResult = withContext(Dispatchers.IO) {
        val apiKey = AiProviderDetector.sanitizeApiKey(rawApiKey)
        if (apiKey.length < 8) {
            return@withContext ModelScanResult.Error("Invalid API key")
        }

        // 1. Fetch live model catalog via GET /models (0 tokens) to learn what models exist on this key
        val catalogResult = fetchModelCatalog(provider, apiKey)
        if (catalogResult is CatalogResult.FatalError) {
            return@withContext ModelScanResult.Error(catalogResult.message)
        }
        val catalogModels = (catalogResult as? CatalogResult.Success)?.models.orEmpty()
        val catalogLatency = (catalogResult as? CatalogResult.Success)?.latencyMs ?: 0L

        // 2. Build prioritized list of top vision/math candidate models to live-probe in parallel
        val probeCandidates = selectProbeCandidates(provider, catalogModels)

        // 3. Concurrently live-probe all candidates (takes ~0.5–1.0s total) to filter out retired 404 models
        val probeResults = coroutineScope {
            probeCandidates.map { modelId ->
                async(Dispatchers.IO) {
                    probeSingleModel(provider, apiKey, modelId)
                }
            }.awaitAll()
        }

        val workingSorted = probeResults
            .filter { it.status == ProbeStatus.OK }
            .sortedBy { it.latencyMs }

        val rateLimitedModels = probeResults
            .filter { it.status == ProbeStatus.RATE_LIMITED }
            .map { it.modelId }

        // If at least one model responded 200 OK (or exists with 429), build the responsive list
        if (workingSorted.isNotEmpty() || rateLimitedModels.isNotEmpty()) {
            val responsive = (workingSorted.map { it.modelId } + rateLimitedModels).distinct()
            val fastModel = workingSorted.firstOrNull()?.modelId ?: responsive.first()
            val accModel = responsive.minByOrNull { modelPriorityForAccuracy(it) } ?: fastModel
            val fastestLatency = workingSorted.firstOrNull()?.latencyMs
                ?: catalogLatency.coerceAtLeast(1L)
            return@withContext ModelScanResult.Success(
                responsiveModels = responsive,
                fastModelId = fastModel,
                accuracyModelId = accModel,
                fastestLatencyMs = fastestLatency,
            )
        }

        // If GET /models succeeded (valid key) but all generation probes hit transient errors/quota, still pair cleanly
        if (catalogResult is CatalogResult.Success && probeCandidates.isNotEmpty()) {
            val firstAuthErr = probeResults.firstOrNull { it.httpCode in listOf(401, 403) }
            if (firstAuthErr != null) {
                return@withContext ModelScanResult.Error(firstAuthErr.errorMessage)
            }
            val nonRetired = probeResults.filter { it.httpCode != 404 }.map { it.modelId }
            val usable = nonRetired.ifEmpty { probeCandidates.take(4) }
            return@withContext ModelScanResult.Success(
                responsiveModels = usable,
                fastModelId = usable.first(),
                accuracyModelId = usable.minByOrNull { modelPriorityForAccuracy(it) } ?: usable.first(),
                fastestLatencyMs = catalogLatency.coerceAtLeast(1L),
            )
        }

        val bestError = probeResults.firstOrNull { it.errorMessage.isNotBlank() }?.errorMessage
            ?: "No responsive models found for ${provider.badgeShort}"
        ModelScanResult.Error(bestError)
    }

    private sealed interface CatalogResult {
        data class Success(val models: List<String>, val latencyMs: Long) : CatalogResult
        data class FatalError(val message: String) : CatalogResult
        data object Unavailable : CatalogResult
    }

    private fun fetchModelCatalog(provider: AiProviderType, apiKey: String): CatalogResult {
        if (provider == AiProviderType.ANTHROPIC) return CatalogResult.Unavailable
        val startMs = SystemClock.elapsedRealtime()
        val request = when (provider) {
            AiProviderType.GOOGLE_GEMINI -> Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models?key=$apiKey&pageSize=100")
                .get()
                .build()
            AiProviderType.OPENAI -> Request.Builder()
                .url("https://api.openai.com/v1/models")
                .header("Authorization", "Bearer $apiKey")
                .get()
                .build()
            AiProviderType.GROQ -> Request.Builder()
                .url("https://api.groq.com/openai/v1/models")
                .header("Authorization", "Bearer $apiKey")
                .get()
                .build()
            AiProviderType.OPENROUTER -> Request.Builder()
                .url("https://openrouter.ai/api/v1/auth/key")
                .header("Authorization", "Bearer $apiKey")
                .get()
                .build()
            AiProviderType.XAI -> Request.Builder()
                .url("https://api.x.ai/v1/models")
                .header("Authorization", "Bearer $apiKey")
                .get()
                .build()
            AiProviderType.ANTHROPIC -> return CatalogResult.Unavailable
        }

        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val elapsed = SystemClock.elapsedRealtime() - startMs
                if (!response.isSuccessful) {
                    val msg = mapHttpError(provider, response.code, body)
                    val isDefiniteReject = response.code in listOf(401, 403) ||
                        msg.contains("API_KEY_INVALID", ignoreCase = true) ||
                        msg.contains("API key not valid", ignoreCase = true)
                    return if (isDefiniteReject) CatalogResult.FatalError(msg) else CatalogResult.Unavailable
                }
                val models = extractVisionCapableModelIds(provider, body)
                CatalogResult.Success(models = models, latencyMs = elapsed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnknownHostException) {
            CatalogResult.FatalError("Offline — no internet connection")
        } catch (e: Exception) {
            CatalogResult.Unavailable
        }
    }

    private fun extractVisionCapableModelIds(provider: AiProviderType, body: String): List<String> {
        return runCatching {
            val root = JSONObject(body)
            val ids = mutableListOf<String>()
            when (provider) {
                AiProviderType.GOOGLE_GEMINI -> {
                    val arr = root.optJSONArray("models") ?: return emptyList()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val name = obj.optString("name", "").removePrefix("models/").trim()
                        if (name.isBlank()) continue
                        val methods = obj.optJSONArray("supportedGenerationMethods")
                        var supportsGen = methods == null
                        if (methods != null) {
                            for (m in 0 until methods.length()) {
                                if (methods.optString(m) == "generateContent") {
                                    supportsGen = true
                                    break
                                }
                            }
                        }
                        if (!supportsGen) continue
                        val lower = name.lowercase()
                        val isMathVisionGemini = lower.startsWith("gemini-") &&
                            !lower.contains("embedding") &&
                            !lower.contains("imagen") &&
                            !lower.contains("veo") &&
                            !lower.contains("tts") &&
                            !lower.contains("audio") &&
                            !lower.contains("live") &&
                            !lower.contains("aqa") &&
                            !lower.contains("bison") &&
                            !lower.contains("robotics") &&
                            !lower.contains("computer-use") &&
                            !lower.contains("deep-research") &&
                            !lower.contains("nano-banana") &&
                            !lower.contains("image") &&
                            !lower.startsWith("gemini-1.") &&
                            !lower.startsWith("gemini-2.0")
                        if (isMathVisionGemini) ids.add(name)
                    }
                }
                AiProviderType.OPENAI -> {
                    val arr = root.optJSONArray("data") ?: return emptyList()
                    for (i in 0 until arr.length()) {
                        val id = arr.optJSONObject(i)?.optString("id", "").orEmpty().trim()
                        val lower = id.lowercase()
                        val ok = (lower.startsWith("gpt-4o") || lower.startsWith("gpt-4.1") || lower.startsWith("gpt-5") || lower.startsWith("o4-mini")) &&
                            !lower.contains("audio") &&
                            !lower.contains("realtime") &&
                            !lower.contains("transcribe") &&
                            !lower.contains("tts") &&
                            !lower.contains("search") &&
                            !lower.contains("image")
                        if (ok) ids.add(id)
                    }
                }
                AiProviderType.GROQ -> {
                    val arr = root.optJSONArray("data") ?: return emptyList()
                    for (i in 0 until arr.length()) {
                        val id = arr.optJSONObject(i)?.optString("id", "").orEmpty().trim()
                        val lower = id.lowercase()
                        if (lower.contains("llama-4") || lower.contains("vision")) {
                            ids.add(id)
                        }
                    }
                }
                AiProviderType.XAI -> {
                    val arr = root.optJSONArray("data") ?: return emptyList()
                    for (i in 0 until arr.length()) {
                        val id = arr.optJSONObject(i)?.optString("id", "").orEmpty().trim()
                        val lower = id.lowercase()
                        if (lower.startsWith("grok-") && !lower.contains("image") && !lower.contains("imagine")) {
                            ids.add(id)
                        }
                    }
                }
                else -> Unit
            }
            ids.distinct()
        }.getOrDefault(emptyList())
    }

    private fun selectProbeCandidates(provider: AiProviderType, catalog: List<String>): List<String> {
        val preferredOrder = when (provider) {
            AiProviderType.GOOGLE_GEMINI -> listOf(
                "gemini-3.5-flash-lite",
                "gemini-4-hydrogen",
                "gemini-4-neon",
                "gemini-3.1-flash-lite",
                "gemini-3.5-flash",
                "gemini-4-carbon",
                "gemini-3-flash-preview",
                "gemini-2.5-flash-lite",
                "gemini-2.5-flash",
            )
            AiProviderType.OPENAI -> listOf(
                "gpt-4o-mini",
                "gpt-4.1-mini",
                "gpt-4o",
                "gpt-4.1",
                "gpt-5-mini",
                "o4-mini",
            )
            AiProviderType.ANTHROPIC -> listOf(
                "claude-3-5-haiku-latest",
                "claude-sonnet-4-20250514",
                "claude-3-5-sonnet-latest",
                "claude-3-haiku-20240307",
            )
            AiProviderType.GROQ -> listOf(
                "meta-llama/llama-4-scout-17b-16e-instruct",
                "meta-llama/llama-4-maverick-17b-128e-instruct",
                "llama-3.3-70b-versatile",
                "qwen/qwen3-32b",
                "llama-3.1-8b-instant",
            )
            AiProviderType.OPENROUTER -> listOf(
                "google/gemini-2.5-flash-lite:free",
                "meta-llama/llama-4-scout:free",
                "meta-llama/llama-3.3-70b-instruct:free",
                "deepseek/deepseek-r1:free",
                "qwen/qwen3-32b:free",
                "google/gemma-3-27b-it:free",
                "google/gemini-3.5-flash-lite",
                "openai/gpt-4o-mini",
            )
            AiProviderType.XAI -> listOf(
                "grok-2-vision-1212",
                "grok-4-fast-non-reasoning",
                "grok-4",
                "grok-2-vision-latest",
            )
        }

        if (catalog.isEmpty()) {
            return preferredOrder.take(9)
        }

        // First pick any preferred models present in the live catalog, then append additional discovered models
        val catalogSet = catalog.toSet()
        val matchedPreferred = preferredOrder.filter { it in catalogSet }
        val extraDiscovered = catalog
            .filterNot { it in matchedPreferred }
            .sortedWith(
                compareByDescending<String> { it.contains("4") || it.contains("3.5") || it.contains("3.") }
                    .thenByDescending { it.contains("flash") || it.contains("mini") || it.contains("vision") || it.contains(":free") }
                    .thenBy { it.length },
            )
        // Always include top preferred defaults in case catalog uses aliases not listed verbatim
        val combined = (matchedPreferred + extraDiscovered + preferredOrder.take(4)).distinct()
        return combined.take(10)
    }

    private enum class ProbeStatus { OK, RATE_LIMITED, FAILED }

    private data class SingleProbeResult(
        val modelId: String,
        val status: ProbeStatus,
        val latencyMs: Long,
        val httpCode: Int = 0,
        val errorMessage: String = "",
    )

    private fun probeSingleModel(
        provider: AiProviderType,
        apiKey: String,
        modelId: String,
    ): SingleProbeResult {
        val startMs = SystemClock.elapsedRealtime()
        val request = buildTextPingRequest(provider, apiKey, modelId)
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val elapsed = SystemClock.elapsedRealtime() - startMs
                when {
                    response.isSuccessful -> SingleProbeResult(
                        modelId = modelId,
                        status = ProbeStatus.OK,
                        latencyMs = elapsed,
                        httpCode = response.code,
                    )
                    response.code == 429 -> SingleProbeResult(
                        modelId = modelId,
                        status = ProbeStatus.RATE_LIMITED,
                        latencyMs = elapsed,
                        httpCode = 429,
                        errorMessage = mapHttpError(provider, 429, body),
                    )
                    else -> SingleProbeResult(
                        modelId = modelId,
                        status = ProbeStatus.FAILED,
                        latencyMs = elapsed,
                        httpCode = response.code,
                        errorMessage = mapHttpError(provider, response.code, body),
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnknownHostException) {
            SingleProbeResult(modelId, ProbeStatus.FAILED, Long.MAX_VALUE, 0, "Offline — no internet connection")
        } catch (e: SocketTimeoutException) {
            SingleProbeResult(modelId, ProbeStatus.FAILED, Long.MAX_VALUE, 408, "${provider.badgeShort} timed out")
        } catch (e: Exception) {
            SingleProbeResult(modelId, ProbeStatus.FAILED, Long.MAX_VALUE, 0, e.localizedMessage ?: "Probe failed")
        }
    }

    private sealed interface RawTextResult {
        data class Success(val text: String) : RawTextResult
        data class Error(
            val message: String,
            val httpCode: Int = 0,
            val retryableSocketOrTransient: Boolean = false,
            val retryableWithAlternateModel: Boolean = false,
        ) : RawTextResult
    }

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
                        httpCode = code,
                        retryableSocketOrTransient = code in listOf(500, 502, 503, 504),
                        retryableWithAlternateModel = code in listOf(400, 404, 429, 500, 502, 503, 504),
                    )
                }
                val text = extractProviderText(provider, body)
                    ?: return RawTextResult.Error(
                        message = "Empty response from ${provider.badgeShort}",
                        httpCode = 200,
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
                httpCode = 408,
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
            val errObj = obj.optJSONObject("error")
            val fromObj = errObj?.optString("message", "").orEmpty()
            val fromStr = if (errObj == null) obj.optString("error", "") else ""
            val fromMsg = obj.optString("message", "")
            listOf(fromObj, fromStr, fromMsg)
                .firstOrNull { it.isNotBlank() && it != "null" }
                .orEmpty()
        }.getOrNull().orEmpty()

        return when (code) {
            401, 403 -> "${provider.badgeShort}: Invalid or unauthorized API key ($code)"
            429 -> "${provider.badgeShort} rate limit (429) — rotating to backup model/key"
            500, 502, 503, 504 -> "${provider.badgeShort} busy ($code) — rotating to backup"
            else -> "${provider.badgeShort} ($code): ${apiMsg.ifBlank { "Request failed" }}"
        }
    }
}
