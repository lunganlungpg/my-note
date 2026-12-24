package com.example.ai

import android.graphics.Bitmap
import android.os.SystemClock
import com.example.maths.AnswerCheck
import com.example.model.AiProviderType
import com.example.model.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads handwriting with whichever AI key works, then checks the arithmetic on the phone.
 * If one model or key fails, the next one is tried without the user noticing.
 */
class HybridMathSolver(private val client: AiClient = AiClient()) : MathSolverEngine {
    private val router = AiRouter()
    private val catalogue = AiCatalogue(client)

    private class Answer<T>(val value: T, val route: AiRoute)

    private sealed interface Outcome<out T> {
        class Done<T>(val answer: Answer<T>) : Outcome<T>
        class Failed(val message: String, val failure: AiFailure?) : Outcome<Nothing>
    }

    /** Tries routes in order until one gives a reply that [read] accepts. */
    private suspend fun <T> firstGoodReply(
        settings: AppSettings,
        effort: AiEffort,
        system: String,
        prompt: String,
        jpeg: String?,
        json: Boolean = true,
        answerTokens: Int = 1024,
        read: (text: String, latencyMs: Long, badge: String) -> Pair<T?, String>,
    ): Outcome<T> {
        val routes = router.routes(settings, effort)
        if (routes.isEmpty()) return Outcome.Failed(AiRouter.NO_KEY, AiFailure.BAD_KEY)
        val started = SystemClock.elapsedRealtime()
        val budget = if (effort == AiEffort.FAST) 45_000L else 100_000L
        var firstFailure: AiReply.Failed? = null
        var unreadable: String? = null

        for (route in routes) {
            val left = budget - (SystemClock.elapsedRealtime() - started)
            if (left < 2_000L) break
            val reply = client.send(
                AiCall(
                    provider = route.key.provider,
                    apiKey = route.key.apiKey,
                    modelId = route.modelId,
                    system = system,
                    messages = listOf(AiMessage(fromUser = true, text = prompt, jpegBase64 = jpeg)),
                    effort = effort,
                    answerTokens = answerTokens,
                    json = json,
                ),
                timeoutMs = minOf(left, if (effort == AiEffort.FAST) 20_000L else 60_000L),
            )
            when (reply) {
                is AiReply.Text -> {
                    router.reportSuccess(route)
                    val badge = AiRouter.shortBadge(route.key.provider, AiRouter.badge(route, settings))
                    val (value, problem) = read(reply.text, SystemClock.elapsedRealtime() - started, badge)
                    if (value != null) return Outcome.Done(Answer(value, route))
                    // Two models that both can't read it settle the matter
                    if (unreadable != null) return Outcome.Failed(problem, null)
                    unreadable = problem
                }
                is AiReply.Failed -> {
                    router.reportFailure(route, reply.reason)
                    if (firstFailure == null || !firstFailure.reason.worthAnotherModel) firstFailure = reply
                    if (reply.reason == AiFailure.OFFLINE) break
                }
            }
        }
        return when {
            unreadable != null -> Outcome.Failed(unreadable, null)
            firstFailure != null -> Outcome.Failed(firstFailure.message, firstFailure.reason)
            else -> Outcome.Failed("The AI took too long to answer.", AiFailure.TIMEOUT)
        }
    }

    override suspend fun solve(bitmap: Bitmap, settings: AppSettings, highAccuracy: Boolean): MathSolveResult {
        val careful = highAccuracy || settings.carefulAnswers
        val jpeg = encode(bitmap, quality = if (careful) 92 else 86)
        val effort = if (careful) AiEffort.ACCURATE else AiEffort.FAST
        val first = ask(jpeg, settings, effort)
        if (first is MathSolveResult.Question) return explain(first.text, settings)
        if (first !is MathSolveResult.Success) return first
        val checked = checkOnDevice(first)
        if (checked != null) return checked
        // The answer does not satisfy the equation and the phone can't solve this kind itself: think harder once
        if (effort == AiEffort.ACCURATE) return first
        val second = ask(jpeg, settings, AiEffort.ACCURATE) as? MathSolveResult.Success ?: return first
        return checkOnDevice(second) ?: second
    }

    /** Proofs are worth a moment's thought, so everything but a short note goes to the stronger model first. */
    override suspend fun explain(question: String, settings: AppSettings, length: NoteLength, current: String?): MathSolveResult {
        val outcome = firstGoodReply<MathSolveResult>(
            settings, if (length == NoteLength.SHORT) AiEffort.FAST else AiEffort.ACCURATE,
            ExplanationContract.SYSTEM_PROMPT, ExplanationContract.prompt(question, length, current), jpeg = null, json = false,
            answerTokens = if (length == NoteLength.LONG) 4096 else 2048,
        ) { text, latency, badge ->
            ExplanationContract.tidy(text)?.let { MathSolveResult.Explanation(question, it, latency, badge) to "" } ?: (null to "The AI sent an empty answer.")
        }
        return when (outcome) {
            is Outcome.Done -> outcome.answer.value
            is Outcome.Failed -> MathSolveResult.Error(outcome.message, outcome.failure)
        }
    }

