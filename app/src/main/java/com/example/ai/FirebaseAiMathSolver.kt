package com.example.ai

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.example.model.GeminiModelOption
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

private const val TAG = "FirebaseAiMathSolver"
private const val FAST_PRIMARY_TIMEOUT_MS = 14_000L
private const val FALLBACK_TIMEOUT_MS = 24_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class FirebaseAiMathSolver {

    private val mathSolutionSchema = Schema.obj(
        properties = mapOf(
            "solved" to Schema.boolean(description = "Whether the expression or equation with the red equals sign was solved"),
            "is_definition" to Schema.boolean(description = "True only when the red equals line is a pure variable/matrix assignment like a = 5"),
            "answer_text" to Schema.string(description = "Final simplified answer or equation roots (e.g. x = 2, 3), or empty if is_matrix is true"),
            "is_matrix" to Schema.boolean(description = "True when the result is a matrix"),
            "matrix_rows" to Schema.array(
                items = Schema.array(items = Schema.string()),
                description = "2D array of strings representing matrix rows when is_matrix is true",
            ),
            "error" to Schema.string(
                description = "Brief reason when solved is false and is_definition is false",
                nullable = true,
            ),
        ),
        optionalProperties = listOf("error", "is_definition"),
    )

    private val ocrSchema = Schema.obj(
        properties = mapOf(
            "readable" to Schema.boolean(description = "Whether readable handwritten text was found"),
            "text" to Schema.string(description = "Exact transcribed handwritten text"),
        ),
    )

    private fun createMathModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = content { text(MathSolverContract.SYSTEM_PROMPT) },
            generationConfig = generationConfig {
                temperature = 0.0f
                responseMimeType = "application/json"
                responseSchema = mathSolutionSchema
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
        )

    private fun createOcrModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = content { text(MathSolverContract.OCR_SYSTEM_PROMPT) },
            generationConfig = generationConfig {
                temperature = 0.0f
                responseMimeType = "application/json"
                responseSchema = ocrSchema
                maxOutputTokens = 1024
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
        )

    // Ultra-fast default model: ThinkingLevel.MINIMAL slashes TTFT for real-time math solving
    private val flashLiteFastModel by lazy {
        createMathModel(
            modelName = GeminiModelOption.FLASH_LITE.modelId,
            level = ThinkingLevel.MINIMAL,
        )
    }

    // High-accuracy model: gemini-4-hydrogen requires ThinkingLevel.LOW or higher (MINIMAL throws HTTP 400)
    private val hydrogenModel by lazy {
        createMathModel(
            modelName = GeminiModelOption.HYDROGEN.modelId,
            level = ThinkingLevel.LOW,
        )
    }

    private val flashLiteOcrModel by lazy {
        createOcrModel(
            modelName = GeminiModelOption.FLASH_LITE.modelId,
            level = ThinkingLevel.MINIMAL,
        )
    }

    private val hydrogenOcrModel by lazy {
        createOcrModel(
            modelName = GeminiModelOption.HYDROGEN.modelId,
            level = ThinkingLevel.LOW,
        )
    }

    suspend fun solve(
        bitmap: Bitmap,
        preferredModel: GeminiModelOption,
        highAccuracy: Boolean = false,
    ): MathSolveResult {
        val startMs = SystemClock.elapsedRealtime()
        val (primary, fallback) = when {
            highAccuracy || preferredModel == GeminiModelOption.HYDROGEN -> hydrogenModel to flashLiteFastModel
            else -> flashLiteFastModel to hydrogenModel
        }

        val prompt = content {
            image(bitmap)
            text(MathSolverContract.USER_PROMPT)
        }

        return try {
            val jsonString = runWithFallback(primary, fallback) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString()
            }
            val elapsed = SystemClock.elapsedRealtime() - startMs
            MathSolverContract.parseSolutionJson(
                rawJson = jsonString,
                latencyMs = elapsed,
                providerName = "Built-in Gemini",
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Math solving timed out after fallback attempt", e)
            MathSolveResult.Error("Request timed out — tap ? to retry")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI math solve failed", e)
            MathSolveResult.Error(e.localizedMessage ?: "Solving failed")
        }
    }

    suspend fun transcribeDoodle(bitmap: Bitmap): HandwritingOcrResult {
        val startMs = SystemClock.elapsedRealtime()
        val prompt = content {
            image(bitmap)
            text(MathSolverContract.OCR_USER_PROMPT)
        }
        return try {
            val jsonString = runWithFallback(flashLiteOcrModel, hydrogenOcrModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString()
            }
            val elapsed = SystemClock.elapsedRealtime() - startMs
            MathSolverContract.parseOcrJson(
                rawJson = jsonString,
                latencyMs = elapsed,
                providerName = "Built-in Gemini",
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Handwriting OCR timed out", e)
            HandwritingOcrResult.Error("Calligraphy recognition timed out")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI OCR failed", e)
            HandwritingOcrResult.Error(e.localizedMessage ?: "Could not recognize handwriting")
        }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(FAST_PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${FAST_PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }
}
