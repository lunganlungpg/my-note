package com.example.ai

import com.example.BuildConfig
import com.example.model.AiProviderType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** FAST answers while you write; ACCURATE is allowed to think for longer. */
enum class AiEffort { FAST, ACCURATE }

data class AiMessage(
    val fromUser: Boolean,
    val text: String,
    val jpegBase64: String? = null,
)

data class AiCall(
    val provider: AiProviderType,
    val apiKey: String,
    val modelId: String,
    val system: String,
    val messages: List<AiMessage>,
    val effort: AiEffort = AiEffort.FAST,
    /** Room for the visible answer. Thinking gets its own allowance on top. */
    val answerTokens: Int = 1024,
    val json: Boolean = false,
    val webSearch: Boolean = false,
)

enum class AiFailure {
    OFFLINE, NETWORK, TIMEOUT, BAD_KEY, NO_CREDIT, RATE_LIMIT, MODEL_UNAVAILABLE, BAD_REQUEST, SERVER_BUSY, EMPTY;

    /** Another model on the same key might still work. */
    val worthAnotherModel: Boolean
        get() = this != OFFLINE && this != BAD_KEY && this != NO_CREDIT
}

sealed interface AiReply {
    /** @param cutOff the model ran out of room, so the text is incomplete. */
    data class Text(val text: String, val body: String, val cutOff: Boolean) : AiReply

    /** @param message for the person; [detail] is the provider's own wording. */
    data class Failed(
        val reason: AiFailure,
        val message: String,
        val httpCode: Int = 0,
        val detail: String = "",
    ) : AiReply
}

/** Where requests go. QA builds can point every provider at a local test server; release builds can't. */
object AiEndpoints {
    @Volatile
    private var testServer: String? = null

    fun useTestServer(url: String?) {
        if (BuildConfig.ALLOW_TEST_SERVER) testServer = url?.trimEnd('/')
    }

    private fun base(host: String): String = testServer?.let { "$it/$host" } ?: "https://$host"

    fun root(provider: AiProviderType): String = when (provider) {
        AiProviderType.GOOGLE_GEMINI -> base("generativelanguage.googleapis.com") + "/v1beta"
        AiProviderType.OPENAI -> base("api.openai.com") + "/v1"
        AiProviderType.ANTHROPIC -> base("api.anthropic.com") + "/v1"
        AiProviderType.GROQ -> base("api.groq.com") + "/openai/v1"
        AiProviderType.OPENROUTER -> base("openrouter.ai") + "/api/v1"
        AiProviderType.XAI -> base("api.x.ai") + "/v1"
    }
}

internal val JSON_BODY = "application/json; charset=utf-8".toMediaType()

/** Adds the key as a header, never in the address, so it can't end up in logs or proxies. */
internal fun Request.Builder.authorised(provider: AiProviderType, apiKey: String): Request.Builder = apply {
    when (provider) {
        AiProviderType.GOOGLE_GEMINI -> header("x-goog-api-key", apiKey)
        AiProviderType.ANTHROPIC -> {
            header("x-api-key", apiKey)
            header("anthropic-version", "2023-06-01")
        }
        else -> header("Authorization", "Bearer $apiKey")
    }
    if (provider == AiProviderType.OPENROUTER) header("X-Title", "LiveMaths Note")
}

/** Builds each provider's request. Pure, so it is covered by unit tests. */
internal object AiRequests {

    /** @param plain leave out every optional setting; used when a model rejects one of them. */
    fun build(call: AiCall, plain: Boolean): Request {
        val root = AiEndpoints.root(call.provider)
        val (path, body) = when (call.provider) {
            AiProviderType.GOOGLE_GEMINI -> "/models/${call.modelId}:generateContent" to gemini(call, plain)
            AiProviderType.ANTHROPIC -> "/messages" to anthropic(call, plain)
            else -> "/chat/completions" to openAiStyle(call, plain)
        }
        return Request.Builder()
            .url(root + path)
            .authorised(call.provider, call.apiKey)
            .post(body.toString().toRequestBody(JSON_BODY))
            .build()
    }

    private fun tokenBudget(call: AiCall): Int =
        call.answerTokens + if (call.effort == AiEffort.FAST) 2048 else 8192

