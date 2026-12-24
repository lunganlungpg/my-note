package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.EraserMode
import com.example.model.NO_PAIRED_PROVIDER_ID
import com.example.model.PairedAiProvider
import com.example.model.PaperStyle
import com.example.model.PenPreferences
import com.example.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val TAG = "SettingsRepo"
private const val PREFS_NAME = "livemaths_secure_prefs"
private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
private const val KEY_ALIAS = "livemaths_api_key_aes_v1"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val FALLBACK_IV_MARKER = "__LOCAL_OBF_V1__"

private const val KEY_LEGACY_API_KEY = "encrypted_api_key"
private const val KEY_LEGACY_API_KEY_IV = "encrypted_api_key_iv"
private const val KEY_PROVIDERS = "encrypted_paired_providers_v4"
private const val KEY_PROVIDERS_IV = "encrypted_paired_providers_iv_v4"

/** App settings. AI keys are encrypted with a key that never leaves the phone's secure storage. */
class EncryptedSettingsRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(
        runCatching { load() }.onFailure { Log.e(TAG, "Settings could not be read; using defaults", it) }.getOrDefault(AppSettings()),
    )
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    @Synchronized
    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val before = _settings.value
        val after = transform(before)
        if (after == before) return
        _settings.value = after
        runCatching { store(before, after) }.onFailure { Log.e(TAG, "Settings could not be saved", it) }
    }

    private inline fun <reified T : Enum<T>> SharedPreferences.enum(key: String, default: T): T =
        runCatching { enumValueOf<T>(getString(key, null) ?: return default) }.getOrDefault(default)

    private fun load(): AppSettings {
        val defaults = AppSettings()
        var providers = readProviders()
        if (providers.isEmpty()) {
            // Versions 1 to 3 stored a single Gemini key
            val legacy = decrypt(prefs.getString(KEY_LEGACY_API_KEY, null), prefs.getString(KEY_LEGACY_API_KEY_IV, null)).orEmpty()
            if (legacy.isNotBlank()) {
                providers = listOf(PairedAiProvider(UUID.randomUUID().toString(), AiProviderType.GOOGLE_GEMINI, legacy))
            }
        }
        val active = prefs.getString("active_provider_id_v4", null)
        return AppSettings(
            activeProviderId = providers.firstOrNull { it.id == active }?.id ?: providers.firstOrNull()?.id ?: NO_PAIRED_PROVIDER_ID,
            pairedProviders = providers,
            autoFailoverEnabled = prefs.getBoolean("auto_failover_v4", defaults.autoFailoverEnabled),
            freeModelsOnly = prefs.getBoolean("free_models_only", defaults.freeModelsOnly),
            carefulAnswers = prefs.getBoolean("careful_answers", defaults.carefulAnswers),
            autoSolveEnabled = prefs.getBoolean("auto_solve", defaults.autoSolveEnabled),
            debounceMs = prefs.getLong("debounce_ms", defaults.debounceMs).coerceIn(200L, 1800L),
            autoCalligraphyEnabled = prefs.getBoolean("auto_calligraphy_v4", defaults.autoCalligraphyEnabled),
            activeCalligraphyFontId = prefs.getString("active_calligraphy_font_v4", null) ?: defaults.activeCalligraphyFontId,
            useCalligraphyFontForMath = prefs.getBoolean("use_calligraphy_for_math_v4", defaults.useCalligraphyFontForMath),
            textFontId = prefs.getString("text_font", null) ?: defaults.textFontId,
            stylusOnlyMode = prefs.getBoolean("stylus_only_mode_v4", defaults.stylusOnlyMode),
            stylusSeen = prefs.getBoolean("stylus_seen", defaults.stylusSeen),
            pressureEnabled = prefs.getBoolean("pressure", defaults.pressureEnabled),
            holdToSnapShapes = prefs.getBoolean("hold_to_snap_shapes_v4", defaults.holdToSnapShapes),
            pen = loadPen(defaults.pen),
            themeMode = prefs.enum("theme_mode", ThemeMode.SYSTEM),
            darkPaper = prefs.getBoolean("dark_paper", defaults.darkPaper),
            defaultPaperStyle = prefs.enum("default_paper_style", PaperStyle.GRID),
            hideSystemBars = prefs.getBoolean("hide_system_bars", defaults.hideSystemBars),
            fadeToolsWhileWriting = prefs.getBoolean("fade_tools", defaults.fadeToolsWhileWriting),
            toolbarOnRight = prefs.getBoolean("toolbar_on_right", defaults.toolbarOnRight),
            angleInDegrees = prefs.getBoolean("angle_in_degrees", defaults.angleInDegrees),
        )
    }

    private fun loadPen(d: PenPreferences) = PenPreferences(
        penColor = prefs.getInt("pen_color", d.penColor),
        penWidth = prefs.getFloat("pen_width", d.penWidth),
        calligraphyColor = prefs.getInt("calligraphy_color", d.calligraphyColor),
        calligraphyWidth = prefs.getFloat("calligraphy_width", d.calligraphyWidth),
        highlighterColor = prefs.getInt("highlighter_color", d.highlighterColor),
        highlighterWidth = prefs.getFloat("highlighter_width", d.highlighterWidth),
        eraserMode = prefs.enum("eraser_mode", d.eraserMode),
        eraserSizeDp = prefs.getFloat("eraser_size", d.eraserSizeDp),
        customColors = prefs.getString("custom_colors", null).orEmpty().split(',').mapNotNull { it.toIntOrNull() },
    )

    private fun store(before: AppSettings, s: AppSettings) {
        val editor = prefs.edit()
            .putString("active_provider_id_v4", s.activeProviderId)
            .putBoolean("auto_failover_v4", s.autoFailoverEnabled)
            .putBoolean("free_models_only", s.freeModelsOnly)
            .putBoolean("careful_answers", s.carefulAnswers)
            .putBoolean("auto_solve", s.autoSolveEnabled)
            .putLong("debounce_ms", s.debounceMs.coerceIn(200L, 1800L))
            .putBoolean("auto_calligraphy_v4", s.autoCalligraphyEnabled)
            .putString("active_calligraphy_font_v4", s.activeCalligraphyFontId)
            .putBoolean("use_calligraphy_for_math_v4", s.useCalligraphyFontForMath)
            .putString("text_font", s.textFontId)
            .putBoolean("stylus_only_mode_v4", s.stylusOnlyMode)
            .putBoolean("stylus_seen", s.stylusSeen)
            .putBoolean("pressure", s.pressureEnabled)
            .putBoolean("hold_to_snap_shapes_v4", s.holdToSnapShapes)
            .putInt("pen_color", s.pen.penColor)
            .putFloat("pen_width", s.pen.penWidth)
            .putInt("calligraphy_color", s.pen.calligraphyColor)
            .putFloat("calligraphy_width", s.pen.calligraphyWidth)
            .putInt("highlighter_color", s.pen.highlighterColor)
            .putFloat("highlighter_width", s.pen.highlighterWidth)
            .putString("eraser_mode", s.pen.eraserMode.name)
            .putFloat("eraser_size", s.pen.eraserSizeDp)
            .putString("custom_colors", s.pen.customColors.joinToString(","))
            .putString("theme_mode", s.themeMode.name)
            .putBoolean("dark_paper", s.darkPaper)
            .putString("default_paper_style", s.defaultPaperStyle.name)
            .putBoolean("hide_system_bars", s.hideSystemBars)
            .putBoolean("fade_tools", s.fadeToolsWhileWriting)
            .putBoolean("toolbar_on_right", s.toolbarOnRight)
            .putBoolean("angle_in_degrees", s.angleInDegrees)

        // Encryption is slow on some phones, so only do it when a key or its models really changed
        if (before.pairedProviders != s.pairedProviders) {
            editor.remove(KEY_LEGACY_API_KEY).remove(KEY_LEGACY_API_KEY_IV)
            if (s.pairedProviders.isEmpty()) {
                editor.remove(KEY_PROVIDERS).remove(KEY_PROVIDERS_IV)
            } else {
                val (cipher, iv) = encrypt(encodeProviders(s.pairedProviders))
                editor.putString(KEY_PROVIDERS, cipher).putString(KEY_PROVIDERS_IV, iv)
            }
        }
        editor.apply()
    }

    // --- AI keys ---

    private fun encodeProviders(list: List<PairedAiProvider>): String {
        val out = JSONArray()
        for (p in list) {
            out.put(
                JSONObject()
                    .put("id", p.id).put("provider", p.provider.name).put("apiKey", p.apiKey).put("label", p.label)
                    .put("fastModelId", p.fastModelId).put("accuracyModelId", p.accuracyModelId)
                    .put("availableModels", JSONArray(p.availableModels)).put("selectedModels", JSONArray(p.effectiveSelectedModels()))
                    .put("lastLatencyMs", p.lastLatencyMs).put("isVerified", p.isVerified)
                    .put("pairedAt", p.pairedAt).put("modelsCheckedAt", p.modelsCheckedAt),
            )
        }
        return out.toString()
    }

    private fun readProviders(): List<PairedAiProvider> {
        val json = decrypt(prefs.getString(KEY_PROVIDERS, null), prefs.getString(KEY_PROVIDERS_IV, null)) ?: return emptyList()
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val type = runCatching { AiProviderType.valueOf(o.getString("provider")) }.getOrNull() ?: return@mapNotNull null
            val key = o.optString("apiKey").trim()
            if (key.isEmpty()) return@mapNotNull null
            fun list(name: String): List<String> = o.optJSONArray(name)
                ?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }.distinct() }.orEmpty()
            PairedAiProvider(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                provider = type,
                apiKey = key,
                label = o.optString("label"),
                fastModelId = o.optString("fastModelId").ifBlank { type.defaultFastModel },
                accuracyModelId = o.optString("accuracyModelId").ifBlank { type.defaultAccuracyModel },
                availableModels = list("availableModels"),
                selectedModels = list("selectedModels").ifEmpty { listOf(o.optString("selectedModelId").trim()).filter { it.isNotEmpty() } },
                lastLatencyMs = o.optLong("lastLatencyMs"),
                isVerified = o.optBoolean("isVerified", true),
                pairedAt = o.optLong("pairedAt", System.currentTimeMillis()),
                modelsCheckedAt = o.optLong("modelsCheckedAt"),
            )
        }
    }

    private fun secretKey(): SecretKey? = runCatching {
        val store = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }.onFailure { Log.w(TAG, "Secure storage is not available on this phone", it) }.getOrNull()

    private fun encrypt(plain: String): Pair<String, String> {
        val key = secretKey()
        if (key != null) {
            runCatching {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, key)
                val bytes = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
                Base64.encodeToString(bytes, Base64.NO_WRAP) to Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            }.getOrNull()?.let { return it }
        }
        // A few phones have a broken key store. The value is still private to this app, only not encrypted by hardware.
        return Base64.encodeToString(scramble(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP) to FALLBACK_IV_MARKER
    }

    private fun decrypt(cipherText: String?, iv: String?): String? {
        if (cipherText == null || iv == null) return null
        return runCatching {
            val bytes = Base64.decode(cipherText, Base64.NO_WRAP)
            if (iv == FALLBACK_IV_MARKER) return String(scramble(bytes), Charsets.UTF_8)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey() ?: return null, GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            String(cipher.doFinal(bytes), Charsets.UTF_8)
        }.onFailure { Log.w(TAG, "Stored AI keys could not be unlocked (new phone or reset key store)", it) }.getOrNull()
    }

    private fun scramble(data: ByteArray): ByteArray {
        val salt = "${appContext.packageName}:livemaths_v4_salt".toByteArray(Charsets.UTF_8)
        return ByteArray(data.size) { i -> (data[i].toInt() xor salt[i % salt.size].toInt()).toByte() }
    }
}
