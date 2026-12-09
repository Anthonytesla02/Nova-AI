package com.nova.assistant.data.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.nova.assistant.BuildConfig

class SecureKeyStore(context: Context) {

    private val prefs: SharedPreferences = runCatching {
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context.applicationContext,
            "nova_encrypted_keys",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }.getOrElse {
        context.applicationContext.getSharedPreferences("nova_keys_fallback", Context.MODE_PRIVATE)
    }

    fun saveGroqApiKey(apiKey: String) {
        prefs.edit().putString(KEY_GROQ_API, apiKey.trim()).apply()
    }

    fun getUserGroqApiKey(): String {
        return prefs.getString(KEY_GROQ_API, "").orEmpty().trim()
    }

    fun getEffectiveGroqApiKey(): String {
        val userKey = getUserGroqApiKey()
        if (userKey.isNotEmpty()) return userKey
        return BuildConfig.GROQ_API_KEY.trim()
    }

    fun hasConfiguredKey(): Boolean = getEffectiveGroqApiKey().isNotEmpty()

    fun isUsingBuildConfigKey(): Boolean {
        return getUserGroqApiKey().isEmpty() && BuildConfig.GROQ_API_KEY.trim().isNotEmpty()
    }

    fun getMaskedEffectiveKeyPreview(): String {
        val effective = getEffectiveGroqApiKey()
        if (effective.isEmpty()) return ""
        return if (effective.length >= 10) {
            "${effective.take(4)}••••${effective.takeLast(4)}"
        } else {
            "••••${effective.takeLast(2)}"
        }
    }

    fun clearGroqApiKey() {
        prefs.edit().remove(KEY_GROQ_API).apply()
    }

    fun saveGeminiApiKey(apiKey: String) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) {
            prefs.edit().remove(KEY_GEMINI_API).apply()
        } else {
            prefs.edit().putString(KEY_GEMINI_API, clean).apply()
        }
    }

    fun getUserGeminiApiKey(): String {
        return prefs.getString(KEY_GEMINI_API, "").orEmpty().trim()
    }

    fun hasGeminiApiKey(): Boolean = getUserGeminiApiKey().isNotEmpty()

    fun getMaskedGeminiKeyPreview(): String {
        val key = getUserGeminiApiKey()
        if (key.isEmpty()) return ""
        return if (key.length >= 10) {
            "${key.take(4)}••••${key.takeLast(4)}"
        } else {
            "••••${key.takeLast(2)}"
        }
    }

    fun clearGeminiApiKey() {
        prefs.edit().remove(KEY_GEMINI_API).apply()
    }

    companion object {
        private const val KEY_GROQ_API = "groq_api_key"
        private const val KEY_GEMINI_API = "gemini_api_key"
    }
}
