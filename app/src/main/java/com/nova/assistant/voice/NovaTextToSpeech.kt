package com.nova.assistant.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class NovaTextToSpeech(context: Context) {

    private var tts: TextToSpeech? = null
    private var isInitialized = false
    private val pendingUtterances = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    @Volatile
    private var activeUtteranceId: String? = null

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _offlineVoiceAvailable = MutableStateFlow(false)
    val offlineVoiceAvailable: StateFlow<Boolean> = _offlineVoiceAvailable.asStateFlow()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                val langStatus = engine.setLanguage(Locale.getDefault())
                val langOk = langStatus != TextToSpeech.LANG_MISSING_DATA &&
                    langStatus != TextToSpeech.LANG_NOT_SUPPORTED
                if (!langOk) {
                    engine.setLanguage(Locale.US)
                }

                val offlineCapable = runCatching {
                    engine.voices?.any { voice ->
                        !voice.isNetworkConnectionRequired &&
                            voice.locale.language == Locale.getDefault().language
                    } ?: langOk
                }.getOrDefault(langOk)

                _offlineVoiceAvailable.value = offlineCapable
                isInitialized = true
                _isReady.value = true

                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                        utteranceId?.let { id -> pendingUtterances.remove(id)?.complete(true) }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                        utteranceId?.let { id -> pendingUtterances.remove(id)?.complete(false) }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _isSpeaking.value = false
                        utteranceId?.let { id -> pendingUtterances.remove(id)?.complete(false) }
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        _isSpeaking.value = false
                        utteranceId?.let { id -> pendingUtterances.remove(id)?.complete(false) }
                    }
                })
            } else {
                isInitialized = false
                _isReady.value = false
                _offlineVoiceAvailable.value = false
            }
        }
    }

    fun speak(text: String, speechRate: Float = 1.02f, pitch: Float = 1.05f) {
        val clean = text.trim()
        if (!isInitialized || clean.isEmpty()) return

        val engine = tts ?: return
        engine.setSpeechRate(speechRate.coerceIn(0.6f, 1.8f))
        engine.setPitch(pitch.coerceIn(0.7f, 1.5f))

        val utteranceId = UUID.randomUUID().toString()
        val params = Bundle()
        activeUtteranceId = utteranceId
        _isSpeaking.value = true
        engine.speak(clean, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
    }

    suspend fun speakAndAwait(
        text: String,
        speechRate: Float = 1.02f,
        pitch: Float = 1.05f,
        timeoutMs: Long = 3_500L
    ): Boolean {
        val clean = text.trim()
        if (!isInitialized || clean.isEmpty()) return false
        val engine = tts ?: return false

        val utteranceId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<Boolean>()
        pendingUtterances[utteranceId] = deferred

        return try {
            engine.setSpeechRate(speechRate.coerceIn(0.6f, 1.8f))
            engine.setPitch(pitch.coerceIn(0.7f, 1.5f))
            val params = Bundle()
            activeUtteranceId = utteranceId
            _isSpeaking.value = true
            val result = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                return false
            }
            withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
        } finally {
            pendingUtterances.remove(utteranceId)
            if (activeUtteranceId == utteranceId) {
                activeUtteranceId = null
                _isSpeaking.value = false
            }
        }
    }

    fun stop() {
        runCatching {
            tts?.stop()
        }
        pendingUtterances.values.forEach { it.complete(false) }
        pendingUtterances.clear()
        _isSpeaking.value = false
    }

    fun shutdown() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        pendingUtterances.values.forEach { it.complete(false) }
        pendingUtterances.clear()
        tts = null
        isInitialized = false
        _isSpeaking.value = false
        _isReady.value = false
    }
}
