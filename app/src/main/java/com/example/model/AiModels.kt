package com.example.model

/**
 * AI services the app can use. Model names are checked against each provider's own list when a key
 * is added, so these defaults only matter until the first successful check (last reviewed December 2026).
 */
enum class AiProviderType(
    val displayName: String,
    val badgeShort: String,
    val keyHint: String,
    val defaultFastModel: String,
    val defaultAccuracyModel: String,
    val apiKeyPortalUrl: String,
    val hasFreeTier: Boolean,
    val summary: String,
) {
    GOOGLE_GEMINI(
        displayName = "Google Gemini",
        badgeShort = "Gemini",
        keyHint = "AIza… or AQ.…",
        defaultFastModel = "gemini-3.5-flash-lite",
        defaultAccuracyModel = "gemini-4-hydrogen",
        apiKeyPortalUrl = "https://aistudio.google.com/apikey",
        hasFreeTier = true,
        summary = "Free tier. The easiest one to start with.",
    ),
    GROQ(
        displayName = "Groq",
        badgeShort = "Groq",
        keyHint = "gsk_…",
        defaultFastModel = "qwen/qwen3.8-27b",
        defaultAccuracyModel = "qwen/qwen3.8-27b",
        apiKeyPortalUrl = "https://console.groq.com/keys",
        hasFreeTier = true,
        summary = "Free tier. Very quick answers.",
    ),
    OPENROUTER(
        displayName = "OpenRouter",
        badgeShort = "OpenRouter",
        keyHint = "sk-or-…",
        defaultFastModel = "google/gemma-4-26b-a4b-it:free",
        defaultAccuracyModel = "google/gemma-4-31b-it:free",
        apiKeyPortalUrl = "https://openrouter.ai/keys",
        hasFreeTier = true,
        summary = "Many models behind one key, some of them free.",
    ),
    OPENAI(
        displayName = "OpenAI",
        badgeShort = "OpenAI",
        keyHint = "sk-…",
        defaultFastModel = "gpt-6-luna",
        defaultAccuracyModel = "gpt-6.1-terra",
        apiKeyPortalUrl = "https://platform.openai.com/api-keys",
        hasFreeTier = false,
        summary = "Paid. You are billed by OpenAI for what you use.",
    ),
    ANTHROPIC(
        displayName = "Anthropic Claude",
        badgeShort = "Claude",
        keyHint = "sk-ant-…",
        defaultFastModel = "claude-haiku-5-5",
        defaultAccuracyModel = "claude-sonnet-5-6",
        apiKeyPortalUrl = "https://console.anthropic.com/settings/keys",
        hasFreeTier = false,
        summary = "Paid. You are billed by Anthropic for what you use.",
    ),
    XAI(
        displayName = "xAI Grok",
        badgeShort = "Grok",
        keyHint = "xai-…",
        defaultFastModel = "grok-4.3",
        defaultAccuracyModel = "grok-4.7",
        apiKeyPortalUrl = "https://console.x.ai/",
        hasFreeTier = false,
        summary = "Paid. You are billed by xAI for what you use.",
    ),
}

object FreeModelCatalog {
    /** Gemini models Google lists with a free tier. Neon, Carbon and Argon are paid only. */
    val geminiFreeModels: List<String> = listOf("gemini-3.5-flash-lite", "gemini-4-hydrogen", "gemini-helium")

    /** The model on Groq that can read images. */
    val groqFreeModels: List<String> = listOf("qwen/qwen3.8-27b")

    val openRouterFreeModels: List<String> = listOf(
        "google/gemma-4-26b-a4b-it:free",
        "google/gemma-4-31b-it:free",
        "nvidia/nemotron-3.5-super-vl:free",
        "openrouter/free",
    )

    fun freeModelsForProvider(provider: AiProviderType): List<String> = when (provider) {
        AiProviderType.GOOGLE_GEMINI -> geminiFreeModels
        AiProviderType.GROQ -> groqFreeModels
        AiProviderType.OPENROUTER -> openRouterFreeModels
        AiProviderType.OPENAI, AiProviderType.ANTHROPIC, AiProviderType.XAI -> emptyList()
    }

    /** True only when the provider is known to serve this model without charge. */
    fun isFreeModel(provider: AiProviderType, modelId: String): Boolean {
        val m = modelId.lowercase().trim()
        return when (provider) {
            AiProviderType.GOOGLE_GEMINI -> m in geminiFreeModels || (m.contains("flash-lite") && !m.contains("image"))
            AiProviderType.GROQ -> m.isNotEmpty()
            AiProviderType.OPENROUTER -> m.endsWith(":free") || m == "openrouter/free"
            AiProviderType.OPENAI, AiProviderType.ANTHROPIC, AiProviderType.XAI -> false
        }
    }

    /** "google/gemma-4-31b-it:free" -> "Gemma 4 31B" */
    fun friendlyModelName(modelId: String): String {
        val name = modelId.removePrefix("models/").substringAfterLast('/').substringBefore(':')
        if (modelId == "openrouter/free") return "Any free model"
        val dropped = setOf("it", "instruct", "preview", "latest")
        return name.split('-')
            .filterNot { it in dropped || it.matches(Regex("\\d{8}|\\d{4}")) }
            .joinToString(" ") { part ->
                when {
                    part.equals("gpt", ignoreCase = true) -> "GPT"
                    part.equals("vl", ignoreCase = true) -> "VL"
                    part.matches(Regex("a?\\d+b")) -> part.uppercase()
                    else -> part.replaceFirstChar { it.uppercase() }
                }
            }
            .replace(Regex("(\\d) (\\d)(?!\\d*B)"), "$1.$2")
            .ifBlank { modelId }
            .take(28)
    }
}

data class PairedAiProvider(
    val id: String,
    val provider: AiProviderType,
    val apiKey: String,
    val label: String = "",
    val fastModelId: String = provider.defaultFastModel,
    val accuracyModelId: String = provider.defaultAccuracyModel,
    /** Models that answered a test question on this key, quickest first. */
    val availableModels: List<String> = emptyList(),
    /** The user's own choice, in order. Empty means the app picks. */
    val selectedModels: List<String> = emptyList(),
    val lastLatencyMs: Long = 0L,
    val isVerified: Boolean = true,
    val pairedAt: Long = System.currentTimeMillis(),
    val modelsCheckedAt: Long = 0L,
) {
    fun maskedKey(): String {
        val clean = apiKey.trim()
        return if (clean.length <= 12) "••••••" else "${clean.take(5)}••••${clean.takeLast(4)}"
    }

    fun effectiveSelectedModels(): List<String> = selectedModels.map { it.trim() }.filter { it.isNotBlank() }.distinct()

    /** Everything worth offering in the model list. */
    fun effectiveAllModels(): List<String> =
        (effectiveSelectedModels() + availableModels.ifEmpty { listOf(fastModelId, accuracyModelId) })
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

    fun effectiveFastModel(): String = effectiveSelectedModels().firstOrNull() ?: fastModelId

    private fun numbered(name: String, all: List<PairedAiProvider>): String {
        val sameType = all.filter { it.provider == provider }
        return if (sameType.size > 1) "$name #${sameType.indexOfFirst { it.id == id }.coerceAtLeast(0) + 1}" else name
    }

    fun displayLabel(allProviders: List<PairedAiProvider>): String =
        label.ifBlank { numbered(provider.displayName, allProviders) }

    fun shortBadge(allProviders: List<PairedAiProvider>): String = numbered(provider.badgeShort, allProviders)
}

const val NO_PAIRED_PROVIDER_ID = ""
