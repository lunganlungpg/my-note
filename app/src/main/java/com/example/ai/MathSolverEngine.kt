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

sealed interface GraphEquationsOcrResult {
    data class Success(
        val equations: List<String>,
        val latencyMs: Long = 0L,
        val providerName: String = "Gemini",
    ) : GraphEquationsOcrResult

    data class Error(val message: String) : GraphEquationsOcrResult
}

sealed interface AutoPairResult {
    data class Success(
        val provider: AiProviderType,
        val fastModelId: String,
        val accuracyModelId: String,
        val availableModels: List<String> = emptyList(),
        val latencyMs: Long,
    ) : AutoPairResult

    data class Error(
        val message: String,
        val detectedProvider: AiProviderType? = null,
    ) : AutoPairResult
}

sealed interface ModelScanResult {
    data class Success(
        val responsiveModels: List<String>,
        val fastModelId: String,
        val accuracyModelId: String,
        val fastestLatencyMs: Long,
    ) : ModelScanResult

    data class Error(val message: String) : ModelScanResult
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

    suspend fun extractGraphEquations(
        bitmap: Bitmap,
        settings: AppSettings,
    ): GraphEquationsOcrResult = GraphEquationsOcrResult.Error("Graph recognition not configured")

    suspend fun autoDetectAndPairKey(
        apiKey: String,
        preferredProvider: AiProviderType? = null,
    ): AutoPairResult

    suspend fun discoverResponsiveModels(
        provider: AiProviderType,
        apiKey: String,
    ): ModelScanResult

    fun resetNetworkConnections() {}
}

object AiProviderDetector {
    /**
     * Cleans common copy-paste artifacts from API keys: surrounding quotes, "Bearer ",
     * env-var prefixes like "GEMINI_API_KEY=", whitespace, newlines, and zero-width chars.
     */
    fun sanitizeApiKey(rawKey: String): String {
        var key = rawKey
            .replace(Regex("[\\u200B-\\u200D\\uFEFF\\r\\n\\t]"), "")
            .trim()
        // Strip leading "export KEY=" or "GEMINI_API_KEY=" style prefixes
        val eqIdx = key.indexOf('=')
        if (eqIdx in 1..40 && !key.startsWith("AIza") && !key.startsWith("sk-") && !key.startsWith("gsk_") && !key.startsWith("xai-")) {
            val left = key.substring(0, eqIdx).trim()
            if (left.matches(Regex("[A-Za-z0-9_\\-\\s]+"))) {
                key = key.substring(eqIdx + 1).trim()
            }
        }
        repeat(3) {
            key = key.trim().trim('"', '\'', '`').trim()
            when {
                key.startsWith("Authorization:", ignoreCase = true) -> {
                    key = key.substring(14).trim()
                }
                key.startsWith("Bearer ", ignoreCase = true) -> {
                    key = key.substring(7).trim()
                }
                key.startsWith("x-api-key:", ignoreCase = true) -> {
                    key = key.substring(10).trim()
                }
            }
        }
        key = key.trim().trim('"', '\'', '`').trim()
        // Remove any stray internal spaces from broken line wraps
        if (key.contains(' ')) {
            key = key.replace(" ", "")
        }
        return key
    }

