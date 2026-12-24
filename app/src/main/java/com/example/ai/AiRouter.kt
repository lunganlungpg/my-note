package com.example.ai

import android.os.SystemClock
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.FreeModelCatalog
import com.example.model.PairedAiProvider
import java.util.concurrent.ConcurrentHashMap

data class AiRoute(val key: PairedAiProvider, val modelId: String) {
    val id: String get() = "${key.id}|$modelId"
}

/**
 * Decides which key and model to try, and in which order. Models that just failed rest for a while,
 * and nothing that can cost money is used unless the user picked it.
 */
class AiRouter(private val clock: () -> Long = SystemClock::elapsedRealtime) {
    private val restingUntil = ConcurrentHashMap<String, Long>()

    fun routes(settings: AppSettings, effort: AiEffort): List<AiRoute> {
        val active = settings.activePairedProvider() ?: return emptyList()
        val backups = if (settings.autoFailoverEnabled) {
            settings.pairedProviders.filter { it.id != active.id && (it.provider.hasFreeTier || !settings.freeModelsOnly) }
                .sortedBy { if (it.lastLatencyMs > 0) it.lastLatencyMs else Long.MAX_VALUE }
        } else {
            emptyList()
        }
        val all = (listOf(active) + backups).flatMap { key -> models(key, settings, effort).map { AiRoute(key, it) } }
        val (ready, resting) = all.partition { !isResting(it) }
        return (ready + resting.take(1)).take(MAX_ATTEMPTS)
    }

    private fun models(key: PairedAiProvider, settings: AppSettings, effort: AiEffort): List<String> {
        val chosen = key.effectiveSelectedModels()
        val automatic = if (effort == AiEffort.ACCURATE) {
            listOf(key.accuracyModelId, key.fastModelId)
        } else {
            listOf(key.fastModelId, key.accuracyModelId)
        }
        val first = when {
            chosen.isEmpty() -> automatic
            effort == AiEffort.ACCURATE -> chosen.sortedByDescending { it == key.accuracyModelId }
            else -> chosen
        }
        if (!settings.autoFailoverEnabled) return first.filter { it.isNotBlank() }.distinct()
        // The built-in names at the end keep a key working after a provider retires everything it was paired with
        val spare = automatic + key.availableModels + FreeModelCatalog.freeModelsForProvider(key.provider) +
            listOf(key.provider.defaultFastModel, key.provider.defaultAccuracyModel)
        return (first + spare).filter { it.isNotBlank() }.distinct().filter { model ->
            model in chosen || !settings.freeModelsOnly || !key.provider.hasFreeTier || FreeModelCatalog.isFreeModel(key.provider, model)
        }
    }

    private fun isResting(route: AiRoute): Boolean {
        val now = clock()
        return (restingUntil[route.key.id] ?: 0L) > now || (restingUntil[route.id] ?: 0L) > now
    }

    fun reportFailure(route: AiRoute, reason: AiFailure) {
        val now = clock()
        when (reason) {
            AiFailure.BAD_KEY, AiFailure.NO_CREDIT -> restingUntil[route.key.id] = now + 180_000L
            AiFailure.MODEL_UNAVAILABLE -> restingUntil[route.id] = now + 600_000L
            AiFailure.RATE_LIMIT -> restingUntil[route.id] = now + 60_000L
            AiFailure.BAD_REQUEST -> restingUntil[route.id] = now + 120_000L
            AiFailure.SERVER_BUSY, AiFailure.TIMEOUT -> restingUntil[route.id] = now + 20_000L
            AiFailure.EMPTY, AiFailure.NETWORK, AiFailure.OFFLINE -> Unit
        }
    }

    fun reportSuccess(route: AiRoute) {
        restingUntil.remove(route.id)
        restingUntil.remove(route.key.id)
    }

    companion object {
        private const val MAX_ATTEMPTS = 5

        const val NO_KEY = "Add an AI key in Settings to read handwriting. Gemini and Groq have free ones."

        fun badge(route: AiRoute, settings: AppSettings): String =
            "${route.key.shortBadge(settings.pairedProviders)} · ${FreeModelCatalog.friendlyModelName(route.modelId)}"

        /** Drops the provider's own name when the badge already shows it. */
        fun shortBadge(provider: AiProviderType, badge: String): String =
            badge.replace("${provider.badgeShort} · ${provider.badgeShort} ", "${provider.badgeShort} · ")
    }
}
