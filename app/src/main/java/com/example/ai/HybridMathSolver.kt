package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.GeminiModelOption

private const val TAG = "HybridMathSolver"

/**
 * Standalone Firebase-free Multi-AI Router with Smart Auto-Failover.
 * Routes directly over HTTP/2 to the user's paired AI provider(s):
 * Google Gemini API, OpenAI, Anthropic Claude, Groq, OpenRouter, or xAI Grok.
 */
class HybridMathSolver(
    private val multiRestSolver: MultiAiRestSolver = MultiAiRestSolver(),
) : MathSolverEngine {

    override suspend fun solve(
        bitmap: Bitmap,
        model: GeminiModelOption,
        settings: AppSettings,
        highAccuracy: Boolean,
    ): MathSolveResult {
        val activePaired = settings.activePairedProvider()
            ?: return MathSolveResult.Error(
                "Pair an AI API key in Settings (Gemini, OpenAI, Claude, Groq…)",
            )

        val primaryResult = multiRestSolver.solveWithProvider(bitmap, activePaired, highAccuracy)
        if (primaryResult !is MathSolveResult.Error || !settings.autoFailoverEnabled) {
            return primaryResult
        }

        // Auto-failover chain across all other paired providers ordered by lowest latency
        val otherPaired = settings.pairedProviders
            .filter { it.id != activePaired.id }
            .sortedBy { if (it.lastLatencyMs > 0L) it.lastLatencyMs else Long.MAX_VALUE }

        for (backup in otherPaired) {
            Log.w(TAG, "${activePaired.provider.badgeShort} failed; failing over to ${backup.provider.badgeShort}")
            val res = multiRestSolver.solveWithProvider(bitmap, backup, highAccuracy)
            if (res !is MathSolveResult.Error) return res
        }

        return primaryResult
    }

    override suspend fun transcribeHandwriting(
        bitmap: Bitmap,
        settings: AppSettings,
    ): HandwritingOcrResult {
        val activePaired = settings.activePairedProvider()
            ?: return HandwritingOcrResult.Error(
                "Pair an AI API key in Settings to convert doodles to calligraphy",
            )

        val primary = multiRestSolver.transcribeWithProvider(bitmap, activePaired)
        if (primary !is HandwritingOcrResult.Error || !settings.autoFailoverEnabled) return primary

        val otherPaired = settings.pairedProviders
            .filter { it.id != activePaired.id }
            .sortedBy { if (it.lastLatencyMs > 0L) it.lastLatencyMs else Long.MAX_VALUE }

        for (backup in otherPaired) {
            val res = multiRestSolver.transcribeWithProvider(bitmap, backup)
            if (res !is HandwritingOcrResult.Error) return res
        }

        return primary
    }

    override suspend fun autoDetectAndPairKey(
        apiKey: String,
        preferredProvider: AiProviderType?,
    ): AutoPairResult {
        return multiRestSolver.autoDetectAndPairKey(apiKey, preferredProvider)
    }

    override fun resetNetworkConnections() {
        multiRestSolver.resetConnectionPool()
    }
}
