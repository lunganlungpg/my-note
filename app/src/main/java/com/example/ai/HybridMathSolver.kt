package com.example.ai

import android.graphics.Bitmap
import com.example.model.AppSettings
import com.example.model.ConnectionMode
import com.example.model.GeminiModelOption

class HybridMathSolver(
    private val firebaseSolver: FirebaseAiMathSolver = FirebaseAiMathSolver(),
    private val directRestSolver: DirectRestMathSolver = DirectRestMathSolver(),
) : MathSolverEngine {

    override suspend fun solve(
        bitmap: Bitmap,
        model: GeminiModelOption,
        settings: AppSettings,
    ): MathSolveResult {
        return when (settings.connectionMode) {
            ConnectionMode.BUILTIN_GEMINI -> firebaseSolver.solve(bitmap, model)
            ConnectionMode.CUSTOM_API_KEY -> directRestSolver.solve(bitmap, settings.customApiKey, model)
        }
    }

    override suspend fun testCustomApiKey(
        apiKey: String,
        model: GeminiModelOption,
    ): ConnectionTestResult {
        return directRestSolver.testConnection(apiKey, model)
    }
}