    /**
     * Instant zero-latency API key fingerprinting based on known provider prefixes.
     * Returns null if prefix is ambiguous (in which case auto-pair probes candidate endpoints).
     */
    fun detectFromPrefix(rawKey: String): AiProviderType? {
        val key = sanitizeApiKey(rawKey)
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
        "You are an ultra-fast real-time handwritten math solver. Focus ONLY on the expression or equation with the bright RED '=' sign (including vertical '||' when written top-to-bottom). " +
            "Use ANY variable, function, or matrix definitions written above OR to the left of it (for example A = [[2,3],[4,5]] on the left of A'=, A^-1=, |A|=, A'A=, adj A=). " +
            "Also handle vertical handwriting seamlessly: (a) vertical column arithmetic (addition, subtraction, multiplication, or stacked expressions above a horizontal RED '=' or '====' underline) and (b) 90-degree rotated top-to-bottom vertical expressions ending at a vertical RED '||' equals sign.\n" +
            "Handle all 3 cases:\n" +
            "1. Expression ending with RED '=' (or RED '||' below vertical writing): evaluate or simplify completely — arithmetic, column sums, algebra, derivatives (d/dx), definite/indefinite integrals (∫), logarithms, trig identities (e.g. sin θ / cos θ = tan θ, sin²θ + cos²θ = 1, tan²θ = sec²θ - 1), and matrix operations (transpose A' or Aᵀ, inverse A⁻¹, determinant |A|, adjugate adj A, products A'A). Always give the best evaluated/simplified form.\n" +
            "2. Equation with terms on BOTH sides of RED '=' (linear, quadratic, polynomial, trig, log, systems): solve for unknown variable(s) and give concise roots (e.g. 'x = 2', 'x = 2, 3', 'x = (-1 ± √5)/2').\n" +
            "3. Pure assignment/definition ONLY when values are already written on the right of RED '=' (e.g. 'a = 5' or 'A = [[2,3],[4,5]]'): set is_definition=true, solved=false. NEVER mark an expression or vertical stack ending at RED '=' / '||' as a definition.\n" +
            "For matrix answers set is_matrix=true and fill matrix_rows (e.g. [[\"2\",\"4\"],[\"3\",\"5\"]]). " +
            "Return ONLY raw JSON: {\"solved\":true,\"is_definition\":false,\"answer_text\":\"42\",\"is_matrix\":false,\"matrix_rows\":[],\"error\":null}. " +
            "No explanation, no steps, no markdown fences. Use clean fractions (-5/2) and unicode (±, √, π, θ, ²)."

    const val USER_PROMPT: String =
        "Solve or simplify the handwritten math ending at or containing the bright RED '=' (horizontal or vertical '||') using any definitions above or to its left. Return ONLY valid JSON."

    const val OCR_SYSTEM_PROMPT: String =
        "You are a fast, accurate handwriting transcription engine for a calligraphy note app. " +
            "Read the handwritten word(s), phrase, or title in the image exactly as written (preserve intended capitalization and punctuation). " +
            "Return ONLY valid JSON: {\"readable\":true,\"text\":\"Hello World\"}. " +
            "If it is only a random scribble or empty, set readable=false and text=\"\"."

    const val OCR_USER_PROMPT: String =
        "Transcribe the handwritten text in this image for calligraphy conversion. Return only JSON."

    const val GRAPH_OCR_SYSTEM_PROMPT: String =
        "You are a fast, exact mathematical OCR engine for a 2D xy graphing calculator. " +
            "Read ALL handwritten mathematical equations, functions, or inequalities-as-curves in the image and output each one in clean ASCII calculator syntax suitable for plotting (using x and y, +, -, *, /, ^, sqrt(), cbrt(), abs(), sin(), cos(), tan(), asin(), acos(), atan(), ln(), log(), exp(), pi, e). " +
            "Examples: 'y = x^2 - 3*x + 2', 'x^2 + y^2 = 9', 'y = sin(2*x)', 'f(x) = sqrt(x + 4)', 'y = a*sin(k*x)'. " +
            "If an expression has no '=' sign (e.g. 'x^3 - x'), keep it as 'x^3 - x'. Ignore pure non-math doodles. " +
            "Return ONLY valid JSON: {\"readable\":true,\"equations\":[\"y = x^2\"]}. " +
            "If unreadable or empty, set readable=false and equations=[]."

    const val GRAPH_OCR_USER_PROMPT: String =
        "Transcribe the handwritten equation(s) in this image into clean plottable math strings. Return ONLY valid JSON."

    fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        // Scan from the last '}' backwards to find the tightest valid JSON object (guards against leaked thought braces)
        val lastEnd = trimmed.lastIndexOf('}')
        if (lastEnd > 0) {
            var depth = 0
            var inString = false
            var escaped = false
            for (i in lastEnd downTo 0) {
                val ch = trimmed[i]
                if (escaped) {
                    escaped = false
                    continue
                }
                if (ch == '\\' && inString) {
                    escaped = true
                    continue
                }
                if (ch == '"') {
                    inString = !inString
                } else if (!inString) {
                    if (ch == '}') depth++
                    else if (ch == '{') {
                        depth--
                        if (depth == 0) {
                            return trimmed.substring(i, lastEnd + 1)
                        }
                    }
                }
            }
        }
        val start = trimmed.indexOf('{')
        return if (start >= 0 && lastEnd > start) trimmed.substring(start, lastEnd + 1) else trimmed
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

            val matrixRows = mutableListOf<List<String>>()
            val rowsArray = json.optJSONArray("matrix_rows")
            if (rowsArray != null) {
                for (r in 0 until rowsArray.length()) {
                    val rowArr = rowsArray.optJSONArray(r) ?: continue
                    val rowList = mutableListOf<String>()
                    for (c in 0 until rowArr.length()) {
                        rowList.add(rowArr.optString(c, "").trim())
                    }
                    if (rowList.isNotEmpty()) {
                        matrixRows.add(rowList)
                    }
                }
            }

            val answerText = listOf("answer_text", "answer", "result")
                .firstNotNullOfOrNull { key ->
                    json.optString(key, "").trim().takeIf { it.isNotBlank() && it != "null" }
                }
                .orEmpty()

            val isMatrix = json.optBoolean("is_matrix", matrixRows.isNotEmpty())
            val hasValidAnswer = (isMatrix && matrixRows.isNotEmpty()) || answerText.isNotBlank()
            val solved = json.optBoolean("solved", hasValidAnswer)
            val error = json.optString("error", "").takeIf { it.isNotBlank() && it != "null" }

            if (!solved && !hasValidAnswer) {
                return MathSolveResult.Error(error ?: "Could not read expression")
            }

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
            // Graceful fallback if an alternate model returned a short plain-text answer
            val fallback = rawJson.trim()
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
                .removeSurrounding("\"")
                .trim()
            if (fallback.isNotBlank() && fallback.length <= 48 && !fallback.contains('{') && !fallback.contains('\n')) {
                MathSolveResult.Success(
                    answerText = fallback,
                    isMatrix = false,
                    matrixRows = emptyList(),
                    latencyMs = latencyMs,
                    providerName = providerName,
                )
            } else {
                MathSolveResult.Error("Could not parse math result")
            }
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

    fun parseGraphEquationsJson(
        rawJson: String,
        latencyMs: Long = 0L,
        providerName: String = "Gemini",
    ): GraphEquationsOcrResult {
        val cleaned = extractJsonObject(rawJson)
        if (cleaned.isEmpty()) {
            return GraphEquationsOcrResult.Error("Could not read handwritten equation")
        }
        return try {
            val json = JSONObject(cleaned)
            val readable = json.optBoolean("readable", true)
            val arr = json.optJSONArray("equations")
            val out = mutableListOf<String>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val eq = cleanPlottableEquationText(arr.optString(i, ""))
                    if (eq.isNotBlank()) out.add(eq)
                }
            } else {
                val single = cleanPlottableEquationText(json.optString("equation", ""))
                if (single.isNotBlank()) out.add(single)
            }
            val unique = out.distinct()
            if (!readable || unique.isEmpty()) {
                GraphEquationsOcrResult.Error("Write a clear equation like y = x² or x² + y² = 9")
            } else {
                GraphEquationsOcrResult.Success(
                    equations = unique,
                    latencyMs = latencyMs,
                    providerName = providerName,
                )
            }
        } catch (e: Exception) {
            val lines = rawJson.trim()
                .removePrefix("```")
                .removeSuffix("```")
                .lines()
                .map { cleanPlottableEquationText(it) }
                .filter { it.isNotBlank() && !it.startsWith("{") && !it.startsWith("}") && it.length <= 96 }
                .distinct()
            if (lines.isNotEmpty()) {
                GraphEquationsOcrResult.Success(lines, latencyMs, providerName)
            } else {
                GraphEquationsOcrResult.Error("Could not read handwritten equation")
            }
        }
    }

    private fun cleanPlottableEquationText(raw: String): String {
        return raw.trim()
            .removeSurrounding("\"")
            .removeSurrounding("`")
            .removePrefix("$")
            .removeSuffix("$")
            .trim()
    }
}
