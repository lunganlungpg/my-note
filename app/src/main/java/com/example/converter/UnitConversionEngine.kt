package com.example.converter

import com.example.maths.Numbers
import java.util.Locale
import kotlin.math.abs

enum class UnitCategory(val label: String) {
    LENGTH("Length"),
    MASS("Mass"),
    TEMPERATURE("Temperature"),
    AREA("Area"),
    VOLUME("Volume"),
    SPEED("Speed"),
    TIME("Time"),
    ANGLE("Angle"),
    ENERGY("Energy"),
    PRESSURE("Pressure"),
    DATA("Data"),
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

/** Converts between units. Every factor is relative to one base unit per category; temperature and money are special. */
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
        UnitDefinition("ug", "μg", "Microgram", UnitCategory.MASS, 1e-9),
    )

    val temperatureUnits: List<UnitDefinition> = listOf(
        UnitDefinition("c", "°C", "Celsius", UnitCategory.TEMPERATURE),
        UnitDefinition("f", "°F", "Fahrenheit", UnitCategory.TEMPERATURE),
        UnitDefinition("k", "K", "Kelvin", UnitCategory.TEMPERATURE),
    )

    private fun units(category: UnitCategory, vararg rows: Pair<Triple<String, String, String>, Double>) =
        rows.map { (names, factor) -> UnitDefinition(names.first, names.second, names.third, category, factor) }

    private val areaUnits = units(
        UnitCategory.AREA,
        Triple("m2", "m²", "Square metre") to 1.0, Triple("cm2", "cm²", "Square centimetre") to 1e-4,
        Triple("mm2", "mm²", "Square millimetre") to 1e-6, Triple("km2", "km²", "Square kilometre") to 1e6,
        Triple("ha", "ha", "Hectare") to 1e4, Triple("acre", "ac", "Acre") to 4046.8564224,
        Triple("ft2", "ft²", "Square foot") to 0.09290304, Triple("in2", "in²", "Square inch") to 0.00064516,
        Triple("yd2", "yd²", "Square yard") to 0.83612736, Triple("mi2", "mi²", "Square mile") to 2589988.110336,
    )
    private val volumeUnits = units(
        UnitCategory.VOLUME,
        Triple("l", "L", "Litre") to 1.0, Triple("ml", "mL", "Millilitre") to 1e-3, Triple("m3", "m³", "Cubic metre") to 1e3,
        Triple("cm3", "cm³", "Cubic centimetre") to 1e-3, Triple("ft3", "ft³", "Cubic foot") to 28.316846592,
        Triple("in3", "in³", "Cubic inch") to 0.016387064, Triple("gal", "gal", "Gallon (US)") to 3.785411784,
        Triple("galuk", "gal UK", "Gallon (UK)") to 4.54609, Triple("pt", "pt", "Pint (US)") to 0.473176473,
        Triple("cup", "cup", "Cup (US)") to 0.2365882365, Triple("floz", "fl oz", "Fluid ounce (US)") to 0.0295735295625,
    )
    private val speedUnits = units(
        UnitCategory.SPEED,
        Triple("mps", "m/s", "Metre per second") to 1.0, Triple("kmh", "km/h", "Kilometre per hour") to 1.0 / 3.6,
        Triple("mph", "mph", "Mile per hour") to 0.44704, Triple("kn", "kn", "Knot") to 1852.0 / 3600.0,
        Triple("fps", "ft/s", "Foot per second") to 0.3048,
    )
    private val timeUnits = units(
        UnitCategory.TIME,
        Triple("s", "s", "Second") to 1.0, Triple("ms", "ms", "Millisecond") to 1e-3, Triple("min", "min", "Minute") to 60.0,
        Triple("h", "h", "Hour") to 3600.0, Triple("d", "d", "Day") to 86400.0, Triple("wk", "wk", "Week") to 604800.0,
        Triple("yr", "yr", "Year (365.25 days)") to 31557600.0,
    )
    private val angleUnits = units(
        UnitCategory.ANGLE,
        Triple("deg", "°", "Degree") to 1.0, Triple("rad", "rad", "Radian") to 180.0 / Math.PI,
        Triple("grad", "gon", "Gradian") to 0.9, Triple("turn", "turn", "Turn") to 360.0,
        Triple("arcmin", "′", "Arcminute") to 1.0 / 60.0, Triple("arcsec", "″", "Arcsecond") to 1.0 / 3600.0,
    )
    private val energyUnits = units(
        UnitCategory.ENERGY,
        Triple("j", "J", "Joule") to 1.0, Triple("kj", "kJ", "Kilojoule") to 1e3, Triple("cal", "cal", "Calorie") to 4.184,
        Triple("kcal", "kcal", "Kilocalorie") to 4184.0, Triple("wh", "Wh", "Watt hour") to 3600.0,
        Triple("kwh", "kWh", "Kilowatt hour") to 3.6e6, Triple("ev", "eV", "Electronvolt") to 1.602176634e-19,
        Triple("btu", "BTU", "British thermal unit") to 1055.05585262,
    )
    private val pressureUnits = units(
        UnitCategory.PRESSURE,
        Triple("pa", "Pa", "Pascal") to 1.0, Triple("kpa", "kPa", "Kilopascal") to 1e3, Triple("bar", "bar", "Bar") to 1e5,
        Triple("atm", "atm", "Atmosphere") to 101325.0, Triple("psi", "psi", "Pound per square inch") to 6894.757293168361,
        Triple("mmhg", "mmHg", "Millimetre of mercury") to 133.322387415,
    )
    private val dataUnits = units(
        UnitCategory.DATA,
        Triple("byte", "B", "Byte") to 1.0, Triple("bit", "bit", "Bit") to 0.125, Triple("kb", "kB", "Kilobyte") to 1e3,
        Triple("mb", "MB", "Megabyte") to 1e6, Triple("gb", "GB", "Gigabyte") to 1e9, Triple("tb", "TB", "Terabyte") to 1e12,
        Triple("kib", "KiB", "Kibibyte") to 1024.0, Triple("mib", "MiB", "Mebibyte") to 1048576.0,
        Triple("gib", "GiB", "Gibibyte") to 1073741824.0,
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

    /** Rough rates, only used until the first download. The panel says so whenever they are shown. */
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
        UnitCategory.AREA -> areaUnits
        UnitCategory.VOLUME -> volumeUnits
        UnitCategory.SPEED -> speedUnits
        UnitCategory.TIME -> timeUnits
        UnitCategory.ANGLE -> angleUnits
        UnitCategory.ENERGY -> energyUnits
        UnitCategory.PRESSURE -> pressureUnits
        UnitCategory.DATA -> dataUnits
        UnitCategory.CURRENCY -> currencyUnits
    }

    fun defaultUnitPair(category: UnitCategory): Pair<String, String> = when (category) {
        UnitCategory.LENGTH -> "m" to "ft"
        UnitCategory.MASS -> "kg" to "lb"
        UnitCategory.TEMPERATURE -> "c" to "f"
        UnitCategory.AREA -> "m2" to "ft2"
        UnitCategory.VOLUME -> "l" to "gal"
        UnitCategory.SPEED -> "kmh" to "mph"
        UnitCategory.TIME -> "h" to "min"
        UnitCategory.ANGLE -> "deg" to "rad"
        UnitCategory.ENERGY -> "kj" to "kcal"
        UnitCategory.PRESSURE -> "bar" to "psi"
        UnitCategory.DATA -> "gb" to "gib"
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

            else -> {
                val units = unitsFor(category)
                val from = units.firstOrNull { it.id == fromUnitId } ?: return null
                val to = units.firstOrNull { it.id == toUnitId } ?: return null
                val out = value * from.factorToBase / to.factorToBase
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

        return Numbers.format(clean, 7)
    }
}
