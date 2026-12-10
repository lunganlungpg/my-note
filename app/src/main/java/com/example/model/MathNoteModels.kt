package com.example.model

import android.graphics.PointF
import android.graphics.RectF

data class Point(
    val x: Float,
    val y: Float,
    val timestamp: Long,
)

data class Stroke(
    val id: String,
    val points: List<Point>,
    val color: Int,
    val width: Float,
    val bounds: RectF,
    val isSolvedInk: Boolean = false,
    val isHighlighter: Boolean = false,
    val isCalligraphy: Boolean = false,
) {
    fun translated(dx: Float, dy: Float): Stroke {
        val movedPoints = points.map { Point(it.x + dx, it.y + dy, it.timestamp) }
        val movedBounds = RectF(
            bounds.left + dx,
            bounds.top + dy,
            bounds.right + dx,
            bounds.bottom + dy,
        )
        return copy(points = movedPoints, bounds = movedBounds)
    }
}

enum class SolveState {
    IDLE,
    DETECTED,
    DEBOUNCING,
    SOLVING,
    PREVIEW,
    ACCEPTED,
    ERROR,
}

data class MathRegion(
    val id: String,
    val equalsStrokeIds: Pair<String, String>,
    val anchorPoint: PointF,
    val lineHeight: Float,
    val state: SolveState,
    val answerText: String? = null,
    val isMatrix: Boolean = false,
    val matrixRows: List<List<String>> = emptyList(),
    val strokeHash: String = "",
    val clusteredStrokeIds: Set<String> = emptySet(),
    val errorMessage: String? = null,
    val hasRightHandSide: Boolean = false,
    val solveLatencyMs: Long? = null,
    val solvedByProvider: String? = null,
) {
    fun translated(dx: Float, dy: Float): MathRegion = copy(
        anchorPoint = PointF(anchorPoint.x + dx, anchorPoint.y + dy),
    )

    fun formattedAnswerText(): String {
        val raw = answerText.orEmpty().trim()
        if (raw.isEmpty()) return ""
        return if (hasRightHandSide && !raw.startsWith("⇒") && !raw.startsWith("→")) {
            "⇒ $raw"
        } else {
            raw
        }
    }

    fun estimatedAnswerBounds(): RectF {
        val safeLine = lineHeight.coerceIn(32f, 120f)
        return if (isMatrix && matrixRows.isNotEmpty()) {
            val cols = matrixRows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
            val rows = matrixRows.size.coerceAtLeast(1)
            val maxChars = matrixRows.flatten().maxOfOrNull { it.length }?.coerceAtLeast(1) ?: 1
            val cellW = (safeLine * 0.55f * maxChars.coerceAtMost(6)).coerceAtLeast(safeLine * 0.7f)
            val cellH = safeLine * 0.72f
            val totalW = cols * cellW + safeLine * 0.9f
            val totalH = rows * cellH + safeLine * 0.35f
            RectF(
                anchorPoint.x,
                anchorPoint.y - totalH / 2f,
                anchorPoint.x + totalW,
                anchorPoint.y + totalH / 2f,
            )
        } else {
            val display = formattedAnswerText()
            val textLen = display.length.coerceAtLeast(2)
            val width = (textLen * safeLine * 0.48f + safeLine * 0.45f).coerceAtLeast(safeLine * 1.2f)
            val halfH = safeLine * 0.58f
            RectF(
                anchorPoint.x,
                anchorPoint.y - halfH,
                anchorPoint.x + width,
                anchorPoint.y + halfH,
            )
        }
    }

    fun retryBadgeCenter(): PointF {
        val box = estimatedAnswerBounds()
        val badgeOffset = (lineHeight * 0.42f).coerceIn(20f, 36f)
        return when (state) {
            SolveState.SOLVING, SolveState.ERROR -> PointF(anchorPoint.x + badgeOffset, anchorPoint.y)
            else -> PointF(box.right + badgeOffset, anchorPoint.y)
        }
    }
}

/**
 * A handwritten doodle converted in real time into stylized Calligraphy or Custom Handwriting.
 */
data class CalligraphyItem(
    val id: String,
    val text: String,
    val anchorPoint: PointF, // Left-center anchor
    val fontSizePx: Float,
    val colorArgb: Int,
    val fontId: String, // "builtin:<style>", "drawn:<fontId>", or "ttf:<fontId>"
    val bounds: RectF,
) {
    fun translated(dx: Float, dy: Float): CalligraphyItem = copy(
        anchorPoint = PointF(anchorPoint.x + dx, anchorPoint.y + dy),
        bounds = RectF(bounds.left + dx, bounds.top + dy, bounds.right + dx, bounds.bottom + dy),
    )

    fun estimatedBounds(): RectF {
        if (bounds.width() > 8f && bounds.height() > 8f) return bounds
        val safeSize = fontSizePx.coerceIn(28f, 160f)
        val estW = (text.length.coerceAtLeast(1) * safeSize * 0.54f).coerceAtLeast(safeSize)
        val halfH = safeSize * 0.62f
        return RectF(
            anchorPoint.x,
            anchorPoint.y - halfH,
            anchorPoint.x + estW,
            anchorPoint.y + halfH,
        )
    }
}

