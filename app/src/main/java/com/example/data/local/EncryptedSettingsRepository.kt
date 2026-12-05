package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.example.model.AppSettings
import com.example.model.ConnectionMode
import com.example.model.GeminiModelOption
import com.example.model.PaperStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val TAG = "SettingsRepo"
private const val PREFS_NAME = "livemaths_secure_prefs"
private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
private const val KEY_ALIAS = "livemaths_api_key_aes_v1"
private const val TRANSFORMATION = "AES/GCM/NoPadding"

private const val KEY_CONNECTION_MODE = "connection_mode"
private const val KEY_ENCRYPTED_API_KEY = "encrypted_api_key"
private const val KEY_API_KEY_IV = "encrypted_api_key_iv"
private const val KEY_DEFAULT_MODEL = "default_model"
private const val KEY_AUTO_SOLVE = "auto_solve"
private const val KEY_DEBOUNCE_MS = "debounce_ms"
private const val KEY_PAPER_STYLE = "default_paper_style"

class EncryptedSettingsRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun loadSettings(): AppSettings {
        val mode = runCatching {
            ConnectionMode.valueOf(prefs.getString(KEY_CONNECTION_MODE, ConnectionMode.BUILTIN_GEMINI.name)!!)
        }.getOrDefault(ConnectionMode.BUILTIN_GEMINI)

        val model = runCatching {
            GeminiModelOption.valueOf(prefs.getString(KEY_DEFAULT_MODEL, GeminiModelOption.FLASH_LITE.name)!!)
        }.getOrDefault(GeminiModelOption.FLASH_LITE)

        val paper = runCatching {
            PaperStyle.valueOf(prefs.getString(KEY_PAPER_STYLE, PaperStyle.GRID.name)!!)
        }.getOrDefault(PaperStyle.GRID)

        val autoSolve = prefs.getBoolean(KEY_AUTO_SOLVE, true)
        val debounce = prefs.getLong(KEY_DEBOUNCE_MS, 750L).coerceIn(300L, 2000L)
        val apiKey = readDecryptedApiKey()

        return AppSettings(
            connectionMode = mode,
            customApiKey = apiKey,
            defaultModel = model,
            autoSolveEnabled = autoSolve,
            debounceMs = debounce,
            defaultPaperStyle = paper,
        )
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        persist(updated)
        _settings.value = updated
    }

    private fun persist(settings: AppSettings) {
        val editor = prefs.edit()
            .putString(KEY_CONNECTION_MODE, settings.connectionMode.name)
            .putString(KEY_DEFAULT_MODEL, settings.defaultModel.name)
            .putBoolean(KEY_AUTO_SOLVE, settings.autoSolveEnabled)
            .putLong(KEY_DEBOUNCE_MS, settings.debounceMs.coerceIn(300L, 2000L))
            .putString(KEY_PAPER_STYLE, settings.defaultPaperStyle.name)

        if (settings.customApiKey.isBlank()) {
            editor.remove(KEY_ENCRYPTED_API_KEY).remove(KEY_API_KEY_IV)
        } else {
            encryptString(settings.customApiKey.trim())?.let { (cipherB64, ivB64) ->
                editor.putString(KEY_ENCRYPTED_API_KEY, cipherB64)
                    .putString(KEY_API_KEY_IV, ivB64)
            }
        }
        editor.apply()
    }

    private fun readDecryptedApiKey(): String {
        val cipherB64 = prefs.getString(KEY_ENCRYPTED_API_KEY, null) ?: return ""
        val ivB64 = prefs.getString(KEY_API_KEY_IV, null) ?: return ""
        return decryptString(cipherB64, ivB64).orEmpty()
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
            Log.w(TAG, "AndroidKeyStore unavailable; falling back gracefully", it)
        }.getOrNull()
    }

    private fun encryptString(plainText: String): Pair<String, String>? {
        val key = getOrCreateSecretKey() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val cipherB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
            val ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            cipherB64 to ivB64
        }.onFailure {
            Log.e(TAG, "Failed to encrypt API key", it)
        }.getOrNull()
    }

    private fun decryptString(cipherB64: String, ivB64: String): String? {
        val key = getOrCreateSecretKey() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val decrypted = cipher.doFinal(Base64.decode(cipherB64, Base64.NO_WRAP))
            String(decrypted, Charsets.UTF_8)
        }.onFailure {
            Log.e(TAG, "Failed to decrypt API key", it)
        }.getOrNull()
    }
}
