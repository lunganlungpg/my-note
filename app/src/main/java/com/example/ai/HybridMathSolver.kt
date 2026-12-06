package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.BUILTIN_GEMINI_PROVIDER_ID
import com.example.model.GeminiModelOption

private const val TAG = "HybridMathSolver"

/**
 * Multi-AI Router with Automatic Smart Failover:
 * Uses the user's selected provider (Built-in Gemini via Firebase AI Logic OR any paired
 * Gemini / OpenAI / Claude / Groq / OpenRouter / xAI key) and, when Auto-Failover is enabled,
 * seamlessly falls back to the next fastest paired provider or Built-in Gemini on errors.
 */
class HybridMathSolver(
    private val firebaseSolver: FirebaseAiMathSolver = FirebaseAiMathSolver(),
    private val multiRestSolver: MultiAiRestSolver = MultiAiRestSolver(),
) : MathSolverEngine {

    override suspend fun solve(
        bitmap: Bitmap,
        model: GeminiModelOption,
        settings: AppSettings,
        highAccuracy: Boolean,
    ): MathSolveResult {
        val activePaired = settings.activePairedProvider()
        if (activePaired == null || settings.activeProviderId == BUILTIN_GEMINI_PROVIDER_ID) {
            val primaryResult = firebaseSolver.solve(bitmap, model, highAccuracy)
            if (primaryResult !is MathSolveResult.Error || !settings.autoFailoverEnabled) {
                return primaryResult
            }
            // Fail over to fastest paired external provider if Built-in Gemini hit an error
            val backup = settings.pairedProviders.minByOrNull {
                if (it.lastLatencyMs > 0L) it.lastLatencyMs else Long.MAX_VALUE
            }
            if (backup != null) {
                Log.w(TAG, "Built-in Gemini failed; failing over to ${backup.provider.badgeShort}")
                return multiRestSolver.solveWithProvider(bitmap, backup, highAccuracy)
            }
            return primaryResult
        }

        val primaryResult = multiRestSolver.solveWithProvider(bitmap, activePaired, highAccuracy)
        if (primaryResult !is MathSolveResult.Error || !settings.autoFailoverEnabled) {
            return primaryResult
        }

        // Auto-failover chain: try next fastest paired provider, then Built-in Gemini
        val otherPaired = settings.pairedProviders
            .filter { it.id != activePaired.id }
            .sortedBy { if (it.lastLatencyMs > 0L) it.lastLatencyMs else Long.MAX_VALUE }

        for (backup in otherPaired) {
            Log.w(TAG, "${activePaired.provider.badgeShort} failed; failing over to ${backup.provider.badgeShort}")
            val res = multiRestSolver.solveWithProvider(bitmap, backup, highAccuracy)
            if (res !is MathSolveResult.Error) return res
        }

        Log.w(TAG, "External providers failed; failing over to Built-in Gemini")
        return firebaseSolver.solve(bitmap, model, highAccuracy)
    }

    override suspend fun transcribeHandwriting(
        bitmap: Bitmap,
        settings: AppSettings,
    ): HandwritingOcrResult {
        val activePaired = settings.activePairedProvider()
        if (activePaired == null || settings.activeProviderId == BUILTIN_GEMINI_PROVIDER_ID) {
            val res = firebaseSolver.transcribeDoodle(bitmap)
            if (res !is HandwritingOcrResult.Error || !settings.autoFailoverEnabled) return res
            val backup = settings.pairedProviders.firstOrNull() ?: return res
            return multiRestSolver.transcribeWithProvider(bitmap, backup)
        }

        val primary = multiRestSolver.transcribeWithProvider(bitmap, activePaired)
        if (primary !is HandwritingOcrResult.Error || !settings.autoFailoverEnabled) return primary
        return firebaseSolver.transcribeDoodle(bitmap)
    }

    override suspend fun autoDetectAndPairKey(
        apiKey: String,
        preferredProvider: AiProviderType?,
    ): AutoPairResult {
        return multiRestSolver.autoDetectAndPairKey(apiKey, preferredProvider)
    }
}
