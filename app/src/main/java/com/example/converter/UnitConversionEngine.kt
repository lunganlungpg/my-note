package com.example.converter

import java.util.Locale
import kotlin.math.abs

enum class UnitCategory(val label: String) {
    LENGTH("Length"),
    MASS("Mass"),
    TEMPERATURE("Temp"),
    CURRENCY("Currency"),
}

data class UnitDefinition(
    val id: String,
    val symbol: String,
    val name: String,
    val category: UnitCategory,
    val factorToBase: Double = 1.0,
)

data class UnitEquivalentItem(
    val unit: UnitDefinition,
    val formattedValue: String,
)

/**
 * High-precision conversion engine for Length, Mass, Temperature (exact affine C/F/K),
 * and Currency (cross-rate via USD base with live + cached fallback rates).
 */
object UnitConversionEngine {

    val lengthUnits: List<UnitDefinition> = listOf(
        UnitDefinition("mm", "mm", "Millimeter", UnitCategory.LENGTH, 0.001),
        UnitDefinition("cm", "cm", "Centimeter", UnitCategory.LENGTH, 0.01),
        UnitDefinition("m", "m", "Meter", UnitCategory.LENGTH, 1.0),
        UnitDefinition("km", "km", "Kilometer", UnitCategory.LENGTH, 1000.0),
        UnitDefinition("in", "in", "Inch", UnitCategory.LENGTH, 0.0254),
        UnitDefinition("ft", "ft", "Foot", UnitCategory.LENGTH, 0.3048),
        UnitDefinition("yd", "yd", "Yard", UnitCategory.LENGTH, 0.9144),
        UnitDefinition("mi", "mi", "Mile", UnitCategory.LENGTH, 1609.344),
        UnitDefinition("nmi", "nmi", "Nautical Mile", UnitCategory.LENGTH, 1852.0),
        UnitDefinition("um", "μm", "Micrometer", UnitCategory.LENGTH, 1e-6),
    )

    val massUnits: List<UnitDefinition> = listOf(
        UnitDefinition("mg", "mg", "Milligram", UnitCategory.MASS, 1e-6),
        UnitDefinition("g", "g", "Gram", UnitCategory.MASS, 0.001),
        UnitDefinition("kg", "kg", "Kilogram", UnitCategory.MASS, 1.0),
        UnitDefinition("t", "t", "Metric Tonne", UnitCategory.MASS, 1000.0),
        UnitDefinition("oz", "oz", "Ounce", UnitCategory.MASS, 0.028349523125),
        UnitDefinition("lb", "lb", "Pound", UnitCategory.MASS, 0.45359237),
        UnitDefinition("st", "st", "Stone", UnitCategory.MASS, 6.35029318),
    )

    val temperatureUnits: List<UnitDefinition> = listOf(
        UnitDefinition("c", "°C", "Celsius", UnitCategory.TEMPERATURE),
        UnitDefinition("f", "°F", "Fahrenheit", UnitCategory.TEMPERATURE),
        UnitDefinition("k", "K", "Kelvin", UnitCategory.TEMPERATURE),
    )

    val currencyUnits: List<UnitDefinition> = listOf(
        UnitDefinition("USD", "$", "US Dollar", UnitCategory.CURRENCY),
        UnitDefinition("EUR", "€", "Euro", UnitCategory.CURRENCY),
        UnitDefinition("GBP", "£", "British Pound", UnitCategory.CURRENCY),
        UnitDefinition("INR", "₹", "Indian Rupee", UnitCategory.CURRENCY),
        UnitDefinition("JPY", "¥", "Japanese Yen", UnitCategory.CURRENCY),
        UnitDefinition("CAD", "C$", "Canadian Dollar", UnitCategory.CURRENCY),
        UnitDefinition("AUD", "A$", "Australian Dollar", UnitCategory.CURRENCY),
        UnitDefinition("CHF", "Fr", "Swiss Franc", UnitCategory.CURRENCY),
        UnitDefinition("CNY", "¥", "Chinese Yuan", UnitCategory.CURRENCY),
        UnitDefinition("SGD", "S$", "Singapore Dollar", UnitCategory.CURRENCY),
        UnitDefinition("KRW", "₩", "South Korean Won", UnitCategory.CURRENCY),
        UnitDefinition("AED", "د.إ", "UAE Dirham", UnitCategory.CURRENCY),
    )

    /** Baseline reference USD cross-rates used offline or before live refresh completes. */
    val DEFAULT_USD_RATES: Map<String, Double> = linkedMapOf(
        "USD" to 1.0,
        "EUR" to 0.925,
        "GBP" to 0.788,
        "INR" to 84.50,
        "JPY" to 151.20,
        "CAD" to 1.405,
        "AUD" to 1.545,
        "CHF" to 0.882,
        "CNY" to 7.25,
        "SGD" to 1.342,
        "KRW" to 1415.0,
        "AED" to 3.6725,
    )

