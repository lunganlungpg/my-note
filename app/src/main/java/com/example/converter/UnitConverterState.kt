package com.example.converter

data class UnitConverterUiState(
    val isOpen: Boolean = false,
    val category: UnitCategory = UnitCategory.LENGTH,
    val inputText: String = "1",
    val fromUnitId: String = "m",
    val toUnitId: String = "ft",
    val usdRates: Map<String, Double> = UnitConversionEngine.DEFAULT_USD_RATES,
    val isRefreshingRates: Boolean = false,
    val ratesAreLive: Boolean = false,
    val ratesStatusLabel: String = CurrencyRatesRepository.ROUGH_RATES,
    val ratesUpdatedAtMs: Long = 0L,
) {
    val parsedInput: Double?
        get() = UnitConversionEngine.parseNumericInput(inputText)

    val convertedValue: Double?
        get() = parsedInput?.let { v ->
            UnitConversionEngine.convert(
                value = v,
                fromUnitId = fromUnitId,
                toUnitId = toUnitId,
                category = category,
                usdRates = usdRates,
            )
        }

    val formattedResult: String
        get() = convertedValue?.let { v ->
            UnitConversionEngine.formatValue(v, category, toUnitId)
        } ?: "—"

    val fromUnit: UnitDefinition
        get() = UnitConversionEngine.findUnit(category, fromUnitId)

    val toUnit: UnitDefinition
        get() = UnitConversionEngine.findUnit(category, toUnitId)

    val quickEquivalents: List<UnitEquivalentItem>
        get() = parsedInput?.let { v ->
            UnitConversionEngine.computeAllEquivalents(
                value = v,
                fromUnitId = fromUnitId,
                category = category,
                usdRates = usdRates,
            )
        } ?: emptyList()

    fun summaryEquation(): String? {
        val v = parsedInput ?: return null
        if (convertedValue == null) return null
        val fromFormatted = UnitConversionEngine.formatValue(v, category, fromUnitId)
        val leftTag = if (category == UnitCategory.CURRENCY) fromUnit.id else fromUnit.symbol
        val rightTag = if (category == UnitCategory.CURRENCY) toUnit.id else toUnit.symbol
        return "$fromFormatted $leftTag = $formattedResult $rightTag"
    }
}