    private fun gemini(call: AiCall, plain: Boolean): JSONObject {
        val contents = JSONArray()
        for (message in call.messages) {
            val parts = JSONArray()
            message.jpegBase64?.let {
                parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", it)))
            }
            if (message.text.isNotBlank()) parts.put(JSONObject().put("text", message.text))
            if (parts.length() > 0) {
                contents.put(JSONObject().put("role", if (message.fromUser) "user" else "model").put("parts", parts))
            }
        }
        val body = JSONObject().put("contents", contents)
        if (call.system.isNotBlank()) {
            body.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", call.system))))
        }
        if (call.webSearch) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
        if (!plain) {
            val config = JSONObject().put("maxOutputTokens", tokenBudget(call))
            // Gemini rejects a JSON reply type together with search grounding
            if (call.json && !call.webSearch) config.put("responseMimeType", "application/json")
            geminiThinking(call)?.let { config.put("thinkingConfig", JSONObject().put("thinkingLevel", it)) }
            body.put("generationConfig", config)
        }
        return body
    }

    /** Gemini 4 thinks hard unless told otherwise, which is too slow for answers while writing. */
    private fun geminiThinking(call: AiCall): String? {
        val m = call.modelId.lowercase()
        return when {
            m.startsWith("gemini-1") || m.startsWith("gemini-2") -> null
            call.effort == AiEffort.ACCURATE -> "medium"
            m.contains("lite") -> null
            else -> "low"
        }
    }

    private fun anthropic(call: AiCall, plain: Boolean): JSONObject {
        val messages = JSONArray()
        for (message in call.messages) {
            val content = JSONArray()
            message.jpegBase64?.let {
                content.put(
                    JSONObject().put("type", "image").put(
                        "source",
                        JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", it),
                    ),
                )
            }
            if (message.text.isNotBlank()) content.put(JSONObject().put("type", "text").put("text", message.text))
            if (content.length() > 0) {
                messages.put(JSONObject().put("role", if (message.fromUser) "user" else "assistant").put("content", content))
            }
        }
        val body = JSONObject()
            .put("model", call.modelId)
            .put("max_tokens", tokenBudget(call))
            .put("messages", messages)
        if (call.system.isNotBlank()) body.put("system", call.system)
        if (!plain) {
            body.put("output_config", JSONObject().put("effort", if (call.effort == AiEffort.FAST) "low" else "medium"))
        }
        return body
    }

    private fun openAiStyle(call: AiCall, plain: Boolean): JSONObject {
        val messages = JSONArray()
        if (call.system.isNotBlank()) messages.put(JSONObject().put("role", "system").put("content", call.system))
        for (message in call.messages) {
            val role = if (message.fromUser) "user" else "assistant"
            val content: Any = if (message.jpegBase64 == null) {
                message.text
            } else {
                JSONArray()
                    .put(
                        JSONObject().put("type", "image_url").put(
                            "image_url",
                            JSONObject().put("url", "data:image/jpeg;base64,${message.jpegBase64}"),
                        ),
                    )
                    .put(JSONObject().put("type", "text").put("text", message.text.ifBlank { "Look at this image." }))
            }
            messages.put(JSONObject().put("role", role).put("content", content))
        }
        val body = JSONObject().put("model", call.modelId).put("messages", messages)
        if (plain) return body

        val fast = call.effort == AiEffort.FAST
        val m = call.modelId.lowercase()
        when (call.provider) {
            AiProviderType.OPENAI -> {
                body.put("max_completion_tokens", tokenBudget(call))
                if (!m.startsWith("gpt-4")) body.put("reasoning_effort", if (fast) "low" else "medium")
                if (call.json) body.put("response_format", JSONObject().put("type", "json_object"))
            }
            AiProviderType.GROQ -> {
                body.put("max_completion_tokens", tokenBudget(call))
                if (m.contains("qwen")) body.put("reasoning_effort", if (fast) "none" else "default")
            }
            AiProviderType.OPENROUTER -> {
                body.put("max_tokens", tokenBudget(call))
                body.put("reasoning", JSONObject().put("effort", if (fast) "low" else "medium"))
            }
            else -> body.put("max_completion_tokens", tokenBudget(call))
        }
        return body
    }
}

