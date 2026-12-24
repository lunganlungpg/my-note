package com.example.ai

import android.graphics.Bitmap
import com.example.model.AiProviderType
import com.example.model.AppSettings
import org.json.JSONObject

sealed interface MathSolveResult {
    data class Success(
        val answerText: String,
        val isMatrix: Boolean,
        val matrixRows: List<List<String>>,
        val latencyMs: Long = 0L,
        val providerName: String = "Gemini",
        /** What the model read, in calculator syntax; empty when it can't be written that way. */
        val expression: String = "",
        /** The phone worked the sum out itself and stands behind this answer. */
        val checkedOnDevice: Boolean = false,
    ) : MathSolveResult

    /** A definition such as "a = 5" or "A = [[1,2],[3,4]]": nothing to solve, but later lines may use it. */
    data object Definition : MathSolveResult

    /** Words that call for more than one line, such as the name of a theorem. [MathSolverEngine.explain] writes it. */
    data class Question(val text: String) : MathSolveResult

    /** A full explanation: statement and proof, a definition, the answer to a question. */
    data class Explanation(val question: String, val text: String, val latencyMs: Long = 0L, val providerName: String = "Gemini") : MathSolveResult

    /** @param failure set when the request itself failed; null when the model answered but couldn't read the writing. */
    data class Error(val message: String, val failure: AiFailure? = null) : MathSolveResult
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
    /** Answers what is written before the red equals sign: a sum, an equation, or a question in words. */
    suspend fun solve(bitmap: Bitmap, settings: AppSettings, highAccuracy: Boolean = false): MathSolveResult

    /** Writes about [question]. @param current what is on the page now, when it should become shorter or longer. */
    suspend fun explain(
        question: String, settings: AppSettings, length: NoteLength = NoteLength.NORMAL, current: String? = null,
    ): MathSolveResult = MathSolveResult.Error("Explanations are not available.")

    suspend fun transcribeHandwriting(bitmap: Bitmap, settings: AppSettings): HandwritingOcrResult

    suspend fun extractGraphEquations(bitmap: Bitmap, settings: AppSettings): GraphEquationsOcrResult =
        GraphEquationsOcrResult.Error("Graph recognition is not available")

    suspend fun autoDetectAndPairKey(apiKey: String, preferredProvider: AiProviderType? = null): AutoPairResult

    suspend fun discoverResponsiveModels(provider: AiProviderType, apiKey: String): ModelScanResult

    fun resetNetworkConnections() {}
}

object AiProviderDetector {
    private val KNOWN_PREFIXES = listOf("AIza", "AQ.", "sk-", "gsk_", "xai-")

    /** Undoes what copying tends to add: quotes, "Bearer ", "GEMINI_API_KEY=", line breaks and invisible characters. */
    fun sanitizeApiKey(rawKey: String): String {
        var key = rawKey.replace(Regex("[\\u200B-\\u200D\\u2060\\uFEFF\\r\\n\\t]"), "").trim()
        val equals = key.indexOf('=')
        if (equals in 1..40 && KNOWN_PREFIXES.none { key.startsWith(it) } &&
            key.substring(0, equals).matches(Regex("[A-Za-z0-9_\\-\\s]+"))
        ) {
            key = key.substring(equals + 1)
        }
        repeat(3) {
            key = key.trim().trim('"', '\'', '`', ';', ',').trim()
            for (label in listOf("Authorization:", "Bearer ", "x-api-key:", "x-goog-api-key:")) {
                if (key.startsWith(label, ignoreCase = true)) key = key.substring(label.length)
            }
        }
        return key.replace(" ", "")
    }

    /** Which service a key belongs to, from how it starts. Null when the start says nothing. */
    fun detectFromPrefix(rawKey: String): AiProviderType? {
        val key = sanitizeApiKey(rawKey)
        return when {
            key.length < 8 -> null
            key.startsWith("AIza") || key.startsWith("AQ.") -> AiProviderType.GOOGLE_GEMINI
            key.startsWith("sk-ant-") -> AiProviderType.ANTHROPIC
            key.startsWith("sk-or-") -> AiProviderType.OPENROUTER
            key.startsWith("gsk_") -> AiProviderType.GROQ
            key.startsWith("xai-") -> AiProviderType.XAI
            key.startsWith("sk-") -> AiProviderType.OPENAI
            else -> null
        }
    }
}

object MathSolverContract {
    /** More than this doesn't fit beside the writing. */
    private const val LONGEST_LINE = 90