enum class BuiltinCalligraphyFont(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val sample: String,
) {
    GREAT_VIBES("builtin:great_vibes", "Great Vibes", "Copperplate", "Elegant Script"),
    DANCING_SCRIPT("builtin:dancing_script", "Dancing Script", "Modern Brush", "Flowing Ink"),
    ALEX_BRUSH("builtin:alex_brush", "Alex Brush", "Swash Flourish", "Classic Quill"),
    SACRAMENTO("builtin:sacramento", "Sacramento", "Monoline", "Clean Cursive"),
    UNIFRAKTUR("builtin:unifraktur", "Blackletter", "Gothic Nib", "Old Calligraphy"),
    KALAM("builtin:kalam", "Kalam", "Fountain Pen", "Neat Journal"),
    CAVEAT("builtin:caveat", "Caveat", "Natural Hand", "Quick Notes"),
    ;

    companion object {
        fun fromId(id: String): BuiltinCalligraphyFont? = entries.firstOrNull { it.id == id }
    }
}

/**
 * User-created personal handwriting font (either drawn stroke-by-stroke in Font Studio
 * or imported from a .ttf/.otf font file).
 */
data class CustomHandwritingFont(
    val id: String,
    val name: String,
    val isImportedTtf: Boolean = false,
    val ttfFilePath: String? = null,
    // Map of single-character string (e.g. "A", "a", "5") to normalized [0..1] vector strokes
    val glyphs: Map<String, List<List<PointF>>> = emptyMap(),
    val strokeWeightScale: Float = 1.0f,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val fontId: String
        get() = if (isImportedTtf) "ttf:$id" else "drawn:$id"
}

enum class PaperStyle(val label: String) {
    GRID("Grid"),
    DOTTED("Dot Grid"),
    RULED("Ruled"),
    BLANK("Blank"),
}

enum class DrawingTool {
    PEN,
    CALLIGRAPHY,
    HIGHLIGHTER,
    ERASER,
    LASSO,
}

enum class EraserMode(val label: String) {
    STROKE("Whole Stroke"),
    PARTIAL("Precision"),
}

enum class ConnectionMode {
    CUSTOM_API_KEY,
}

enum class GeminiModelOption(val modelId: String, val displayName: String) {
    FLASH_LITE("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite"),
    HYDROGEN("gemini-4-hydrogen", "Gemini 4 Hydrogen"),
}

enum class AiProviderType(
    val displayName: String,
    val badgeShort: String,
    val keyHint: String,
    val defaultFastModel: String,
    val defaultAccuracyModel: String,
    val apiKeyPortalUrl: String,
) {
    GOOGLE_GEMINI(
        displayName = "Google Gemini API",
        badgeShort = "Gemini",
        keyHint = "AIza...",
        defaultFastModel = "gemini-3.5-flash-lite",
        defaultAccuracyModel = "gemini-4-hydrogen",
        apiKeyPortalUrl = "https://aistudio.google.com/apikey",
    ),
    OPENAI(
        displayName = "OpenAI",
        badgeShort = "OpenAI",
        keyHint = "sk-... / sk-proj-...",
        defaultFastModel = "gpt-4o-mini",
        defaultAccuracyModel = "gpt-4o",
        apiKeyPortalUrl = "https://platform.openai.com/api-keys",
    ),
    ANTHROPIC(
        displayName = "Anthropic Claude",
        badgeShort = "Claude",
        keyHint = "sk-ant-...",
        defaultFastModel = "claude-3-5-haiku-latest",
        defaultAccuracyModel = "claude-3-5-sonnet-latest",
        apiKeyPortalUrl = "https://console.anthropic.com/settings/keys",
    ),
    GROQ(
        displayName = "Groq Ultra-Fast",
        badgeShort = "Groq",
        keyHint = "gsk_...",
        defaultFastModel = "meta-llama/llama-4-scout-17b-16e-instruct",
        defaultAccuracyModel = "meta-llama/llama-4-maverick-17b-128e-instruct",
        apiKeyPortalUrl = "https://console.groq.com/keys",
    ),
    OPENROUTER(
        displayName = "OpenRouter",
        badgeShort = "OpenRouter",
        keyHint = "sk-or-...",
        defaultFastModel = "google/gemini-2.5-flash",
        defaultAccuracyModel = "openai/gpt-4o",
        apiKeyPortalUrl = "https://openrouter.ai/keys",
    ),
    XAI(
        displayName = "xAI Grok",
        badgeShort = "Grok",
        keyHint = "xai-...",
        defaultFastModel = "grok-2-vision-1212",
        defaultAccuracyModel = "grok-2-vision-1212",
        apiKeyPortalUrl = "https://console.x.ai/",
    ),
}

