package com.example.ai

import android.graphics.Bitmap
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.GeminiModelOption
import org.json.JSONObject

sealed interface MathSolveResult {
    data class Success(
        val answerText: String,
        val isMatrix: Boolean,
        val matrixRows: List<List<String>>,
        val latencyMs: Long = 0L,
        val providerName: String = "Gemini",
    ) : MathSolveResult

    /** Pure variable/function/matrix definition such as 'a = 5' or 'A = [[1,2],[3,4]]' with nothing to solve. */
    data object Definition : MathSolveResult

    data class Error(val message: String) : MathSolveResult
}

sealed interface HandwritingOcrResult {
    data class Success(
        val text: String,
        val latencyMs: Long = 0L,
        val providerName: String = "Gemini",
    ) : HandwritingOcrResult

    data class Error(val message: String) : HandwritingOcrResult
}

sealed interface AutoPairResult {
    data class Success(
        val provider: AiProviderType,
        val fastModelId: String,
        val accuracyModelId: String,
        val latencyMs: Long,
    ) : AutoPairResult

    data class Error(
        val message: String,
        val detectedProvider: AiProviderType? = null,
    ) : AutoPairResult
}

interface MathSolverEngine {
    suspend fun solve(
        bitmap: Bitmap,
        model: GeminiModelOption,
        settings: AppSettings,
        highAccuracy: Boolean = false,
    ): MathSolveResult

    suspend fun transcribeHandwriting(
        bitmap: Bitmap,
        settings: AppSettings,
    ): HandwritingOcrResult

    suspend fun autoDetectAndPairKey(
        apiKey: String,
        preferredProvider: AiProviderType? = null,
    ): AutoPairResult

    fun resetNetworkConnections() {}
}

object AiProviderDetector {
    /**
     * Instant zero-latency API key fingerprinting based on known provider prefixes.
     * Returns null if prefix is ambiguous (in which case auto-pair probes candidate endpoints).
     */
    fun detectFromPrefix(rawKey: String): AiProviderType? {
        val key = rawKey.trim()
        if (key.length < 8) return null
        return when {
            key.startsWith("AIza") -> AiProviderType.GOOGLE_GEMINI
            key.startsWith("sk-ant-") -> AiProviderType.ANTHROPIC
            key.startsWith("sk-or-") -> AiProviderType.OPENROUTER
            key.startsWith("gsk_") -> AiProviderType.GROQ
            key.startsWith("xai-") -> AiProviderType.XAI
            key.startsWith("sk-") -> AiProviderType.OPENAI
            else -> null
        }
    }

    val externalProviders: List<AiProviderType> = listOf(
        AiProviderType.GOOGLE_GEMINI,
        AiProviderType.OPENAI,
        AiProviderType.ANTHROPIC,
        AiProviderType.GROQ,
        AiProviderType.OPENROUTER,
        AiProviderType.XAI,
    )
}

object MathSolverContract {
    const val SYSTEM_PROMPT: String =
        "You are an ultra-fast real-time handwritten math solver. Focus ONLY on the expression or equation with the bright RED '=' sign. " +
            "Use any variable, function, matrix, or system equations written above it if referenced. " +
            "Handle all 3 cases:\n" +
            "1. Expression ending with RED '=': evaluate/simplify (arithmetic, algebra, trig, calculus, matrices).\n" +
            "2. Equation with terms on BOTH sides of RED '=' (linear, quadratic, polynomial, trig, log, systems): solve for unknown variable(s) and give concise roots (e.g. 'x = 2', 'x = 2, 3', 'x = (-1 ± √5)/2').\n" +
            "3. Pure assignment/definition only (e.g. 'a = 5', 'A = [[1,2],[3,4]]'): set is_definition=true, solved=false.\n" +
            "Return ONLY valid JSON: {\"solved\":true,\"is_definition\":false,\"answer_text\":\"42\",\"is_matrix\":false,\"matrix_rows\":[],\"error\":null}. " +
            "No steps, no markdown fences. Use clean fractions (21/2) and unicode (±, √, π)."