    val SYSTEM_PROMPT: String = """
        You read a picture of handwriting that ends in an equals sign, and work out what belongs after it.
        The equals sign to answer is drawn in bright RED. Read what belongs to it: usually the line to its left, sometimes a column stacked above it, sometimes writing turned 90 degrees that ends in a red "||". Its ink is black. Blue ink is other writing on the page and only context. Use any values, functions or matrices defined there, for example a = 5, or A = [[2,3],[4,5]] written before A^-1 =.

        Decide which case it is:
        1. Maths, and nothing follows the red "=": evaluate or simplify completely. This covers arithmetic, column sums, fractions, algebra, derivatives, integrals, limits, logarithms, trigonometric identities and matrices (transpose, inverse, determinant, adjugate, products).
        2. Something follows the red "=" and there is an unknown: solve it and list every solution, for example "x = 2, 3" or "x = (1 ± √5)/2".
        3. Something follows the red "=" that only gives a name its value, for example "a = 5": set is_definition to true. Never use this when nothing follows the "=".
        4. Words instead of a sum: the name of a theorem, rule, lemma, law, formula or method, a term, a person, a place, or any question about any subject, in any language. Put the words into read_as as they are written, without the "=". If the question begins in the blue lines directly above, include them. Then:
           - If one short line answers it (a fact, a name, a number, a date, a translation), put that line in answer_text.
           - If it calls for more (a statement, a proof, a definition, an explanation, steps, a list, a comparison), set needs_note to true and leave answer_text empty. The name of a theorem, rule, lemma or law always needs a note.

        Reply with one JSON object and nothing else:
        {"needs_note":false,"is_definition":false,"read_as":"12*(3+4)","answer_text":"84","is_matrix":false,"matrix_rows":[],"error":null}
        read_as is exactly what you read. Write maths in calculator syntax: * / ^ sqrt() ln() log() sin() pi. Add "=" and the right side only if something follows the "=". Use "" for matrices and calculus.
        answer_text is the answer alone, without working. Prefer exact forms such as 5/6, √2 or 3π.
        For a matrix answer set is_matrix to true and give matrix_rows as strings, for example [["2","4"],["3","5"]].
        If you can't read it, put a short reason in error and leave answer_text empty.
    """.trimIndent()

    const val USER_PROMPT: String = "Work out what belongs after the red equals sign. Reply with the JSON object only."

    val OCR_SYSTEM_PROMPT: String = """
        You copy out handwritten words. Write exactly what is in the picture, keeping capitals and punctuation, with a line break wherever the writing starts a new line.
        Reply with one JSON object and nothing else: {"readable":true,"text":"Hello World"}.
        If it is empty or only a scribble, set readable to false and text to "".
    """.trimIndent()

    const val OCR_USER_PROMPT: String = "Copy out the handwriting in this picture. Reply with the JSON object only."

    val GRAPH_OCR_SYSTEM_PROMPT: String = """
        You read handwritten equations for a graphing calculator. Write each one in plain calculator syntax using x and y, + - * / ^, sqrt() cbrt() abs() sin() cos() tan() asin() acos() atan() ln() log() exp() pi e.
        Examples: "y = x^2 - 3*x + 2", "x^2 + y^2 = 9", "y = sin(2*x)", "x^3 - x". Keep an expression without "=" as it is. Ignore drawings.
        Reply with one JSON object and nothing else: {"readable":true,"equations":["y = x^2"]}. If there is nothing to read, set readable to false and equations to [].
    """.trimIndent()

    const val GRAPH_OCR_USER_PROMPT: String = "Read the handwritten equations in this picture. Reply with the JSON object only."