object FreeModelCatalog {
    val geminiFreeModels: List<String> = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite",
        "gemini-4-hydrogen",
        "gemini-4-neon",
        "gemini-3.5-flash",
        "gemini-4-carbon",
        "gemini-3-flash-preview",
        "gemini-2.5-flash-lite",
    )

    val groqFreeModels: List<String> = listOf(
        "meta-llama/llama-4-scout-17b-16e-instruct",
        "meta-llama/llama-4-maverick-17b-128e-instruct",
        "llama-3.3-70b-versatile",
        "qwen/qwen3-32b",
        "llama-3.1-8b-instant",
    )

    val openRouterFreeModels: List<String> = listOf(
        "google/gemini-2.5-flash-lite:free",
        "meta-llama/llama-4-scout:free",
        "meta-llama/llama-3.3-70b-instruct:free",
        "deepseek/deepseek-r1:free",
        "qwen/qwen3-32b:free",
        "mistralai/mistral-small-3.1-24b-instruct:free",
        "google/gemma-3-27b-it:free",
    )

    fun freeModelsForProvider(provider: AiProviderType): List<String> = when (provider) {
        AiProviderType.GOOGLE_GEMINI -> geminiFreeModels
        AiProviderType.GROQ -> groqFreeModels
        AiProviderType.OPENROUTER -> openRouterFreeModels
        AiProviderType.OPENAI, AiProviderType.ANTHROPIC, AiProviderType.XAI -> emptyList()
    }

    fun isFreeModel(provider: AiProviderType, modelId: String): Boolean {
        val m = modelId.lowercase().trim()
        if (m.isEmpty()) return false
        return when (provider) {
            AiProviderType.GOOGLE_GEMINI -> {
                !m.contains("deep-research") &&
                    !m.contains("nano-banana") &&
                    !m.contains("imagen") &&
                    !m.contains("veo") &&
                    !m.contains("ultra")
            }
            AiProviderType.GROQ -> true
            AiProviderType.OPENROUTER -> m.endsWith(":free") || m.contains(":free")
            AiProviderType.OPENAI, AiProviderType.ANTHROPIC, AiProviderType.XAI -> false
        }
    }

    fun friendlyModelName(modelId: String): String {
        val clean = modelId
            .removePrefix("models/")
            .removeSuffix(":free")
            .trim()
        return when (clean.lowercase()) {
            "gemini-3.5-flash-lite" -> "3.5 Flash-Lite"
            "gemini-3.1-flash-lite" -> "3.1 Flash-Lite"
            "gemini-3.5-flash" -> "3.5 Flash"
            "gemini-3-flash-preview" -> "3 Flash"
            "gemini-4-hydrogen" -> "4 Hydrogen"
            "gemini-4-neon" -> "4 Neon"
            "gemini-4-carbon" -> "4 Carbon"
            "gemini-2.5-flash-lite" -> "2.5 Flash-Lite"
            "gemini-2.5-flash" -> "2.5 Flash"
            "meta-llama/llama-4-scout-17b-16e-instruct", "meta-llama/llama-4-scout" -> "Llama 4 Scout"
            "meta-llama/llama-4-maverick-17b-128e-instruct", "meta-llama/llama-4-maverick" -> "Llama 4 Maverick"
            "llama-3.3-70b-versatile", "meta-llama/llama-3.3-70b-instruct" -> "Llama 3.3 70B"
            "llama-3.1-8b-instant" -> "Llama 3.1 8B"
            "qwen/qwen3-32b" -> "Qwen3 32B"
            "deepseek/deepseek-r1" -> "DeepSeek R1"
            "mistralai/mistral-small-3.1-24b-instruct" -> "Mistral Small 3.1"
            "google/gemma-3-27b-it" -> "Gemma 3 27B"
            "google/gemini-2.5-flash-lite" -> "Gemini 2.5 Lite"
            else -> clean
                .removePrefix("google/")
                .removePrefix("meta-llama/")
                .removePrefix("openai/")
                .removePrefix("anthropic/")
                .removePrefix("deepseek/")
                .removePrefix("mistralai/")
                .removePrefix("qwen/")
                .removePrefix("gemini-")
                .take(24)
        }
    }
}