/** Reads each provider's reply. Pure, so it is covered by unit tests. */
internal object AiResponses {

    fun text(provider: AiProviderType, body: String): String? = runCatching {
        val root = JSONObject(body)
        val raw = when (provider) {
            AiProviderType.GOOGLE_GEMINI -> root.optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts").objects()
                .filterNot { it.optBoolean("thought", false) }
                .joinToString("") { it.optString("text", "") }
            AiProviderType.ANTHROPIC -> root.optJSONArray("content").objects()
                .filter { it.optString("type") == "text" }
                .joinToString("") { it.optString("text", "") }
            else -> {
                val message = root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                when (val content = message?.opt("content")) {
                    is String -> content
                    is JSONArray -> content.objects().joinToString("") { it.optString("text", "") }
                    else -> ""
                }
            }
        }
        withoutThinking(raw).trim().ifEmpty { null }
    }.getOrNull()

    /** Some open models print their reasoning between think tags before the answer. */
    private fun withoutThinking(text: String): String {
        val closed = THINK_BLOCK.replace(text, "")
        val open = closed.indexOf("<think>")
        return if (open >= 0) closed.substring(0, open) else closed
    }

    fun cutOff(provider: AiProviderType, body: String): Boolean = runCatching {
        val root = JSONObject(body)
        val reason = when (provider) {
            AiProviderType.GOOGLE_GEMINI -> root.optJSONArray("candidates")?.optJSONObject(0)?.optString("finishReason")
            AiProviderType.ANTHROPIC -> root.optString("stop_reason")
            else -> root.optJSONArray("choices")?.optJSONObject(0)?.optString("finish_reason")
        }
        reason in setOf("MAX_TOKENS", "max_tokens", "length")
    }.getOrDefault(false)

    fun failure(provider: AiProviderType, code: Int, body: String): AiReply.Failed {
        val detail = errorDetail(body)
        val name = provider.badgeShort
        val keyProblem = code == 401 || detail.contains("API key not valid", true) || detail.contains("API_KEY_INVALID", true) ||
            detail.contains("invalid api key", true) || detail.contains("invalid x-api-key", true)
        val noCredit = code == 402 || detail.contains("credit balance", true) || detail.contains("insufficient_quota", true) ||
            detail.contains("exceeded your current quota", true) && provider == AiProviderType.OPENAI
        val (reason, message) = when {
            keyProblem -> AiFailure.BAD_KEY to "$name did not accept this key. Check it in Settings."
            noCredit -> AiFailure.NO_CREDIT to "Your $name account has no credit left."
            code == 403 -> AiFailure.BAD_KEY to "This $name key is not allowed to do that. ${short(detail)}".trim()
            code == 429 -> AiFailure.RATE_LIMIT to "$name is limiting how often you can ask. Wait a minute and try again."
            code == 404 -> AiFailure.MODEL_UNAVAILABLE to "$name no longer offers this model."
            code == 408 -> AiFailure.TIMEOUT to "$name took too long to answer."
            code >= 500 -> AiFailure.SERVER_BUSY to "$name is busy right now. Try again in a moment."
            else -> AiFailure.BAD_REQUEST to "$name could not handle the request. ${short(detail)}".trim()
        }
        return AiReply.Failed(reason, message, code, detail)
    }

    fun errorDetail(body: String): String = runCatching {
        val root = when (val parsed = org.json.JSONTokener(body).nextValue()) {
            is JSONObject -> parsed
            is JSONArray -> parsed.optJSONObject(0) ?: JSONObject()
            else -> JSONObject()
        }
        when (val error = root.opt("error")) {
            is JSONObject -> listOf(error.optString("message"), error.optString("code"), error.optString("status"))
                .filter { it.isNotBlank() && it != "null" }.joinToString(" ")
            is String -> error
            else -> root.optString("message")
        }
    }.getOrDefault("")

    private fun short(detail: String): String {
        val clean = detail.replace(Regex("\\s+"), " ").trim()
        return if (clean.length > 140) clean.take(137) + "…" else clean
    }