    fun unitsFor(category: UnitCategory): List<UnitDefinition> = when (category) {
        UnitCategory.LENGTH -> lengthUnits
        UnitCategory.MASS -> massUnits
        UnitCategory.TEMPERATURE -> temperatureUnits
        UnitCategory.CURRENCY -> currencyUnits
    }

    fun defaultUnitPair(category: UnitCategory): Pair<String, String> = when (category) {
        UnitCategory.LENGTH -> "m" to "ft"
        UnitCategory.MASS -> "kg" to "lb"
        UnitCategory.TEMPERATURE -> "c" to "f"
        UnitCategory.CURRENCY -> "USD" to "EUR"
    }

    fun findUnit(category: UnitCategory, unitId: String): UnitDefinition {
        val list = unitsFor(category)
        return list.firstOrNull { it.id == unitId } ?: list.first()
    }

    fun convert(
        value: Double,
        fromUnitId: String,
        toUnitId: String,
        category: UnitCategory,
        usdRates: Map<String, Double> = DEFAULT_USD_RATES,
    ): Double? {
        if (!value.isFinite()) return null
        if (fromUnitId == toUnitId) return value

        return when (category) {
            UnitCategory.LENGTH, UnitCategory.MASS -> {
                val units = unitsFor(category)
                val from = units.firstOrNull { it.id == fromUnitId } ?: return null
                val to = units.firstOrNull { it.id == toUnitId } ?: return null
                val baseVal = value * from.factorToBase
                val out = baseVal / to.factorToBase
                if (out.isFinite()) out else null
            }

            UnitCategory.TEMPERATURE -> {
                val celsius = when (fromUnitId) {
                    "c" -> value
                    "f" -> (value - 32.0) * 5.0 / 9.0
                    "k" -> value - 273.15
                    else -> return null
                }
                val result = when (toUnitId) {
                    "c" -> celsius
                    "f" -> celsius * 9.0 / 5.0 + 32.0
                    "k" -> celsius + 273.15
                    else -> return null
                }
                if (result.isFinite()) result else null
            }

            UnitCategory.CURRENCY -> {
                val fromRate = usdRates[fromUnitId] ?: DEFAULT_USD_RATES[fromUnitId] ?: return null
                val toRate = usdRates[toUnitId] ?: DEFAULT_USD_RATES[toUnitId] ?: return null
                if (fromRate <= 0.0 || toRate <= 0.0) return null
                val usdAmount = value / fromRate
                val out = usdAmount * toRate
                if (out.isFinite()) out else null
            }
        }
    }

    fun computeAllEquivalents(
        value: Double,
        fromUnitId: String,
        category: UnitCategory,
        usdRates: Map<String, Double> = DEFAULT_USD_RATES,
    ): List<UnitEquivalentItem> {
        if (!value.isFinite()) return emptyList()
        return unitsFor(category)
            .filter { it.id != fromUnitId }
            .mapNotNull { target ->
                val converted = convert(value, fromUnitId, target.id, category, usdRates) ?: return@mapNotNull null
                UnitEquivalentItem(
                    unit = target,
                    formattedValue = formatValue(converted, category, target.id),
                )
            }
    }

    fun parseNumericInput(text: String): Double? {
        val cleaned = text.trim().replace(",", "")
        if (cleaned.isEmpty() || cleaned == "-" || cleaned == "." || cleaned == "-.") return null
        return cleaned.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun formatValue(value: Double, category: UnitCategory, unitId: String = ""): String {
        if (!value.isFinite()) return "—"
        val clean = if (abs(value) < 1e-11) 0.0 else value
        if (clean == 0.0) return "0"

        if (category == UnitCategory.CURRENCY) {
            val zeroDecimalCurrencies = setOf("JPY", "KRW")
            val decimals = when {
                unitId in zeroDecimalCurrencies && abs(clean) >= 1.0 -> 0
                abs(clean) < 0.05 -> 4
                else -> 2
            }
            val raw = String.format(Locale.US, "%.${decimals}f", clean)
            return if (decimals > 2) raw.trimEnd('0').trimEnd('.') else raw
        }

        val absVal = abs(clean)
        return when {
            absVal >= 1_000_000.0 || (absVal > 0.0 && absVal < 1e-4) -> {
                String.format(Locale.US, "%.4e", clean)
            }
            absVal >= 100.0 -> {
                trimTrailingZeros(String.format(Locale.US, "%.4f", clean))
            }
            absVal >= 1.0 -> {
                trimTrailingZeros(String.format(Locale.US, "%.5f", clean))
            }
            else -> {
                trimTrailingZeros(String.format(Locale.US, "%.6f", clean))
            }
        }
    }

    private fun trimTrailingZeros(formatted: String): String {
        if (!formatted.contains('.')) return formatted
        val trimmed = formatted.trimEnd('0').trimEnd('.')
        return if (trimmed == "-0") "0" else trimmed
    }
}
