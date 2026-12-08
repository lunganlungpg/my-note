package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.BuiltinCalligraphyFont
import com.example.model.ConnectionMode
import com.example.model.GeminiModelOption
import com.example.model.NO_PAIRED_PROVIDER_ID
import com.example.model.PairedAiProvider
import com.example.model.PaperStyle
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

private const val KEY_CONNECTION_MODE = "connection_mode"
private const val KEY_ENCRYPTED_API_KEY = "encrypted_api_key"
private const val KEY_API_KEY_IV = "encrypted_api_key_iv"
private const val KEY_ENCRYPTED_PROVIDERS = "encrypted_paired_providers_v4"
private const val KEY_PROVIDERS_IV = "encrypted_paired_providers_iv_v4"
private const val KEY_ACTIVE_PROVIDER_ID = "active_provider_id_v4"
private const val KEY_AUTO_FAILOVER = "auto_failover_v4"
private const val KEY_TURBO_LATENCY = "turbo_latency_v4"
private const val KEY_DEFAULT_MODEL = "default_model"
private const val KEY_AUTO_SOLVE = "auto_solve"
private const val KEY_DEBOUNCE_MS = "debounce_ms"
private const val KEY_PAPER_STYLE = "default_paper_style"
private const val KEY_ACTIVE_CALLIGRAPHY_FONT = "active_calligraphy_font_v4"
private const val KEY_AUTO_CALLIGRAPHY = "auto_calligraphy_v4"
private const val KEY_CALLIGRAPHY_FOR_MATH = "use_calligraphy_for_math_v4"
private const val KEY_STYLUS_ONLY_MODE = "stylus_only_mode_v4"
private const val KEY_HOLD_TO_SNAP_SHAPES = "hold_to_snap_shapes_v4"

class EncryptedSettingsRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(safeLoadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun safeLoadSettings(): AppSettings {
        return runCatching { loadSettings() }
            .onFailure { Log.e(TAG, "Failed to load settings; recovering defaults", it) }
            .getOrDefault(AppSettings())
    }

    private fun loadSettings(): AppSettings {
        val model = runCatching {
            GeminiModelOption.valueOf(prefs.getString(KEY_DEFAULT_MODEL, GeminiModelOption.FLASH_LITE.name)!!)
        }.getOrDefault(GeminiModelOption.FLASH_LITE)

        val paper = runCatching {
            PaperStyle.valueOf(prefs.getString(KEY_PAPER_STYLE, PaperStyle.GRID.name)!!)
        }.getOrDefault(PaperStyle.GRID)

        val autoSolve = prefs.getBoolean(KEY_AUTO_SOLVE, true)
        val debounce = prefs.getLong(KEY_DEBOUNCE_MS, 450L).coerceIn(200L, 1800L)
        val legacyApiKey = readDecryptedApiKey()

        var pairedProviders = readDecryptedPairedProviders().map { prov ->
            if (prov.provider == AiProviderType.GOOGLE_GEMINI) {
                val upgradedFast = if (prov.fastModelId.startsWith("gemini-1.") || prov.fastModelId.startsWith("gemini-2.")) {
                    AiProviderType.GOOGLE_GEMINI.defaultFastModel
                } else {
                    prov.fastModelId
                }
                val upgradedAcc = if (prov.accuracyModelId.startsWith("gemini-1.") || prov.accuracyModelId.startsWith("gemini-2.")) {
                    AiProviderType.GOOGLE_GEMINI.defaultAccuracyModel
                } else {
                    prov.accuracyModelId
                }
                prov.copy(fastModelId = upgradedFast, accuracyModelId = upgradedAcc)
            } else {
                prov
            }
        }
        var activeProviderId = prefs.getString(KEY_ACTIVE_PROVIDER_ID, null)

        // Seamless migration from v3 single custom Gemini API key -> v4 Multi-AI Paired Provider list
        if (pairedProviders.isEmpty() && legacyApiKey.isNotBlank()) {
            val migrated = PairedAiProvider(
                id = UUID.randomUUID().toString(),
                provider = AiProviderType.GOOGLE_GEMINI,
                apiKey = legacyApiKey,
                fastModelId = AiProviderType.GOOGLE_GEMINI.defaultFastModel,
                accuracyModelId = AiProviderType.GOOGLE_GEMINI.defaultAccuracyModel,
                isVerified = true,
            )
            pairedProviders = listOf(migrated)
            activeProviderId = migrated.id
        }

        val resolvedActiveId = activeProviderId?.takeIf { id ->
            pairedProviders.any { it.id == id }
        } ?: pairedProviders.firstOrNull()?.id ?: NO_PAIRED_PROVIDER_ID

        return AppSettings(
            connectionMode = ConnectionMode.CUSTOM_API_KEY,
            customApiKey = legacyApiKey,
            activeProviderId = resolvedActiveId,
            pairedProviders = pairedProviders,
            autoFailoverEnabled = prefs.getBoolean(KEY_AUTO_FAILOVER, true),
            turboLatencyMode = prefs.getBoolean(KEY_TURBO_LATENCY, true),
            defaultModel = model,
            autoSolveEnabled = autoSolve,
            debounceMs = debounce,
            defaultPaperStyle = paper,
            activeCalligraphyFontId = prefs.getString(
                KEY_ACTIVE_CALLIGRAPHY_FONT,
                BuiltinCalligraphyFont.GREAT_VIBES.id,
            ) ?: BuiltinCalligraphyFont.GREAT_VIBES.id,
            autoCalligraphyEnabled = prefs.getBoolean(KEY_AUTO_CALLIGRAPHY, true),
            useCalligraphyFontForMath = prefs.getBoolean(KEY_CALLIGRAPHY_FOR_MATH, false),
            stylusOnlyMode = prefs.getBoolean(KEY_STYLUS_ONLY_MODE, false),
            holdToSnapShapes = prefs.getBoolean(KEY_HOLD_TO_SNAP_SHAPES, true),
        )
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        persist(updated)
        _settings.value = updated
    }

    private fun persist(settings: AppSettings) {
        runCatching {
            val editor = prefs.edit()
                .putString(KEY_CONNECTION_MODE, settings.connectionMode.name)
                .putString(KEY_ACTIVE_PROVIDER_ID, settings.activeProviderId)
                .putBoolean(KEY_AUTO_FAILOVER, settings.autoFailoverEnabled)
                .putBoolean(KEY_TURBO_LATENCY, settings.turboLatencyMode)
                .putString(KEY_DEFAULT_MODEL, settings.defaultModel.name)
                .putBoolean(KEY_AUTO_SOLVE, settings.autoSolveEnabled)
                .putLong(KEY_DEBOUNCE_MS, settings.debounceMs.coerceIn(200L, 1800L))
                .putString(KEY_PAPER_STYLE, settings.defaultPaperStyle.name)
                .putString(KEY_ACTIVE_CALLIGRAPHY_FONT, settings.activeCalligraphyFontId)
                .putBoolean(KEY_AUTO_CALLIGRAPHY, settings.autoCalligraphyEnabled)
                .putBoolean(KEY_CALLIGRAPHY_FOR_MATH, settings.useCalligraphyFontForMath)
                .putBoolean(KEY_STYLUS_ONLY_MODE, settings.stylusOnlyMode)
                .putBoolean(KEY_HOLD_TO_SNAP_SHAPES, settings.holdToSnapShapes)

            if (settings.customApiKey.isBlank()) {
                editor.remove(KEY_ENCRYPTED_API_KEY).remove(KEY_API_KEY_IV)
            } else {
                val (cipherB64, ivB64) = encryptOrFallback(settings.customApiKey.trim())
                editor.putString(KEY_ENCRYPTED_API_KEY, cipherB64)
                    .putString(KEY_API_KEY_IV, ivB64)
            }

            if (settings.pairedProviders.isEmpty()) {
                editor.remove(KEY_ENCRYPTED_PROVIDERS).remove(KEY_PROVIDERS_IV)
            } else {
                val encodedJson = encodePairedProviders(settings.pairedProviders)
                val (cipherB64, ivB64) = encryptOrFallback(encodedJson)
                editor.putString(KEY_ENCRYPTED_PROVIDERS, cipherB64)
                    .putString(KEY_PROVIDERS_IV, ivB64)
            }
            editor.apply()
        }.onFailure {
            Log.e(TAG, "Failed persisting settings", it)
        }
    }

    private fun encodePairedProviders(list: List<PairedAiProvider>): String {
        val arr = JSONArray()
        for (item in list) {
            val modelsArr = JSONArray()
            item.availableModels.forEach { modelsArr.put(it) }
            val selectedArr = JSONArray()
            item.effectiveSelectedModels().forEach { selectedArr.put(it) }
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("provider", item.provider.name)
                    .put("apiKey", item.apiKey)
                    .put("label", item.label)
                    .put("fastModelId", item.fastModelId)
                    .put("accuracyModelId", item.accuracyModelId)
                    .put("availableModels", modelsArr)
                    .put("selectedModelId", item.selectedModelId)
                    .put("selectedModels", selectedArr)
                    .put("lastLatencyMs", item.lastLatencyMs)
                    .put("isVerified", item.isVerified)
                    .put("pairedAt", item.pairedAt),
            )
        }
        return arr.toString()
    }

    private fun readDecryptedPairedProviders(): List<PairedAiProvider> {
        val cipherB64 = prefs.getString(KEY_ENCRYPTED_PROVIDERS, null) ?: return emptyList()
        val ivB64 = prefs.getString(KEY_PROVIDERS_IV, null) ?: return emptyList()
        val jsonStr = decryptOrFallback(cipherB64, ivB64) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(jsonStr)
            val result = mutableListOf<PairedAiProvider>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val providerType = runCatching {
                    AiProviderType.valueOf(obj.getString("provider"))
                }.getOrNull() ?: continue
                val key = obj.optString("apiKey", "").trim()
                if (key.isEmpty()) continue
                val modelsList = mutableListOf<String>()
                val modelsArr = obj.optJSONArray("availableModels")
                if (modelsArr != null) {
                    for (m in 0 until modelsArr.length()) {
                        val modelId = modelsArr.optString(m, "").trim()
                        if (modelId.isNotBlank()) modelsList.add(modelId)
                    }
                }
                val selectedList = mutableListOf<String>()
                val selectedArr = obj.optJSONArray("selectedModels")
                if (selectedArr != null) {
                    for (s in 0 until selectedArr.length()) {
                        val modelId = selectedArr.optString(s, "").trim()
                        if (modelId.isNotBlank()) selectedList.add(modelId)
                    }
                }
                val legacySelected = obj.optString("selectedModelId", "").trim()
                if (selectedList.isEmpty() && legacySelected.isNotBlank()) {
                    selectedList.add(legacySelected)
                }
                result.add(
                    PairedAiProvider(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        provider = providerType,
                        apiKey = key,
                        label = obj.optString("label", ""),
                        fastModelId = obj.optString("fastModelId", providerType.defaultFastModel),
                        accuracyModelId = obj.optString("accuracyModelId", providerType.defaultAccuracyModel),
                        availableModels = modelsList,
                        selectedModelId = legacySelected.ifBlank { selectedList.firstOrNull().orEmpty() },
                        selectedModels = selectedList.distinct(),
                        lastLatencyMs = obj.optLong("lastLatencyMs", 0L),
                        isVerified = obj.optBoolean("isVerified", true),
                        pairedAt = obj.optLong("pairedAt", System.currentTimeMillis()),
                    ),
                )
            }
            result
        }.getOrDefault(emptyList())
    }

    private fun readDecryptedApiKey(): String {
        val cipherB64 = prefs.getString(KEY_ENCRYPTED_API_KEY, null) ?: return ""
        val ivB64 = prefs.getString(KEY_API_KEY_IV, null) ?: return ""
        return decryptOrFallback(cipherB64, ivB64).orEmpty()
    }

    private fun getOrCreateSecretKey(): SecretKey? {
        return runCatching {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGen.init(spec)
            keyGen.generateKey()
        }.onFailure {
            Log.w(TAG, "AndroidKeyStore unavailable; using fallback storage", it)
        }.getOrNull()
    }

    private fun encryptOrFallback(plainText: String): Pair<String, String> {
        val key = getOrCreateSecretKey()
        if (key != null) {
            val encrypted = runCatching {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, key)
                val bytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
                val cipherB64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                val ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
                cipherB64 to ivB64
            }.getOrNull()
            if (encrypted != null) return encrypted
        }
        // Safe device-scoped fallback if TEE/Keystore is unavailable on a device
        val obfuscated = xorWithPackageSalt(plainText.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(obfuscated, Base64.NO_WRAP) to FALLBACK_IV_MARKER
    }

    private fun decryptOrFallback(cipherB64: String, ivB64: String): String? {
        if (ivB64 == FALLBACK_IV_MARKER) {
            return runCatching {
                val raw = Base64.decode(cipherB64, Base64.NO_WRAP)
                String(xorWithPackageSalt(raw), Charsets.UTF_8)
            }.getOrNull()
        }
        val key = getOrCreateSecretKey() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val decrypted = cipher.doFinal(Base64.decode(cipherB64, Base64.NO_WRAP))
            String(decrypted, Charsets.UTF_8)
        }.onFailure {
            Log.w(TAG, "Failed to decrypt stored API credentials (Keystore reset or backup restore)", it)
        }.getOrNull()
    }

    private fun xorWithPackageSalt(data: ByteArray): ByteArray {
        val salt = "${appContext.packageName}:livemaths_v4_salt".toByteArray(Charsets.UTF_8)
        val out = ByteArray(data.size)
        for (i in data.indices) {
            out[i] = (data[i].toInt() xor salt[i % salt.size].toInt()).toByte()
        }
        return out
    }
}
