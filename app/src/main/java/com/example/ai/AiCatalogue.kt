package com.example.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import com.example.model.AiProviderType
import com.example.model.FreeModelCatalog
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.Request
import org.json.JSONObject

/** Finds out which models a key can really use, by asking the provider and then asking each model a tiny question. */
internal class AiCatalogue(private val client: AiClient) {

    private sealed interface Listing {
        class Models(val ids: List<String>) : Listing
        class Refused(val message: String) : Listing
        object Unknown : Listing
    }

    suspend fun discover(provider: AiProviderType, apiKey: String): ModelScanResult {
        val listed = when (val listing = list(provider, apiKey)) {
            is Listing.Refused -> return ModelScanResult.Error(listing.message)
            is Listing.Models -> listing.ids
            Listing.Unknown -> emptyList()
        }
        val candidates = candidates(provider, listed)
        val probes = coroutineScope { candidates.map { async { probe(provider, apiKey, it) } }.awaitAll() }

        val working = probes.filter { it.works }.sortedBy { it.latencyMs }
        // A busy or rate-limited model is fine to keep as long as the provider lists it.
        val waiting = probes.filter { !it.works && it.temporary && (listed.isEmpty() || it.modelId in listed) }
        if (working.isEmpty() && waiting.isEmpty()) {
            val refusal = probes.firstOrNull { it.failure?.reason == AiFailure.BAD_KEY || it.failure?.reason == AiFailure.NO_CREDIT }
                ?: probes.firstOrNull { it.failure?.reason == AiFailure.OFFLINE }
                ?: probes.firstOrNull { it.failure != null }
            return ModelScanResult.Error(refusal?.failure?.message ?: "None of the ${provider.badgeShort} models on this key can read images.")
        }
        val usable = working.map { it.modelId } + waiting.map { it.modelId }
        return ModelScanResult.Success(
            responsiveModels = usable,
            fastModelId = quickest(provider, working.map { it.modelId }.ifEmpty { usable }),
            accuracyModelId = strongest(provider, usable),
            fastestLatencyMs = working.firstOrNull()?.latencyMs ?: 0L,
        )
    }

    private suspend fun list(provider: AiProviderType, apiKey: String): Listing {
        val root = AiEndpoints.root(provider)
        if (provider == AiProviderType.OPENROUTER) {
            // The model list is public, so the key has to be checked separately
            val check = client.exchange(get("$root/key", provider, apiKey), LIST_TIMEOUT_MS)
            if (check is AiClient.Exchange.Broken && check.reason == AiFailure.OFFLINE) return Listing.Refused("No internet connection.")
            if (check is AiClient.Exchange.Done && check.code in listOf(401, 403)) {
                return Listing.Refused(AiResponses.failure(provider, check.code, check.body).message)
            }
        }
        val url = when (provider) {
            AiProviderType.GOOGLE_GEMINI -> "$root/models?pageSize=200"
            AiProviderType.ANTHROPIC -> "$root/models?limit=100"
            AiProviderType.OPENROUTER -> "$root/models?input_modalities=image"
            else -> "$root/models"
        }
        return when (val reply = client.exchange(get(url, provider, apiKey), LIST_TIMEOUT_MS)) {
            is AiClient.Exchange.Broken ->
                if (reply.reason == AiFailure.OFFLINE) Listing.Refused("No internet connection.") else Listing.Unknown
            is AiClient.Exchange.Done -> {
                if (reply.code in 200..299) return Listing.Models(imageModels(provider, reply.body))
                val failure = AiResponses.failure(provider, reply.code, reply.body)
                if (failure.reason == AiFailure.BAD_KEY) Listing.Refused(failure.message) else Listing.Unknown
            }
        }
    }

    private fun get(url: String, provider: AiProviderType, apiKey: String): Request =
        Request.Builder().url(url).authorised(provider, apiKey).get().build()

    private class Probe(val modelId: String, val works: Boolean, val latencyMs: Long, val failure: AiReply.Failed?) {
        val temporary: Boolean
            get() = when (failure?.reason) {
                AiFailure.SERVER_BUSY, AiFailure.TIMEOUT, AiFailure.NETWORK -> true
                // "limit: 0" is how Google says a model has no free allowance at all
                AiFailure.RATE_LIMIT -> !failure.detail.contains("limit: 0")
                else -> false
            }
    }

    private suspend fun probe(provider: AiProviderType, apiKey: String, modelId: String): Probe {
        val started = SystemClock.elapsedRealtime()
        val reply = client.send(
            AiCall(
                provider = provider,
                apiKey = apiKey,
                modelId = modelId,
                system = "You read handwritten and printed maths. Reply with the value only.",
                messages = listOf(AiMessage(fromUser = true, text = "What is the answer to the sum in the image?", jpegBase64 = testImage)),
                answerTokens = 64,
            ),
            timeoutMs = PROBE_TIMEOUT_MS,
        )
        val elapsed = SystemClock.elapsedRealtime() - started
        return when (reply) {
            is AiReply.Text -> Probe(modelId, works = reply.text.contains("56"), latencyMs = elapsed, failure = null)
            is AiReply.Failed -> Probe(modelId, works = false, latencyMs = elapsed, failure = reply)
        }
    }