    /** The last complete JSON object in [raw]; models sometimes print notes or a draft before it. */
    fun extractJsonObject(raw: String): String {
        val found = mutableListOf<String>()
        var start = -1
        var depth = 0
        var inString = false
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            when {
                inString && ch == '\\' -> i++
                ch == '"' && depth > 0 -> inString = !inString
                inString -> Unit
                ch == '{' -> { if (depth == 0) start = i; depth++ }
                ch == '}' && depth > 0 -> { depth--; if (depth == 0) found += raw.substring(start, i + 1) }
            }
            i++
        }
        return found.lastOrNull { runCatching { JSONObject(it).length() > 0 }.getOrDefault(false) } ?: raw.trim()
    }

    private fun parse(raw: String): JSONObject? = runCatching { JSONObject(extractJsonObject(raw)) }.getOrNull()

    private fun JSONObject.text(vararg keys: String): String =
        keys.firstNotNullOfOrNull { key -> optString(key, "").trim().takeIf { it.isNotEmpty() && it != "null" } }.orEmpty()

    private fun plainText(raw: String): String =
        raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim().removeSurrounding("\"").trim()

    fun parseSolutionJson(raw: String, latencyMs: Long = 0L, providerName: String = "Gemini"): MathSolveResult {
        if (raw.isBlank()) return MathSolveResult.Error("The model sent an empty answer.")
        val json = parse(raw)
        if (json == null) {
            // Some models answer with the bare value
            val bare = plainText(raw)
            return if (bare.length in 1..48 && '{' !in bare && '\n' !in bare) {
                MathSolveResult.Success(bare, false, emptyList(), latencyMs, providerName)
            } else {
                MathSolveResult.Error("The answer could not be understood.")
            }
        }
        if (json.optBoolean("is_definition", false)) return MathSolveResult.Definition

        val rows = mutableListOf<List<String>>()
        json.optJSONArray("matrix_rows")?.let { array ->
            for (r in 0 until array.length()) {
                val row = array.optJSONArray(r) ?: continue
                val cells = (0 until row.length()).map { row.optString(it, "").trim() }
                if (cells.isNotEmpty()) rows += cells
            }
        }
        val width = rows.maxOfOrNull { it.size } ?: 0
        val answer = json.text("answer_text", "answer", "result")
        val readAs = json.text("read_as", "expression")
        val isMatrix = rows.isNotEmpty() && (json.optBoolean("is_matrix", answer.isEmpty()) || answer.isEmpty())
        // Longer than fits beside the writing, whatever the model called it
        val isLong = answer.length > LONGEST_LINE || '\n' in answer
        return when {
            json.optBoolean("needs_note", false) && readAs.isNotEmpty() && !isMatrix ->
                ExplanationContract.tidy(answer).takeIf { isLong }?.let { MathSolveResult.Explanation(readAs, it, latencyMs, providerName) }
                    ?: MathSolveResult.Question(readAs.trimEnd('=', ' '))
            isMatrix -> MathSolveResult.Success(
                answerText = "",
                isMatrix = true,
                matrixRows = rows.map { row -> row + List(width - row.size) { "" } },
                latencyMs = latencyMs,
                providerName = providerName,
            )
            isLong && readAs.isNotEmpty() ->
                MathSolveResult.Explanation(readAs.trimEnd('=', ' '), ExplanationContract.tidy(answer) ?: answer, latencyMs, providerName)
            answer.isNotEmpty() -> MathSolveResult.Success(
                answerText = tidyAnswer(answer),
                isMatrix = false,
                matrixRows = emptyList(),
                latencyMs = latencyMs,
                providerName = providerName,
                expression = readAs,
            )
            else -> MathSolveResult.Error(json.text("error").ifEmpty { "Could not read this. Try writing it a little larger." })
        }
    }

    /** Removes LaTeX and stray decoration that would look odd in a handwritten note. */
    fun tidyAnswer(raw: String): String {
        var s = raw.trim().trim('$').trim()
        if ('\\' in s) {
            s = s.replace(Regex("\\\\[dt]?frac\\{([^{}]+)\\}\\{([^{}]+)\\}")) { m ->
                fun part(t: String) = if (t.length > 1 && t.any { it in "+- " }) "($t)" else t
                "${part(m.groupValues[1])}/${part(m.groupValues[2])}"
            }
                .replace(Regex("\\\\sqrt\\{([^{}]+)\\}")) { m -> if (m.groupValues[1].length > 1) "√(${m.groupValues[1]})" else "√${m.groupValues[1]}" }
                .replace(Regex("\\\\(text|mathrm|left|right|boxed|displaystyle)\\b"), "")
            for ((name, symbol) in LATEX_SYMBOLS) s = s.replace("\\$name", symbol)
            s = s.replace(Regex("\\\\[,;! ]"), " ").replace(Regex("[{}]"), "").replace("\\", "")
        }
        return s.replace(Regex("[ \\t]+"), " ").trim()
    }

    private val LATEX_SYMBOLS = listOf(
        "pm" to "±", "times" to "×", "cdot" to "·", "div" to "÷", "pi" to "π", "theta" to "θ", "infty" to "∞",
        "approx" to "≈", "leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥", "neq" to "≠", "ne" to "≠", "alpha" to "α", "beta" to "β",
        "lambda" to "λ", "degree" to "°", "circ" to "°", "ln" to "ln", "sin" to "sin", "cos" to "cos", "tan" to "tan", "log" to "log",
    )

    fun parseOcrJson(raw: String, latencyMs: Long = 0L, providerName: String = "Gemini"): HandwritingOcrResult {
        val json = parse(raw)
        val text = json?.text("text") ?: plainText(raw).takeIf { it.length <= 400 && !it.startsWith("{") }.orEmpty()
        val readable = json?.optBoolean("readable", true) ?: true
        return if (!readable || text.isBlank()) {
            HandwritingOcrResult.Error("Couldn't read any words there. Try writing them a little larger.")
        } else {
            HandwritingOcrResult.Success(text, latencyMs, providerName)
        }
    }

    fun parseGraphEquationsJson(raw: String, latencyMs: Long = 0L, providerName: String = "Gemini"): GraphEquationsOcrResult {
        val json = parse(raw)
        val lines = if (json != null) {
            val array = json.optJSONArray("equations")
            if (array != null) (0 until array.length()).map { array.optString(it, "") } else listOf(json.optString("equation", ""))
        } else {
            plainText(raw).lines()
        }
        val equations = lines.map { it.trim().removeSurrounding("\"").removeSurrounding("`").trim('$').trim() }
            .filter { it.isNotEmpty() && it.length <= 96 && '{' !in it && '}' !in it }
            .distinct()
        val readable = json?.optBoolean("readable", true) ?: true
        return if (!readable || equations.isEmpty()) {
            GraphEquationsOcrResult.Error("Couldn't find an equation. Write one such as y = x² or x² + y² = 9.")
        } else {
            GraphEquationsOcrResult.Success(equations, latencyMs, providerName)
        }
    }
}
