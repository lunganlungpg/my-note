package com.example.ai

import android.graphics.Bitmap
import com.example.model.AppSettings
import com.example.model.GeminiModelOption
import org.json.JSONObject

sealed interface MathSolveResult {
    data class Success(
        val answerText: String,
        val isMatrix: Boolean,
        val matrixRows: List<List<String>>,
    ) : MathSolveResult

    /** Pure variable/function/matrix definition such as 'a = 5' or 'A = [[1,2],[3,4]]' with nothing to solve. */
    data object Definition : MathSolveResult

    data class Error(val message: String) : MathSolveResult
}

sealed interface ConnectionTestResult {
    data class Success(val modelId: String, val latencyMs: Long) : ConnectionTestResult
    data class Error(val message: String) : ConnectionTestResult
}

interface MathSolverEngine {
    suspend fun solve(
        bitmap: Bitmap,
        model: GeminiModelOption,
        settings: AppSettings,
    ): MathSolveResult

    suspend fun testCustomApiKey(
        apiKey: String,
        model: GeminiModelOption,
    ): ConnectionTestResult
}

object MathSolverContract {
    const val SYSTEM_PROMPT: String =
        "You are a real-time handwritten math solver. Look at the handwritten notes. " +
            "Focus ONLY on the mathematical expression or equation containing the bright RED '=' sign. " +
            "Use any variable, function, matrix definitions, or paired equations written above it if referenced (e.g., A', A^-1, systems of equations). " +
            "Handle ALL three cases accurately:\n" +
            "1. Expression ending with the RED '=' (nothing to the right of the RED '='): evaluate or simplify it (arithmetic, algebra, trigonometry, limits, derivatives, integrals, matrix operations).\n" +
            "2. Equation containing the RED '=' with terms on BOTH sides (e.g., linear equations like '2x + 3 = 7', quadratic equations like 'x^2 - 5x + 6 = 0', cubic/polynomial, rational, radical, exponential, logarithmic, trigonometric equations, or the final equation of a simultaneous system written above it): SOLVE for the unknown variable(s) and return the concise solution (e.g., 'x = 2', 'x = 2, 3', 'x = -1 ± 2i', 'x = (-1 ± √5)/2', 'x = 2, y = 3', or 'no real solution' / exact complex roots).\n" +
            "3. Pure definition/assignment only (e.g., 'a = 5', 'A = [[1, 2], [3, 4]]', 'f(x) = x^2 + 1' where a single variable or function is simply being assigned an explicit value/matrix/formula and cannot be solved further): set \"is_definition\": true and \"solved\": false.\n" +
            "Return ONLY valid JSON matching this schema: " +
            "{\"solved\": true, \"is_definition\": false, \"answer_text\": \"x = 2, 3\", \"is_matrix\": false, \"matrix_rows\": [], \"error\": null}\n" +
            "Rules:\n" +
            "- Keep `answer_text` concise (final simplified answer or root values only, no intermediate steps).\n" +
            "- For fractions, use clean notation like `21/2` or `-3/4`. Use clean unicode symbols like `±`, `√`, `π` when helpful.\n" +
            "- If the result is a matrix, set `is_matrix: true`, put rows as a 2D array of strings in `matrix_rows`, and leave `answer_text` empty.\n" +
            "- If the handwriting is truly unreadable or incomplete, set `solved: false`, `is_definition: false`, and explain briefly in `error`."

    const val USER_PROMPT: String =
        "Evaluate the expression or solve the equation containing the bright RED '=' sign in this image (including linear, quadratic, polynomial, calculus, trigonometry, matrix, or multi-line system equations). Return only the JSON object."

    fun parseSolutionJson(rawJson: String): MathSolveResult {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return MathSolveResult.Error("Model returned an empty response.")
        }
        return try {
            val json = JSONObject(trimmed)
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
                )
            } else if (answerText.isNotBlank()) {
                MathSolveResult.Success(
                    answerText = answerText,
                    isMatrix = false,
                    matrixRows = emptyList(),
                )
            } else {
                MathSolveResult.Error(error ?: "No answer produced for expression")
            }
        } catch (e: Exception) {
            MathSolveResult.Error("Could not parse math result")
        }
    }
}
