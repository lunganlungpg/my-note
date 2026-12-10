package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.GeminiModelOption
import com.example.model.PairedAiProvider

private const val TAG = "HybridMathSolver"

/**
 * Standalone Firebase-free Multi-Key & Multi-Model AI Router with Smart 2D Auto-Failover:
 * 1. Within the active API key, tries the user's chosen model (or fastest responsive model),
 *    automatically rotating across all healthy responsive models on that key if one runs out.
 * 2. If all models on a key hit quota/errors, automatically fails over to the next healthy
 *    paired API key (supporting multiple keys of the same provider OR different providers!).
 */
class HybridMathSolver(
    private val multiRestSolver: MultiAiRestSolver = MultiAiRestSolver(),
) : MathSolverEngine {

    private fun buildOrderedKeyChain(settings: AppSettings): List<PairedAiProvider> {
        val active = settings.activePairedProvider() ?: return emptyList()
        if (!settings.autoFailoverEnabled || settings.pairedProviders.size <= 1) {
            return listOf(active)
        }
        val others = settings.pairedProviders
            .filter { it.id != active.id }
            .sortedWith(
                compareBy<PairedAiProvider>(
                    { multiRestSolver.isKeyInCooldown(it.id) },
                    { if (it.lastLatencyMs > 0L) it.lastLatencyMs else Long.MAX_VALUE },
                ),
            )
        // If active key itself is in full key cooldown (e.g. 401/402/billing), try healthy backups first
        return if (multiRestSolver.isKeyInCooldown(active.id)) {
            others + active
        } else {
            listOf(active) + others
        }
    }

    override suspend fun solve(
        bitmap: Bitmap,
        model: GeminiModelOption,
        settings: AppSettings,
        highAccuracy: Boolean,
    ): MathSolveResult {
        val keyChain = buildOrderedKeyChain(settings)
        if (keyChain.isEmpty()) {
            return MathSolveResult.Error(
                "Pair an AI API key in Settings (Gemini, OpenAI, Claude, Groq…)",
            )
        }

        var firstError: MathSolveResult.Error? = null
        for ((idx, keyEntry) in keyChain.withIndex()) {
            val badge = keyEntry.shortBadge(settings.pairedProviders)
            val res = multiRestSolver.solveWithProvider(bitmap, keyEntry, highAccuracy, badge)
            if (res !is MathSolveResult.Error) return res
            if (firstError == null) firstError = res
            if (idx < keyChain.lastIndex) {
                Log.w(TAG, "$badge exhausted/failed (${res.message}); failing over to next paired key")
            }
        }
        return firstError ?: MathSolveResult.Error("All paired AI keys failed")
    }

    override suspend fun transcribeHandwriting(
        bitmap: Bitmap,
        settings: AppSettings,
    ): HandwritingOcrResult {
        val keyChain = buildOrderedKeyChain(settings)
        if (keyChain.isEmpty()) {
            return HandwritingOcrResult.Error(
                "Pair an AI API key in Settings to convert doodles to calligraphy",
            )
        }

        var firstError: HandwritingOcrResult.Error? = null
        for ((idx, keyEntry) in keyChain.withIndex()) {
            val badge = keyEntry.shortBadge(settings.pairedProviders)
            val res = multiRestSolver.transcribeWithProvider(bitmap, keyEntry, badge)
            if (res !is HandwritingOcrResult.Error) return res
            if (firstError == null) firstError = res
            if (idx < keyChain.lastIndex) {
                Log.w(TAG, "$badge OCR failed; failing over to next paired key")
            }
        }
        return firstError ?: HandwritingOcrResult.Error("All paired AI keys failed")
    }

    override suspend fun extractGraphEquations(
        bitmap: Bitmap,
        settings: AppSettings,
    ): GraphEquationsOcrResult {
        val keyChain = buildOrderedKeyChain(settings)
        if (keyChain.isEmpty()) {
            return GraphEquationsOcrResult.Error(
                "Pair an AI API key in Settings to plot handwritten equations automatically",
            )
        }

        var firstError: GraphEquationsOcrResult.Error? = null
        for ((idx, keyEntry) in keyChain.withIndex()) {
            val badge = keyEntry.shortBadge(settings.pairedProviders)
            val res = multiRestSolver.extractGraphEquationsWithProvider(bitmap, keyEntry, badge)
            if (res !is GraphEquationsOcrResult.Error) return res
            if (firstError == null) firstError = res
            if (idx < keyChain.lastIndex) {
                Log.w(TAG, "$badge Graph OCR failed; failing over to next paired key")
            }
        }
        return firstError ?: GraphEquationsOcrResult.Error("All paired AI keys failed")
    }

    override suspend fun autoDetectAndPairKey(
        apiKey: String,
        preferredProvider: AiProviderType?,
    ): AutoPairResult {
        return multiRestSolver.autoDetectAndPairKey(apiKey, preferredProvider)
    }

    override suspend fun discoverResponsiveModels(
        provider: AiProviderType,
        apiKey: String,
    ): ModelScanResult {
        return multiRestSolver.discoverResponsiveModels(provider, apiKey)
    }

    override fun resetNetworkConnections() {
        multiRestSolver.resetConnectionPool()
    }
}
