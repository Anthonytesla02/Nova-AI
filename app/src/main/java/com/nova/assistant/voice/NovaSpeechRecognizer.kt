package com.nova.assistant.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.nova.assistant.domain.OfflineSpeechStatus
import com.nova.assistant.util.PermissionHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

class NovaSpeechRecognizer(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var currentIsOfflineSession = false

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _offlineStatus = MutableStateFlow(detectOfflineSupport())
    val offlineStatus: StateFlow<OfflineSpeechStatus> = _offlineStatus.asStateFlow()

    fun refreshCapabilities() {
        _offlineStatus.value = detectOfflineSupport()
    }

    fun detectOfflineSupport(): OfflineSpeechStatus {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                OfflineSpeechStatus.SUPPORTED_ON_DEVICE
            } else {
                OfflineSpeechStatus.UNAVAILABLE_ON_DEVICE
            }
        } else {
            if (SpeechRecognizer.isRecognitionAvailable(context)) {
                OfflineSpeechStatus.SUPPORTED_PREFER_OFFLINE
            } else {
                OfflineSpeechStatus.UNAVAILABLE_ON_DEVICE
            }
        }
    }

    fun startListening(
        preferOffline: Boolean,
        isOnline: Boolean,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!PermissionHelper.isMicrophoneGranted(context)) {
            onError("Microphone permission is required for voice input.")
            return
        }

        val status = detectOfflineSupport()
        _offlineStatus.value = status

        if (!isOnline && status == OfflineSpeechStatus.UNAVAILABLE_ON_DEVICE) {
            onError("Offline speech recognition is not available on this device. Please connect to the internet or type your message.")
            return
        }

        mainHandler.post {
            destroyInternal()

            val useOnDevice = (preferOffline || !isOnline) &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                status == OfflineSpeechStatus.SUPPORTED_ON_DEVICE

            currentIsOfflineSession = !isOnline || useOnDevice

            val instance = runCatching {
                if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context.applicationContext)
                } else if (SpeechRecognizer.isRecognitionAvailable(context.applicationContext)) {
                    SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
                } else {
                    null
                }
            }.getOrNull()

            if (instance == null) {
                _isListening.value = false
                onError("No speech recognition engine is available on this device.")
                return@post
            }

            recognizer = instance
            instance.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                    _partialText.value = ""
                    _rmsLevel.value = 0.1f
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _rmsLevel.value = normalized
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _rmsLevel.value = 0f
                }

                override fun onError(error: Int) {
                    _isListening.value = false
                    _rmsLevel.value = 0f
                    _partialText.value = ""
                    val msg = mapSpeechError(error)
                    if (msg != null) onError(msg)
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    _rmsLevel.value = 0f
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val transcript = matches?.firstOrNull()?.trim().orEmpty()
                    _partialText.value = ""
                    if (transcript.isNotEmpty()) {
                        onFinalResult(transcript)
                    } else {
                        onError("I didn't catch any speech. Please try again.")
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        _partialText.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                if (preferOffline || !isOnline) {
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
            }

            runCatching {
                instance.startListening(intent)
                _isListening.value = true
            }.onFailure { err ->
                _isListening.value = false
                onError("Could not start voice recognition: ${err.localizedMessage ?: "unknown error"}.")
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            runCatching { recognizer?.stopListening() }
            _isListening.value = false
            _rmsLevel.value = 0f
        }
    }

    fun cancel() {
        mainHandler.post {
            destroyInternal()
            _isListening.value = false
            _rmsLevel.value = 0f
            _partialText.value = ""
        }
    }

    private fun destroyInternal() {
        runCatching {
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    private fun mapSpeechError(code: Int): String? {
        return when (code) {
            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error while listening."
            SpeechRecognizer.ERROR_CLIENT -> null
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                if (currentIsOfflineSession) {
                    "Offline speech recognition pack is unavailable for this language on your device."
                } else {
                    "Network error during voice recognition."
                }
            }
            SpeechRecognizer.ERROR_NO_MATCH -> "No speech recognized. Tap the mic and speak clearly."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Please wait a moment."
            SpeechRecognizer.ERROR_SERVER -> "Speech recognition service error."
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Speech recognition language pack is unavailable on this device."
            else -> "Voice recognition stopped (error $code)."
        }
    }
}
