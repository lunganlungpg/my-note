package com.example

import android.content.Intent
import android.util.Log
import com.example.ai.AiEndpoints
import com.example.model.AiProviderType
import com.example.model.PairedAiProvider
import com.example.model.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

/** Entry points for the automated tests in /qa. They only exist in the qa build; everywhere else the flag is false and R8 drops this code. */
internal object QaHooks {
    fun handle(intent: Intent?, container: AppContainer, onRestored: () -> Unit) {
        if (!BuildConfig.ALLOW_TEST_SERVER || intent == null) return
        intent.getStringExtra("qa_off")?.let { Probe.off = it }
        intent.getStringExtra("qa_ai_base")?.let(AiEndpoints::useTestServer)
        intent.getStringExtra("qa_key")?.let { key ->
            val provider = PairedAiProvider("qa", AiProviderType.GOOGLE_GEMINI, key, modelsCheckedAt = System.currentTimeMillis())
            container.settings.updateSettings { it.copy(pairedProviders = listOf(provider), activeProviderId = provider.id) }
        }
        // Before Android 10 the phone itself has no dark mode
        intent.getStringExtra("qa_theme")?.let { name -> container.settings.updateSettings { it.copy(themeMode = ThemeMode.valueOf(name)) } }
        intent.getStringExtra("qa_backup")?.let { address ->
            container.scope.launch(Dispatchers.IO) {
                runCatching { URL(address).openStream().use { container.backup.read(it) } }
                    .onSuccess { withContext(Dispatchers.Main) { onRestored() } }
                    .onFailure { Log.e("QaHooks", "Backup from $address failed", it) }
            }
        }
    }
}