    /** Web pages Gemini used when search was switched on. */
    fun groundingSources(body: String): List<Pair<String, String>> = runCatching {
        JSONObject(body).optJSONArray("candidates").objects().flatMap { candidate ->
            candidate.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks").objects()
        }.mapNotNull { chunk ->
            val web = chunk.optJSONObject("web") ?: return@mapNotNull null
            val url = web.optString("uri").trim()
            if (url.startsWith("http")) web.optString("title").trim() to url else null
        }.distinctBy { it.second }
    }.getOrDefault(emptyList())

    private val THINK_BLOCK = Regex("(?s)<think>.*?</think>")
}

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** One connection pool for the whole app. Requests stop as soon as the coroutine that made them is cancelled. */
class AiClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(5, 2, TimeUnit.MINUTES))
        .connectTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(150, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build(),
) {
    /** Models that refused an optional setting before; they get the plain request straight away. */
    private val plainModels: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Drops idle sockets, which are usually dead after the phone has been asleep. */
    fun dropIdleConnections() {
        runCatching { http.connectionPool.evictAll() }
    }

    suspend fun send(call: AiCall, timeoutMs: Long): AiReply {
        val modelKey = "${call.provider}|${call.modelId}"
        val startPlain = modelKey in plainModels
        var reply = once(call, startPlain, timeoutMs)
        if (reply is AiReply.Failed && reply.reason == AiFailure.BAD_REQUEST && !startPlain) {
            val plainReply = once(call, plain = true, timeoutMs)
            if (plainReply is AiReply.Text) plainModels += modelKey
            reply = plainReply
        }
        if (reply is AiReply.Failed && (reply.reason == AiFailure.NETWORK || reply.reason == AiFailure.SERVER_BUSY)) {
            dropIdleConnections()
            delay(350)
            reply = once(call, modelKey in plainModels, timeoutMs)
        }
        return reply
    }

    private suspend fun once(call: AiCall, plain: Boolean, timeoutMs: Long): AiReply {
        val name = call.provider.badgeShort
        val (code, body) = when (val result = exchange(AiRequests.build(call, plain), timeoutMs)) {
            is Exchange.Done -> result.code to result.body
            is Exchange.Broken -> return result.asFailure(name)
        }
        if (code !in 200..299) return AiResponses.failure(call.provider, code, body)
        val text = AiResponses.text(call.provider, body)
        val cutOff = AiResponses.cutOff(call.provider, body)
        return when {
            text != null -> AiReply.Text(text, body, cutOff)
            cutOff -> AiReply.Failed(AiFailure.EMPTY, "$name ran out of room before it reached an answer.", code)
            else -> AiReply.Failed(AiFailure.EMPTY, "$name sent an empty answer.", code)
        }
    }

    internal sealed interface Exchange {
        class Done(val code: Int, val body: String) : Exchange
        class Broken(val reason: AiFailure) : Exchange {
            fun asFailure(name: String): AiReply.Failed = AiReply.Failed(
                reason,
                when (reason) {
                    AiFailure.OFFLINE -> "No internet connection."
                    AiFailure.TIMEOUT -> "$name took too long to answer."
                    else -> "The connection to $name was interrupted."
                },
            )
        }
    }

    internal suspend fun exchange(request: Request, timeoutMs: Long): Exchange = try {
        withTimeoutOrNull(timeoutMs) {
            val (code, body) = http.newCall(request).await()
            Exchange.Done(code, body)
        } ?: Exchange.Broken(AiFailure.TIMEOUT)
    } catch (e: CancellationException) {
        throw e
    } catch (e: UnknownHostException) {
        Exchange.Broken(AiFailure.OFFLINE)
    } catch (e: SocketTimeoutException) {
        Exchange.Broken(AiFailure.TIMEOUT)
    } catch (e: java.net.ConnectException) {
        Exchange.Broken(AiFailure.OFFLINE)
    } catch (e: IOException) {
        Exchange.Broken(AiFailure.NETWORK)
    }

    private suspend fun Call.await(): Pair<Int, String> = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { runCatching { cancel() } }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching { response.use { it.code to it.body?.string().orEmpty() } }
                if (!continuation.isActive) return
                result.fold(
                    onSuccess = { continuation.resume(it) },
                    onFailure = { continuation.resumeWithException(it) },
                )
            }
        })
    }
}