    const val USER_PROMPT: String =
        "Solve the expression or equation with the bright RED '=' sign. Return only JSON."

    const val OCR_SYSTEM_PROMPT: String =
        "You are a fast, accurate handwriting transcription engine for a calligraphy note app. " +
            "Read the handwritten word(s), phrase, or title in the image exactly as written (preserve intended capitalization and punctuation). " +
            "Return ONLY valid JSON: {\"readable\":true,\"text\":\"Hello World\"}. " +
            "If it is only a random scribble or empty, set readable=false and text=\"\"."

    const val OCR_USER_PROMPT: String =
        "Transcribe the handwritten text in this image for calligraphy conversion. Return only JSON."

    fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
    }

    fun parseSolutionJson(
        rawJson: String,
        latencyMs: Long = 0L,
        providerName: String = "Gemini",
    ): MathSolveResult {
        val cleaned = extractJsonObject(rawJson)
        if (cleaned.isEmpty()) {
            return MathSolveResult.Error("Model returned an empty response.")
        }
        return try {
            val json = JSONObject(cleaned)
            val isDefinition = json.optBoolean("is_definition", false)
            if (isDefinition) {
                return MathSolveResult.Definition
            }
            val solved = json.optBoolean("solved", false)
            val error = json.optString("error", "").takeIf { it.isNotBlank() && it != "null" }
            if (!solved) {
                return MathSolveResult.Error(error ?: "Could not read expression")
            }

            val isMatrix = json.optBoolean("is_matrix", false)
            val matrixRows = mutableListOf<List<String>>()
            val rowsArray = json.optJSONArray("matrix_rows")
            if (rowsArray != null) {
                for (r in 0 until rowsArray.length()) {
                    val rowArr = rowsArray.optJSONArray(r) ?: continue
                    val rowList = mutableListOf<String>()
                    for (c in 0 until rowArr.length()) {
                        rowList.add(rowArr.optString(c, ""))
                    }
                    if (rowList.isNotEmpty()) {
                        matrixRows.add(rowList)
                    }
                }
            }

            val answerText = json.optString("answer_text", "").trim()
            if (isMatrix && matrixRows.isNotEmpty()) {
                MathSolveResult.Success(
                    answerText = "",
                    isMatrix = true,
                    matrixRows = matrixRows,
                    latencyMs = latencyMs,
                    providerName = providerName,
                )
            } else if (answerText.isNotBlank()) {
                MathSolveResult.Success(
                    answerText = answerText,
                    isMatrix = false,
                    matrixRows = emptyList(),
                    latencyMs = latencyMs,
                    providerName = providerName,
                )
            } else {
                MathSolveResult.Error(error ?: "No answer produced for expression")
            }
        } catch (e: Exception) {
            MathSolveResult.Error("Could not parse math result")
        }
    }

    fun parseOcrJson(
        rawJson: String,
        latencyMs: Long = 0L,
        providerName: String = "Gemini",
    ): HandwritingOcrResult {
        val cleaned = extractJsonObject(rawJson)
        if (cleaned.isEmpty()) {
            return HandwritingOcrResult.Error("Could not recognize handwriting")
        }
        return try {
            val json = JSONObject(cleaned)
            val readable = json.optBoolean("readable", true)
            val text = json.optString("text", "").trim()
            if (!readable || text.isBlank()) {
                HandwritingOcrResult.Error("Write clear words to convert to calligraphy")
            } else {
                HandwritingOcrResult.Success(
                    text = text,
                    latencyMs = latencyMs,
                    providerName = providerName,
                )
            }
        } catch (e: Exception) {
            // Graceful fallback if an external model returned plain text
            val fallback = rawJson.trim().removeSurrounding("\"").trim()
            if (fallback.isNotBlank() && fallback.length <= 120 && !fallback.startsWith("{")) {
                HandwritingOcrResult.Success(fallback, latencyMs, providerName)
            } else {
                HandwritingOcrResult.Error("Could not recognize handwriting")
            }
        }
    }
}
