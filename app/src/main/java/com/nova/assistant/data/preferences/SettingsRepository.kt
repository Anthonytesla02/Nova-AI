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
    val overlayAutoMinimize: Boolean = false,
    val geminiLiveModel: String = DEFAULT_GEMINI_LIVE_MODEL,
    val geminiVoiceName: String = "Zephyr",
    val geminiPreferredLanguage: String = "en",
    val geminiLiveSpeed: Float = 1.0f,
    val translatorAutoDetect: Boolean = true,
    val translatorMyLanguage: String = "en",
    val translatorOtherLanguage: String = "fr",
    val showVoiceTranscript: Boolean = true,
    val voiceAudioOutputMode: String = "AUTO_SPEAKER",
    val geminiTokenEndpointUrl: String = ""
) {
    companion object {
        const val DEFAULT_GROQ_MODEL = "openai/gpt-oss-120b"
        const val FAST_GROQ_MODEL = "llama-3.1-8b-instant"
        const val DEFAULT_GEMINI_LIVE_MODEL = "gemini-3.8-live"
        const val FALLBACK_GEMINI_LIVE_MODEL = "gemini-4-live"
        const val TRANSLATE_GEMINI_LIVE_MODEL = "gemini-4-live-translate"

        fun normalizeSavedModel(rawModel: String?): String {
            val clean = rawModel?.trim().orEmpty()
            return when {
                clean.isEmpty() -> DEFAULT_GROQ_MODEL
                clean.startsWith("gemini", ignoreCase = true) -> DEFAULT_GROQ_MODEL
                clean.equals("llama-3.3-70b-versatile", ignoreCase = true) -> DEFAULT_GROQ_MODEL
                else -> clean
            }
        }

        fun normalizeGeminiLiveModel(rawModel: String?): String {
            val clean = rawModel?.trim().orEmpty().removePrefix("models/")
            return clean.ifEmpty { DEFAULT_GEMINI_LIVE_MODEL }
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
        val GEMINI_LIVE_MODEL = stringPreferencesKey("gemini_live_model")
        val GEMINI_VOICE_NAME = stringPreferencesKey("gemini_voice_name")
        val GEMINI_PREFERRED_LANG = stringPreferencesKey("gemini_preferred_language")
        val GEMINI_LIVE_SPEED = floatPreferencesKey("gemini_live_speed")
        val TRANSLATOR_AUTO_DETECT = booleanPreferencesKey("translator_auto_detect")
        val TRANSLATOR_MY_LANG = stringPreferencesKey("translator_my_language")
        val TRANSLATOR_OTHER_LANG = stringPreferencesKey("translator_other_language")
        val SHOW_VOICE_TRANSCRIPT = booleanPreferencesKey("show_voice_transcript")
        val VOICE_AUDIO_OUTPUT_MODE = stringPreferencesKey("voice_audio_output_mode")
        val GEMINI_TOKEN_ENDPOINT_URL = stringPreferencesKey("gemini_token_endpoint_url")
    }

    val settingsFlow: Flow<NovaSettings> = context.novaDataStore.data.map { prefs ->
        val safeModel = NovaSettings.normalizeSavedModel(prefs[Keys.GROQ_MODEL])
        val safeLiveModel = NovaSettings.normalizeGeminiLiveModel(prefs[Keys.GEMINI_LIVE_MODEL])
        NovaSettings(
            autoSpeakResponses = prefs[Keys.AUTO_SPEAK] ?: true,
            preferOfflineSpeech = prefs[Keys.PREFER_OFFLINE_STT] ?: false,
            ttsSpeechRate = prefs[Keys.TTS_RATE] ?: 1.02f,
            ttsPitch = prefs[Keys.TTS_PITCH] ?: 1.05f,
            groqModel = safeModel,
            activeConversationId = prefs[Keys.ACTIVE_CONVERSATION_ID] ?: -1L,
            overlayAutoMinimize = prefs[Keys.OVERLAY_AUTO_MINIMIZE] ?: false,
            geminiLiveModel = safeLiveModel,
            geminiVoiceName = prefs[Keys.GEMINI_VOICE_NAME] ?: "Zephyr",
            geminiPreferredLanguage = prefs[Keys.GEMINI_PREFERRED_LANG] ?: "en",
            geminiLiveSpeed = prefs[Keys.GEMINI_LIVE_SPEED] ?: 1.0f,
            translatorAutoDetect = prefs[Keys.TRANSLATOR_AUTO_DETECT] ?: true,
            translatorMyLanguage = prefs[Keys.TRANSLATOR_MY_LANG] ?: "en",
            translatorOtherLanguage = prefs[Keys.TRANSLATOR_OTHER_LANG] ?: "fr",
            showVoiceTranscript = prefs[Keys.SHOW_VOICE_TRANSCRIPT] ?: true,
            voiceAudioOutputMode = prefs[Keys.VOICE_AUDIO_OUTPUT_MODE] ?: "AUTO_SPEAKER",
            geminiTokenEndpointUrl = prefs[Keys.GEMINI_TOKEN_ENDPOINT_URL].orEmpty()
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

    suspend fun setGeminiLiveModel(model: String) {
        context.novaDataStore.edit {
            it[Keys.GEMINI_LIVE_MODEL] = NovaSettings.normalizeGeminiLiveModel(model)
        }
    }

    suspend fun setGeminiVoiceName(voiceName: String) {
        context.novaDataStore.edit {
            it[Keys.GEMINI_VOICE_NAME] = voiceName.trim().ifEmpty { "Zephyr" }
        }
    }

    suspend fun setGeminiPreferredLanguage(langCode: String) {
        context.novaDataStore.edit {
            it[Keys.GEMINI_PREFERRED_LANG] = langCode.trim().ifEmpty { "en" }
        }
    }

    suspend fun setGeminiLiveSpeed(speed: Float) {
        context.novaDataStore.edit { it[Keys.GEMINI_LIVE_SPEED] = speed.coerceIn(0.85f, 1.35f) }
    }

    suspend fun setTranslatorAutoDetect(enabled: Boolean) {
        context.novaDataStore.edit { it[Keys.TRANSLATOR_AUTO_DETECT] = enabled }
    }

    suspend fun setTranslatorMyLanguage(langCode: String) {
        context.novaDataStore.edit {
            it[Keys.TRANSLATOR_MY_LANG] = langCode.trim().ifEmpty { "en" }
        }
    }

    suspend fun setTranslatorOtherLanguage(langCode: String) {
        context.novaDataStore.edit {
            it[Keys.TRANSLATOR_OTHER_LANG] = langCode.trim().ifEmpty { "fr" }
        }
    }

    suspend fun setShowVoiceTranscript(show: Boolean) {
        context.novaDataStore.edit { it[Keys.SHOW_VOICE_TRANSCRIPT] = show }
    }

    suspend fun setVoiceAudioOutputMode(mode: String) {
        context.novaDataStore.edit {
            it[Keys.VOICE_AUDIO_OUTPUT_MODE] = mode.trim().ifEmpty { "AUTO_SPEAKER" }
        }
    }

    suspend fun setGeminiTokenEndpointUrl(url: String) {
        context.novaDataStore.edit {
            it[Keys.GEMINI_TOKEN_ENDPOINT_URL] = url.trim()
        }
    }
}
