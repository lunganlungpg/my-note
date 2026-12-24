package com.example.model

enum class ThemeMode(val label: String) {
    SYSTEM("Same as device"),
    LIGHT("Light"),
    DARK("Dark"),
}

/** The last colour and size used with each tool, so the app opens the way it was left. Sizes are page units. */
data class PenPreferences(
    val penColor: Int = 0xFF1E293B.toInt(),
    val penWidth: Float = 6f,
    val calligraphyColor: Int = 0xFF1E293B.toInt(),
    val calligraphyWidth: Float = 12f,
    val highlighterColor: Int = 0x66FDE047,
    val highlighterWidth: Float = 30f,
    val eraserMode: EraserMode = EraserMode.PARTIAL,
    val eraserSizeDp: Float = 14f,
    /** Colours the user mixed, newest first. */
    val customColors: List<Int> = emptyList(),
)

data class AppSettings(
    // AI
    val activeProviderId: String = NO_PAIRED_PROVIDER_ID,
    val pairedProviders: List<PairedAiProvider> = emptyList(),
    val autoFailoverEnabled: Boolean = true,
    /** Never move to a model or key that can cost money unless the user picked it. */
    val freeModelsOnly: Boolean = true,
    /** Start with the stronger model instead of the quick one. */
    val carefulAnswers: Boolean = false,

    // Writing
    val autoSolveEnabled: Boolean = true,
    val debounceMs: Long = 450L,
    /** Words written with the calligraphy pen are turned into the chosen handwriting font. */
    val autoCalligraphyEnabled: Boolean = true,
    val activeCalligraphyFontId: String = BuiltinCalligraphyFont.GREAT_VIBES.id,
    val useCalligraphyFontForMath: Boolean = false,
    /** Font for typed text. */
    val textFontId: String = BuiltinCalligraphyFont.CAVEAT.id,
    /** Fingers scroll the page and only the pen writes. Switched on by itself the first time a pen is used. */
    val stylusOnlyMode: Boolean = false,
    val stylusSeen: Boolean = false,
    val pressureEnabled: Boolean = true,
    val holdToSnapShapes: Boolean = true,
    val pen: PenPreferences = PenPreferences(),

    // Screen
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val darkPaper: Boolean = true,
    val defaultPaperStyle: PaperStyle = PaperStyle.GRID,
    val hideSystemBars: Boolean = true,
    val fadeToolsWhileWriting: Boolean = true,
    val toolbarOnRight: Boolean = false,

    // Maths
    val angleInDegrees: Boolean = false,
) {
    fun activePairedProvider(): PairedAiProvider? =
        pairedProviders.firstOrNull { it.id == activeProviderId } ?: pairedProviders.firstOrNull()

    fun activeProviderDisplayLabel(): String = activePairedProvider()?.shortBadge(pairedProviders) ?: "No AI key"
}
