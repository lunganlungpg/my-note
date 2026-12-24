package com.example.converter

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class CurrencyRatesSnapshot(
    val usdRates: Map<String, Double>,
    val isLive: Boolean,
    val sourceLabel: String,
    val updatedAtMillis: Long,
)

/** Downloads exchange rates (European Central Bank first, then ExchangeRate-API) and remembers them for offline use. */
class CurrencyRatesRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    fun loadCachedOrDefault(): CurrencyRatesSnapshot {
        val rawJson = prefs.getString(KEY_RATES_JSON, null)
        val source = prefs.getString(KEY_SOURCE_LABEL, null)
        val updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
        if (!rawJson.isNullOrBlank()) {
            val parsed = runCatching {
                val obj = JSONObject(rawJson)
                val merged = UnitConversionEngine.DEFAULT_USD_RATES.toMutableMap()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optDouble(k, -1.0)
                    if (v > 0.0 && v.isFinite()) {
                        merged[k] = v
                    }
                }
                merged
            }.getOrNull()
            if (parsed != null && parsed.size >= 4) {
                return CurrencyRatesSnapshot(
                    usdRates = parsed,
                    isLive = isFresh(updatedAt),
                    sourceLabel = source ?: "Saved rates",
                    updatedAtMillis = updatedAt,
                )
            }
        }
        return CurrencyRatesSnapshot(
            usdRates = UnitConversionEngine.DEFAULT_USD_RATES,
            isLive = false,
            sourceLabel = ROUGH_RATES,
            updatedAtMillis = 0L,
        )
    }

    suspend fun fetchLiveRates(): Result<CurrencyRatesSnapshot> = withContext(Dispatchers.IO) {
        // Primary: Frankfurter (European Central Bank daily rates, zero API key required)
        val frankfurter = fetchAndParse(
            url = "https://api.frankfurter.dev/v1/latest?base=USD",
            parser = ::parseFrankfurterJson,
            sourceLabel = "European Central Bank",
        )
        if (frankfurter != null) {
            saveCache(frankfurter)
            return@withContext Result.success(frankfurter)
        }

        // Secondary fallback: Open Exchange Rate API (zero API key required, broad currency coverage)
        val openEr = fetchAndParse(
            url = "https://open.er-api.com/v6/latest/USD",
            parser = ::parseOpenErApiJson,
            sourceLabel = "ExchangeRate-API",
        )
        if (openEr != null) {
            saveCache(openEr)
            return@withContext Result.success(openEr)
        }

        Result.failure(IllegalStateException("Could not reach live exchange rate servers"))
    }

    private fun fetchAndParse(
        url: String,
        parser: (String) -> Map<String, Double>?,
        sourceLabel: String,
    ): CurrencyRatesSnapshot? {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val parsed = parser(body) ?: return null
                val merged = UnitConversionEngine.DEFAULT_USD_RATES.toMutableMap().apply {
                    putAll(parsed)
                    put("USD", 1.0)
                }
                CurrencyRatesSnapshot(
                    usdRates = merged,
                    isLive = true,
                    sourceLabel = sourceLabel,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            }
        }.getOrNull()
    }

    private fun saveCache(snapshot: CurrencyRatesSnapshot) {
        val json = JSONObject().apply {
            snapshot.usdRates.forEach { (k, v) -> put(k, v) }
        }
        prefs.edit()
            .putString(KEY_RATES_JSON, json.toString())
            .putString(KEY_SOURCE_LABEL, snapshot.sourceLabel)
            .putLong(KEY_UPDATED_AT, snapshot.updatedAtMillis)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "livemaths_currency_cache"
        private const val KEY_RATES_JSON = "usd_rates_json"
        private const val KEY_SOURCE_LABEL = "source_label"
        private const val KEY_UPDATED_AT = "updated_at_ms"

        const val ROUGH_RATES = "Rough offline rates"

        /** The sources publish once per working day, so half a day is as fresh as it gets. */
        private const val FRESH_MS = 12 * 60 * 60 * 1000L

        fun isFresh(updatedAt: Long, now: Long = System.currentTimeMillis()): Boolean =
            updatedAt > 0L && now - updatedAt in 0..FRESH_MS

        fun parseFrankfurterJson(raw: String): Map<String, Double>? {
            return runCatching {
                val root = JSONObject(raw)
                val ratesObj = root.optJSONObject("rates") ?: return null
                val out = linkedMapOf("USD" to 1.0)
                val keys = ratesObj.keys()
                while (keys.hasNext()) {
                    val code = keys.next().uppercase()
                    val v = ratesObj.optDouble(code, -1.0)
                    if (v > 0.0 && v.isFinite()) {
                        out[code] = v
                    }
                }
                if (out.size > 1) out else null
            }.getOrNull()
        }

        fun parseOpenErApiJson(raw: String): Map<String, Double>? {
            return runCatching {
                val root = JSONObject(raw)
                val resultFlag = root.optString("result", "success")
                if (resultFlag != "success") return null
                val ratesObj = root.optJSONObject("rates") ?: return null
                val out = linkedMapOf("USD" to 1.0)
                val keys = ratesObj.keys()
                while (keys.hasNext()) {
                    val code = keys.next().uppercase()
                    val v = ratesObj.optDouble(code, -1.0)
                    if (v > 0.0 && v.isFinite()) {
                        out[code] = v
                    }
                }
                if (out.size > 1) out else null
            }.getOrNull()
        }
    }
}
