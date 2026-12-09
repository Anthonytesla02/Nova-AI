package com.nova.assistant.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.novaDataStore: DataStore<Preferences> by preferencesDataStore(name = "nova_settings")

data class NovaSettings(
    val autoSpeakResponses: Boolean = true,
    val preferOfflineSpeech: Boolean = false,
    val ttsSpeechRate: Float = 1.02f,
    val ttsPitch: Float = 1.05f,
    val groqModel: String = DEFAULT_GROQ_MODEL,
    val activeConversationId: Long = -1L,
    val overlayAutoMinimize: Boolean = false
) {
    companion object {
        const val DEFAULT_GROQ_MODEL = "openai/gpt-oss-120b"
        const val FAST_GROQ_MODEL = "llama-3.1-8b-instant"

        fun normalizeSavedModel(rawModel: String?): String {
            val clean = rawModel?.trim().orEmpty()
            return when {
                clean.isEmpty() -> DEFAULT_GROQ_MODEL
                clean.startsWith("gemini", ignoreCase = true) -> DEFAULT_GROQ_MODEL
                clean.equals("llama-3.3-70b-versatile", ignoreCase = true) -> DEFAULT_GROQ_MODEL
                else -> clean
            }
        }
    }
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val AUTO_SPEAK = booleanPreferencesKey("auto_speak_responses")
        val PREFER_OFFLINE_STT = booleanPreferencesKey("prefer_offline_speech")
        val TTS_RATE = floatPreferencesKey("tts_speech_rate")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val GROQ_MODEL = stringPreferencesKey("groq_model")
        val ACTIVE_CONVERSATION_ID = longPreferencesKey("active_conversation_id")
        val OVERLAY_AUTO_MINIMIZE = booleanPreferencesKey("overlay_auto_minimize")
    }

    val settingsFlow: Flow<NovaSettings> = context.novaDataStore.data.map { prefs ->
        val safeModel = NovaSettings.normalizeSavedModel(prefs[Keys.GROQ_MODEL])
        NovaSettings(
            autoSpeakResponses = prefs[Keys.AUTO_SPEAK] ?: true,
            preferOfflineSpeech = prefs[Keys.PREFER_OFFLINE_STT] ?: false,
            ttsSpeechRate = prefs[Keys.TTS_RATE] ?: 1.02f,
            ttsPitch = prefs[Keys.TTS_PITCH] ?: 1.05f,
            groqModel = safeModel,
            activeConversationId = prefs[Keys.ACTIVE_CONVERSATION_ID] ?: -1L,
            overlayAutoMinimize = prefs[Keys.OVERLAY_AUTO_MINIMIZE] ?: false
        )
    }

    suspend fun setAutoSpeak(enabled: Boolean) {
        context.novaDataStore.edit { it[Keys.AUTO_SPEAK] = enabled }
    }

    suspend fun setPreferOfflineSpeech(enabled: Boolean) {
        context.novaDataStore.edit { it[Keys.PREFER_OFFLINE_STT] = enabled }
    }

    suspend fun setTtsSpeechRate(rate: Float) {
        context.novaDataStore.edit { it[Keys.TTS_RATE] = rate.coerceIn(0.6f, 1.8f) }
    }

    suspend fun setTtsPitch(pitch: Float) {
        context.novaDataStore.edit { it[Keys.TTS_PITCH] = pitch.coerceIn(0.7f, 1.5f) }
    }

    suspend fun setGroqModel(model: String) {
        val clean = model.trim().ifEmpty { NovaSettings.DEFAULT_GROQ_MODEL }
        context.novaDataStore.edit { it[Keys.GROQ_MODEL] = clean }
    }

    suspend fun setActiveConversationId(id: Long) {
        context.novaDataStore.edit { it[Keys.ACTIVE_CONVERSATION_ID] = id }
    }

    suspend fun setOverlayAutoMinimize(enabled: Boolean) {
        context.novaDataStore.edit { it[Keys.OVERLAY_AUTO_MINIMIZE] = enabled }
    }
}