    private suspend fun ask(jpeg: String, settings: AppSettings, effort: AiEffort): MathSolveResult {
        val outcome = firstGoodReply<MathSolveResult>(
            settings, effort, MathSolverContract.SYSTEM_PROMPT, MathSolverContract.USER_PROMPT, jpeg,
        ) { text, latency, badge ->
            when (val parsed = MathSolverContract.parseSolutionJson(text, latency, badge)) {
                is MathSolveResult.Error -> null to parsed.message
                else -> parsed to ""
            }
        }
        return when (outcome) {
            is Outcome.Done -> outcome.answer.value
            is Outcome.Failed -> MathSolveResult.Error(outcome.message, outcome.failure)
        }
    }

    /** The result with a tick or a correction, or null when it is wrong and only a better model can fix it. */
    private fun checkOnDevice(result: MathSolveResult.Success): MathSolveResult.Success? {
        if (result.isMatrix) return result
        return when (val verdict = AnswerCheck.check(result.expression, result.answerText)) {
            AnswerCheck.Verdict.NotCheckable -> result
            AnswerCheck.Verdict.Correct -> result.copy(checkedOnDevice = true)
            is AnswerCheck.Verdict.Wrong -> verdict.correction?.let { result.copy(answerText = it, checkedOnDevice = true) }
        }
    }

    override suspend fun transcribeHandwriting(bitmap: Bitmap, settings: AppSettings): HandwritingOcrResult {
        val outcome = firstGoodReply<HandwritingOcrResult>(
            settings, AiEffort.FAST, MathSolverContract.OCR_SYSTEM_PROMPT, MathSolverContract.OCR_USER_PROMPT, encode(bitmap, 84),
        ) { text, latency, badge ->
            when (val parsed = MathSolverContract.parseOcrJson(text, latency, badge)) {
                is HandwritingOcrResult.Success -> parsed to ""
                is HandwritingOcrResult.Error -> null to parsed.message
            }
        }
        return when (outcome) {
            is Outcome.Done -> outcome.answer.value
            is Outcome.Failed -> HandwritingOcrResult.Error(outcome.message)
        }
    }

    override suspend fun extractGraphEquations(bitmap: Bitmap, settings: AppSettings): GraphEquationsOcrResult {
        val outcome = firstGoodReply<GraphEquationsOcrResult>(
            settings, AiEffort.FAST, MathSolverContract.GRAPH_OCR_SYSTEM_PROMPT, MathSolverContract.GRAPH_OCR_USER_PROMPT, encode(bitmap, 86),
        ) { text, latency, badge ->
            when (val parsed = MathSolverContract.parseGraphEquationsJson(text, latency, badge)) {
                is GraphEquationsOcrResult.Success -> parsed to ""
                is GraphEquationsOcrResult.Error -> null to parsed.message
            }
        }
        return when (outcome) {
            is Outcome.Done -> outcome.answer.value
            is Outcome.Failed -> GraphEquationsOcrResult.Error(outcome.message)
        }
    }

    private suspend fun encode(bitmap: Bitmap, quality: Int): String = withContext(Dispatchers.Default) {
        bitmap.toBase64Jpeg(maxDim = 1600, quality = quality)
    }

    override suspend fun autoDetectAndPairKey(apiKey: String, preferredProvider: AiProviderType?): AutoPairResult {
        val key = AiProviderDetector.sanitizeApiKey(apiKey)
        if (key.length < 10) return AutoPairResult.Error("Paste the whole key first.")
        val detected = AiProviderDetector.detectFromPrefix(key) ?: preferredProvider
        val candidates = detected?.let(::listOf) ?: AiProviderType.entries
        var problem = "This key was not accepted."
        for (provider in candidates) {
            when (val scan = catalogue.discover(provider, key)) {
                is ModelScanResult.Success -> return AutoPairResult.Success(
                    provider, scan.fastModelId, scan.accuracyModelId, scan.responsiveModels, scan.fastestLatencyMs,
                )
                is ModelScanResult.Error -> problem = scan.message.replace("Check it in Settings.", "Copy the whole key and paste it again.")
            }
        }
        return AutoPairResult.Error(
            if (detected != null) problem else "None of the supported services accepted this key. Check that you copied all of it.",
            detected,
        )
    }

    override suspend fun discoverResponsiveModels(provider: AiProviderType, apiKey: String): ModelScanResult =
        catalogue.discover(provider, AiProviderDetector.sanitizeApiKey(apiKey))

    override fun resetNetworkConnections() = client.dropIdleConnections()
}