data class PairedAiProvider(
    val id: String,
    val provider: AiProviderType,
    val apiKey: String,
    val label: String = "",
    val fastModelId: String = provider.defaultFastModel,
    val accuracyModelId: String = provider.defaultAccuracyModel,
    val availableModels: List<String> = emptyList(),
    val selectedModelId: String = "", // Legacy primary selection (synced with selectedModels.firstOrNull)
    val selectedModels: List<String> = emptyList(), // Empty = Auto (all responsive models); Non-empty = multi-model pool
    val lastLatencyMs: Long = 0L,
    val isVerified: Boolean = true,
    val pairedAt: Long = System.currentTimeMillis(),
) {
    fun maskedKey(): String {
        val clean = apiKey.trim()
        if (clean.length <= 10) return "••••••"
        return "${clean.take(6)}••••${clean.takeLast(4)}"
    }

    fun effectiveSelectedModels(): List<String> {
        val cleanList = selectedModels.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanList.isNotEmpty()) return cleanList
        val legacy = selectedModelId.trim()
        return if (legacy.isNotBlank()) listOf(legacy) else emptyList()
    }

    fun effectiveAllModels(): List<String> {
        val freeDefaults = FreeModelCatalog.freeModelsForProvider(provider)
        return (availableModels + listOf(fastModelId, accuracyModelId) + freeDefaults)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    fun effectiveFastModel(): String =
        effectiveSelectedModels().firstOrNull()
            ?: availableModels.firstOrNull()
            ?: fastModelId

    fun displayLabel(allProviders: List<PairedAiProvider>): String {
        if (label.isNotBlank()) return label
        val sameType = allProviders.filter { it.provider == provider }
        return if (sameType.size > 1) {
            val idx = sameType.indexOfFirst { it.id == id }.coerceAtLeast(0) + 1
            "${provider.displayName} #$idx"
        } else {
            provider.displayName
        }
    }

    fun shortBadge(allProviders: List<PairedAiProvider>): String {
        val sameType = allProviders.filter { it.provider == provider }
        return if (sameType.size > 1) {
            val idx = sameType.indexOfFirst { it.id == id }.coerceAtLeast(0) + 1
            "${provider.badgeShort} #$idx"
        } else {
            provider.badgeShort
        }
    }
}

const val NO_PAIRED_PROVIDER_ID = ""

data class AppSettings(
    val connectionMode: ConnectionMode = ConnectionMode.CUSTOM_API_KEY,
    val customApiKey: String = "",
    val activeProviderId: String = NO_PAIRED_PROVIDER_ID,
    val pairedProviders: List<PairedAiProvider> = emptyList(),
    val autoFailoverEnabled: Boolean = true,
    val turboLatencyMode: Boolean = true,
    val defaultModel: GeminiModelOption = GeminiModelOption.FLASH_LITE,
    val autoSolveEnabled: Boolean = true,
    val debounceMs: Long = 450L,
    val defaultPaperStyle: PaperStyle = PaperStyle.GRID,
    val activeCalligraphyFontId: String = BuiltinCalligraphyFont.GREAT_VIBES.id,
    val autoCalligraphyEnabled: Boolean = true,
    val useCalligraphyFontForMath: Boolean = false,
    val stylusOnlyMode: Boolean = false,
    val holdToSnapShapes: Boolean = true,
) {
    fun activePairedProvider(): PairedAiProvider? {
        if (pairedProviders.isEmpty()) return null
        return pairedProviders.firstOrNull { it.id == activeProviderId }
            ?: pairedProviders.firstOrNull()
    }

    fun activeProviderDisplayLabel(): String {
        val active = activePairedProvider() ?: return "No AI Paired"
        return active.shortBadge(pairedProviders)
    }
}

data class NotePageData(
    val id: String,
    val noteId: String,
    val pageIndex: Int,
    val strokes: List<Stroke> = emptyList(),
    val mathRegions: List<MathRegion> = emptyList(),
    val calligraphyItems: List<CalligraphyItem> = emptyList(),
)

data class NoteDocument(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val paperStyle: PaperStyle,
    val pages: List<NotePageData>,
    val dailyDateKey: String? = null,
)

data class NoteLibraryCardData(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val paperStyle: PaperStyle,
    val pageCount: Int,
    val previewStrokes: List<Stroke>,
    val previewRegions: List<MathRegion>,
    val previewCalligraphy: List<CalligraphyItem> = emptyList(),
    val dailyDateKey: String? = null,
)

fun computeBounds(points: List<Point>): RectF {
    if (points.isEmpty()) return RectF(0f, 0f, 0f, 0f)
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    for (p in points) {
        if (p.x < minX) minX = p.x
        if (p.y < minY) minY = p.y
        if (p.x > maxX) maxX = p.x
        if (p.y > maxY) maxY = p.y
    }
    return RectF(minX, minY, maxX, maxY)
}