    companion object {
        private const val LIST_TIMEOUT_MS = 15_000L
        private const val PROBE_TIMEOUT_MS = 25_000L
        private const val MAX_PROBES = 6

        /** "7 × 8 =" as a picture: a model that can't see images can't answer it. */
        private val testImage: String by lazy {
            val bitmap = Bitmap.createBitmap(360, 140, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply {
                drawColor(Color.WHITE)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 84f }
                drawText("7 × 8 =", 36f, 100f, paint)
            }
            bitmap.toBase64Jpeg(maxDim = 360, quality = 88).also { bitmap.recycle() }
        }

        /** Model names in a provider's list that can read pictures and write text. */
        fun imageModels(provider: AiProviderType, body: String): List<String> = runCatching {
            val root = JSONObject(body)
            when (provider) {
                AiProviderType.GOOGLE_GEMINI -> root.optJSONArray("models").objects()
                    .filter { model ->
                        val methods = model.optJSONArray("supportedGenerationMethods") ?: return@filter true
                        (0 until methods.length()).any { methods.optString(it) == "generateContent" }
                    }
                    .map { it.optString("name").removePrefix("models/") }
                    .filter { id -> id.startsWith("gemini-") && NOT_FOR_MATHS.none { id.contains(it) } && !id.matches(Regex("gemini-(1|2\\.0).*")) }
                AiProviderType.OPENROUTER -> root.optJSONArray("data").objects()
                    .filter { model ->
                        val inputs = model.optJSONObject("architecture")?.optJSONArray("input_modalities") ?: return@filter true
                        (0 until inputs.length()).any { inputs.optString(it) == "image" }
                    }
                    .map { it.optString("id") }
                AiProviderType.OPENAI -> ids(root).filter { id ->
                    id.matches(Regex("gpt-\\d+(\\.\\d+)?(-[a-z]+)?")) && (NOT_FOR_MATHS + listOf("chat", "pro", "search", "oss", "instruct")).none { id.contains(it) }
                }
                AiProviderType.ANTHROPIC -> ids(root).filter { it.startsWith("claude-") }
                AiProviderType.GROQ -> ids(root).filter { id ->
                    id in FreeModelCatalog.groqFreeModels || listOf("vision", "-vl", "llama-4", "qwen3.").any { id.contains(it) }
                }
                AiProviderType.XAI -> ids(root).filter { id -> id.startsWith("grok-") && NOT_FOR_MATHS.none { id.contains(it) } }
            }.filter { it.isNotBlank() }.distinct()
        }.getOrDefault(emptyList())

        private fun ids(root: JSONObject) = root.optJSONArray("data").objects().map { it.optString("id") }

        private val NOT_FOR_MATHS = listOf(
            "embedding", "imagen", "image", "imagine", "banana", "veo", "video", "tts", "audio", "voice", "live",
            "robotics", "computer-use", "deep-research", "code", "build", "transcribe", "realtime",
        )

        /** A short list to try: the ones known to suit the job, then whatever else the provider offers. */
        fun candidates(provider: AiProviderType, listed: List<String>): List<String> {
            val known = (FreeModelCatalog.freeModelsForProvider(provider) + provider.defaultFastModel + provider.defaultAccuracyModel).distinct()
            if (listed.isEmpty()) return known.take(MAX_PROBES)
            val confirmed = known.filter { it in listed || it == "openrouter/free" }
            val others = listed.filterNot { it in confirmed }.let { rest ->
                when (provider) {
                    // Hundreds of models: only add free ones
                    AiProviderType.OPENROUTER -> rest.filter { FreeModelCatalog.isFreeModel(provider, it) }
                    AiProviderType.GOOGLE_GEMINI -> rest.filter { it.contains("flash") }.sortedDescending()
                    AiProviderType.ANTHROPIC -> rest.filter { it.contains("haiku") || it.contains("sonnet") }.sortedDescending()
                    else -> rest.sortedDescending()
                }
            }
            val wanted = if (confirmed.isEmpty()) 4 else 2
            return (confirmed + others.take(wanted)).ifEmpty { known }.take(MAX_PROBES)
        }

        private fun quickest(provider: AiProviderType, working: List<String>): String =
            // The usual choice wins unless it did not answer
            if (provider.defaultFastModel in working) provider.defaultFastModel else working.first()

        private fun strongest(provider: AiProviderType, usable: List<String>): String =
            if (provider.defaultAccuracyModel in usable) provider.defaultAccuracyModel else usable.minBy(::weakness)

        private fun weakness(modelId: String): Int {
            val m = modelId.lowercase()
            return when {
                listOf("lite", "mini", "nano", "luna", "haiku", "flash").any { m.contains(it) } -> 2
                listOf("31b", "sonnet", "terra", "hydrogen", "pro").any { m.contains(it) } -> 0
                else -> 1
            }
        }
    }
}
