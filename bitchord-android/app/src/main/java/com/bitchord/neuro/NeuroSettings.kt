package com.bitchord.neuro

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NeuroConfig(
    val backendBaseUrl: String = NeuroSettings.DEFAULT_BACKEND_URL,
    val colabRemixUrl: String = "",
    val geminiApiKey: String = "",
)

/**
 * Encrypted configuration store for NeuroChord backend credentials and endpoints.
 * Uses AndroidX [EncryptedSharedPreferences] (AES256-GCM / AES256-SIV) for the Gemini API Key
 * and URLs, with graceful fallback on devices without Keystore support.
 */
object NeuroSettings {
    const val DEFAULT_BACKEND_URL = "http://10.0.2.2:8000"
    private const val PREFS_NAME = "neurochord_encrypted_settings"
    private const val PLAIN_FALLBACK = "neurochord_settings_fallback"
    private const val KEY_BACKEND_URL = "backend_base_url"
    private const val KEY_COLAB_URL = "colab_remix_url"
    private const val KEY_GEMINI_API_KEY = "gemini_api_key"

    private var prefs: SharedPreferences? = null
    private val _config = MutableStateFlow(NeuroConfig())
    val config: StateFlow<NeuroConfig> = _config.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val appCtx = context.applicationContext
        val store = runCatching {
            val masterKey = MasterKey.Builder(appCtx)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appCtx,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrElse {
            appCtx.getSharedPreferences(PLAIN_FALLBACK, Context.MODE_PRIVATE)
        }
        prefs = store
        _config.value = NeuroConfig(
            backendBaseUrl = store.getString(KEY_BACKEND_URL, DEFAULT_BACKEND_URL)
                ?.ifBlank { DEFAULT_BACKEND_URL } ?: DEFAULT_BACKEND_URL,
            colabRemixUrl = store.getString(KEY_COLAB_URL, "") ?: "",
            geminiApiKey = store.getString(KEY_GEMINI_API_KEY, "") ?: "",
        )
    }

    fun update(backendBaseUrl: String, colabRemixUrl: String, geminiApiKey: String) {
        val cleanBackend = backendBaseUrl.trim().trimEnd('/').ifBlank { DEFAULT_BACKEND_URL }
        val cleanColab = colabRemixUrl.trim().trimEnd('/')
        val cleanKey = geminiApiKey.trim()
        prefs?.edit()
            ?.putString(KEY_BACKEND_URL, cleanBackend)
            ?.putString(KEY_COLAB_URL, cleanColab)
            ?.putString(KEY_GEMINI_API_KEY, cleanKey)
            ?.apply()
        _config.value = NeuroConfig(
            backendBaseUrl = cleanBackend,
            colabRemixUrl = cleanColab,
            geminiApiKey = cleanKey,
        )
    }
}
