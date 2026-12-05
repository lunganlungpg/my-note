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
            "Solve ONLY the mathematical expression ending with the RED '=' sign. " +
            "Use any variable, function, or matrix definitions written above it if referenced (e.g., A', A^-1). " +
            "Support arithmetic, algebra, trigonometry, calculus (integrals/derivatives), and linear algebra (matrices). " +
            "Return ONLY valid JSON matching this schema: " +
            "{\"solved\": true, \"answer_text\": \"5x\", \"is_matrix\": false, \"matrix_rows\": [], \"error\": null}\n" +
            "Rules:\n" +
            "- Keep `answer_text` concise (final simplified answer only, no steps).\n" +
            "- For fractions, use clean notation like `21/2` or `10.5`.\n" +
            "- If the result is a matrix, set `is_matrix: true`, put rows as a 2D array of strings in `matrix_rows`, and leave `answer_text` empty.\n" +
            "- If the handwriting is unreadable or incomplete, set `solved: false` and explain briefly in `error`."

    const val USER_PROMPT: String =
        "Solve the handwritten math expression ending with the bright RED '=' sign in this image. Return only the JSON object."

    fun parseSolutionJson(rawJson: String): MathSolveResult {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return MathSolveResult.Error("Model returned an empty response.")
        }
        return try {
            val json = JSONObject(trimmed)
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
