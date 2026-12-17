package com.nova.assistant.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import com.nova.assistant.domain.LiveAudioOutputMode
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Full-duplex low-latency PCM audio engine for Gemini Live API:
 * - Captures 16 kHz Mono PCM16LE from AudioRecord with AcousticEchoCanceler & NoiseSuppressor.
 * - Plays back 24 kHz Mono PCM16LE via streaming AudioTrack with instant barge-in queue flush.
 * - Survives app switches (e.g. opening WhatsApp / Chrome from Skydive) by gracefully ducking
 *   on transient audio focus changes and auto-reopening AudioRecord if Android briefly interrupts
 *   or silences the microphone during foreground->background transitions.
 */
class AndroidLiveAudioEngine(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val engineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        runCatching {
            onAudioError?.invoke(throwable.localizedMessage ?: "Audio engine error.")
        }
    }
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + engineExceptionHandler)

    private val lock = Any()
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var audioTrack: AudioTrack? = null
    private var recordingCallback: AudioManager.AudioRecordingCallback? = null

    private var captureJob: Job? = null
    private var playbackJob: Job? = null
    private var playbackQueue = Channel<ByteArray>(capacity = 128)

    private var audioFocusRequest: AudioFocusRequest? = null
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL

    @Suppress("DEPRECATION")
    private var previousSpeakerphoneOn: Boolean = false

    @Volatile
    private var isMicSendingPaused: Boolean = false

    @Volatile
    private var isTransientFocusLost: Boolean = false

    @Volatile
    private var activeRecordSessionId: Int = AudioManager.AUDIO_SESSION_ID_GENERATE

    private val isOsMicSilenced = AtomicBoolean(false)
    private val pendingReopenRecord = AtomicBoolean(false)

    @Volatile
    private var currentOutputMode: LiveAudioOutputMode = LiveAudioOutputMode.AUTO_SPEAKER

    @Volatile
    private var currentPlaybackSpeed: Float = 1.0f

    @Volatile
    private var isWritingPlayback: Boolean = false

    @Volatile
    private var playbackTailUntilMs: Long = 0L

    var onAudioChunkCaptured: ((ByteArray, Float) -> Unit)? = null
    var onMicLevelUpdated: ((Float) -> Unit)? = null
    var onPlaybackStateChanged: ((Boolean) -> Unit)? = null
    var onAudioFocusLost: (() -> Unit)? = null
    var onAudioError: ((String) -> Unit)? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    @SuppressLint("MissingPermission")
    fun startDuplexAudio(
        outputMode: LiveAudioOutputMode,
        playbackSpeed: Float
    ): Result<Unit> = runCatching {
        stopAll()

        currentOutputMode = outputMode
        currentPlaybackSpeed = playbackSpeed.coerceIn(0.85f, 1.35f)
        isMicSendingPaused = false
        isTransientFocusLost = false
        isOsMicSilenced.set(false)
        pendingReopenRecord.set(false)
        playbackQueue = Channel(capacity = 128)

        configureAudioFocusAndRouting(outputMode)

        // 1. Setup 24kHz PCM16 Mono Output Track
        val outMinBuf = AudioTrack.getMinBufferSize(
            GeminiLiveProtocol.OUTPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(GeminiLiveProtocol.OUTPUT_SAMPLE_RATE / 5 * 2)

        val outUsage = if (outputMode == LiveAudioOutputMode.MEDIA_SPEAKER && !hasExternalHeadsetConnected()) {
            AudioAttributes.USAGE_MEDIA
        } else {
            AudioAttributes.USAGE_VOICE_COMMUNICATION
        }

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(outUsage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(GeminiLiveProtocol.OUTPUT_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(outMinBuf * 2)
            .build()

        runCatching {
            if (currentPlaybackSpeed != 1.0f) {
                track.playbackParams = PlaybackParams().apply {
                    speed = currentPlaybackSpeed
                }
            }
        }
        track.play()
        audioTrack = track

        // 2. Setup 16kHz PCM16 Mono Input Recorder (VOICE_COMMUNICATION enables HAL AEC against playback)
        val frameBytes = 1920 // 60ms @ 16kHz * 2 bytes
        val initialRecord = openAndStartAudioRecord(
            frameBytes = frameBytes,
            preferVoiceComm = true
        ) ?: throw IllegalStateException("Microphone AudioRecord failed to initialize on this device.")

        registerRecordingCallback()

        captureJob = engineScope.launch {
            val buffer = ByteArray(frameBytes)
            var activeRecord: AudioRecord = initialRecord
            var lastMeterEmitMs = 0L
            var lastMeterValue = 0f
            var consecutiveZeroFrames = 0
            var reopenAttempts = 0
            var lastReopenMs = 0L

            while (isActive) {
                if (pendingReopenRecord.compareAndSet(true, false)) {
                    val reopened = reopenActiveRecord(
                        frameBytes = frameBytes,
                        preferVoiceComm = true
                    )
                    if (reopened != null) {
                        activeRecord = reopened
                        consecutiveZeroFrames = 0
                    }
                }

                val read = runCatching { activeRecord.read(buffer, 0, buffer.size) }.getOrElse { -1 }
                if (read > 0) {
                    if (isMicSendingPaused || isTransientFocusLost) {
                        consecutiveZeroFrames = 0
                        if (lastMeterValue != 0f) {
                            lastMeterValue = 0f
                            onMicLevelUpdated?.invoke(0f)
                        }
                        continue
                    }

                    val rms = computeNormalizedRms(buffer, read)
                    val now = System.currentTimeMillis()
                    if (rms > 0f) {
                        consecutiveZeroFrames = 0
                        reopenAttempts = 0
                    } else {
                        consecutiveZeroFrames++
                        val hardwareMuted = audioManager.isMicrophoneMute
                        // If Android silently muted our AudioRecord across an app switch (~2.4s exact zeros),
                        // cleanly reopen AudioRecord bound to the active microphone Foreground Service.
                        if (consecutiveZeroFrames >= 40 &&
                            !hardwareMuted &&
                            !isOsMicSilenced.get() &&
                            now - lastReopenMs >= 8_000L &&
                            reopenAttempts < 4
                        ) {
                            lastReopenMs = now
                            reopenAttempts++
                            val reopened = reopenActiveRecord(
                                frameBytes = frameBytes,
                                preferVoiceComm = reopenAttempts % 2 == 1
                            )
                            if (reopened != null) {
                                activeRecord = reopened
                                consecutiveZeroFrames = 0
                                continue
                            }
                        }
                    }

                    if (now - lastMeterEmitMs >= 85L || kotlin.math.abs(rms - lastMeterValue) >= 0.045f) {
                        lastMeterEmitMs = now
                        lastMeterValue = rms
                        onMicLevelUpdated?.invoke(rms)
                    }
                    val outboundSlice = if (read == buffer.size) buffer else buffer.copyOf(read)
                    onAudioChunkCaptured?.invoke(outboundSlice, rms)
                } else if (read < 0) {
                    if (!isActive) break
                    if (reopenAttempts < 4) {
                        reopenAttempts++
                        delay(260L * reopenAttempts)
                        if (!isActive) break
                        val reopened = reopenActiveRecord(
                            frameBytes = frameBytes,
                            preferVoiceComm = reopenAttempts % 2 == 1
                        )
                        if (reopened != null) {
                            activeRecord = reopened
                            consecutiveZeroFrames = 0
                            continue
                        }
                    }
                    onAudioError?.invoke("Microphone stream interrupted (code $read).")
                    break
                }
            }
        }

        playbackJob = engineScope.launch {
            var activeSpeaking = false
            for (pcmChunk in playbackQueue) {
                if (!isActive) break
                isWritingPlayback = true
                if (!activeSpeaking) {
                    activeSpeaking = true
                    onPlaybackStateChanged?.invoke(true)
                }
                val chunkDurationMs = (pcmChunk.size.toLong() * 1000L) /
                    (GeminiLiveProtocol.OUTPUT_SAMPLE_RATE * 2L)
                playbackTailUntilMs = System.currentTimeMillis() + chunkDurationMs + 380L
                val activeTrack = audioTrack ?: continue
                var offset = 0
                while (offset < pcmChunk.size && isActive) {
                    val written = runCatching {
                        activeTrack.write(pcmChunk, offset, pcmChunk.size - offset, AudioTrack.WRITE_BLOCKING)
                    }.getOrElse { -1 }
                    if (written <= 0) break
                    offset += written
                }
                playbackTailUntilMs = System.currentTimeMillis() + 340L
                if (playbackQueue.isEmpty && activeSpeaking) {
                    delay(150L)
                    if (playbackQueue.isEmpty && isActive) {
                        isWritingPlayback = false
                        activeSpeaking = false
                        onPlaybackStateChanged?.invoke(false)
                    }
                }
            }
            isWritingPlayback = false
            if (activeSpeaking) {
                onPlaybackStateChanged?.invoke(false)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openAndStartAudioRecord(
        frameBytes: Int,
        preferVoiceComm: Boolean
    ): AudioRecord? {
        val inMinBuf = AudioRecord.getMinBufferSize(
            GeminiLiveProtocol.INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(frameBytes * 3)

        val sources = if (preferVoiceComm) {
            listOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC)
        } else {
            listOf(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_COMMUNICATION)
        }

        for (src in sources) {
            val candidate = runCatching {
                AudioRecord(
                    src,
                    GeminiLiveProtocol.INPUT_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    inMinBuf
                )
            }.getOrNull() ?: continue

            if (candidate.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { candidate.release() }
                continue
            }

            synchronized(lock) {
                releaseRecordLocked()
                if (AcousticEchoCanceler.isAvailable()) {
                    echoCanceler = runCatching {
                        AcousticEchoCanceler.create(candidate.audioSessionId)?.apply { enabled = true }
                    }.getOrNull()
                }
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = runCatching {
                        NoiseSuppressor.create(candidate.audioSessionId)?.apply { enabled = true }
                    }.getOrNull()
                }
                audioRecord = candidate
                activeRecordSessionId = candidate.audioSessionId
            }

            val started = runCatching {
                candidate.startRecording()
                candidate.recordingState == AudioRecord.RECORDSTATE_RECORDING
            }.getOrDefault(false)

            if (started) {
                return candidate
            }
            synchronized(lock) {
                releaseRecordLocked()
            }
        }
        return null
    }

    private fun reopenActiveRecord(
        frameBytes: Int,
        preferVoiceComm: Boolean
    ): AudioRecord? {
        synchronized(lock) {
            releaseRecordLocked()
        }
        return openAndStartAudioRecord(frameBytes = frameBytes, preferVoiceComm = preferVoiceComm)
    }

    private fun releaseRecordLocked() {
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
        activeRecordSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE
    }

    private fun registerRecordingCallback() {
        unregisterRecordingCallback()
        val cb = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                val sid = activeRecordSessionId
                if (sid == AudioManager.AUDIO_SESSION_ID_GENERATE) return
                val mine = configs.firstOrNull { it.clientAudioSessionId == sid } ?: return
                val silenced = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    mine.isClientSilenced
                } else {
                    false
                }
                val wasSilenced = isOsMicSilenced.getAndSet(silenced)
                if (wasSilenced && !silenced) {
                    pendingReopenRecord.set(true)
                }
            }
        }
        runCatching {
            audioManager.registerAudioRecordingCallback(cb, null)
            recordingCallback = cb
        }
    }

    private fun unregisterRecordingCallback() {
        recordingCallback?.let { cb ->
            runCatching { audioManager.unregisterAudioRecordingCallback(cb) }
        }
        recordingCallback = null
    }

    fun isPlaybackOrTailActive(): Boolean {
        return isWritingPlayback || System.currentTimeMillis() < playbackTailUntilMs
    }

    fun setMicPaused(paused: Boolean) {
        val changed = isMicSendingPaused != paused
        isMicSendingPaused = paused
        if (paused && changed) {
            onMicLevelUpdated?.invoke(0f)
        }
    }

    fun updateOutputMode(mode: LiveAudioOutputMode) {
        currentOutputMode = mode
        runCatching { applyAudioRouting(mode) }
    }

    fun enqueuePlaybackPcm(pcmBytes: ByteArray) {
        if (pcmBytes.isEmpty()) return
        playbackTailUntilMs = System.currentTimeMillis() + 500L
        playbackQueue.trySend(pcmBytes)
    }

    fun flushPlayback() {
        while (playbackQueue.tryReceive().isSuccess) {
            // Drain pending buffered speech immediately for barge-in
        }
        isWritingPlayback = false
        playbackTailUntilMs = 0L
        synchronized(lock) {
            runCatching {
                audioTrack?.let { track ->
                    if (track.state == AudioTrack.STATE_INITIALIZED) {
                        track.pause()
                        track.flush()
                        track.play()
                    }
                }
            }
        }
        onPlaybackStateChanged?.invoke(false)
    }

    fun stopAll() {
        unregisterRecordingCallback()
        captureJob?.cancel()
        captureJob = null
        playbackJob?.cancel()
        playbackJob = null
        isTransientFocusLost = false
        isOsMicSilenced.set(false)
        pendingReopenRecord.set(false)

        while (playbackQueue.tryReceive().isSuccess) {
            // Drain
        }
        playbackQueue.close()

        synchronized(lock) {
            releaseRecordLocked()

            runCatching {
                audioTrack?.pause()
                audioTrack?.flush()
                audioTrack?.stop()
                audioTrack?.release()
            }
            audioTrack = null
        }

        onMicLevelUpdated?.invoke(0f)
        onPlaybackStateChanged?.invoke(false)
        restoreAudioFocusAndRouting()
    }

    private fun configureAudioFocusAndRouting(outputMode: LiveAudioOutputMode) {
        previousAudioMode = audioManager.mode
        @Suppress("DEPRECATION")
        previousSpeakerphoneOn = audioManager.isSpeakerphoneOn

        val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> {
                        // Permanent focus loss (e.g. phone call / music player started)
                        isTransientFocusLost = false
                        onAudioFocusLost?.invoke()
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                        // Brief focus interruption (e.g. opening WhatsApp or notification chime):
                        // hold mic briefly without pausing/killing Skydive, then auto-resume on GAIN.
                        isTransientFocusLost = true
                    }
                    AudioManager.AUDIOFOCUS_GAIN,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK -> {
                        val wasTransient = isTransientFocusLost
                        isTransientFocusLost = false
                        if (wasTransient) {
                            runCatching {
                                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                                applyAudioRouting(currentOutputMode)
                            }
                            pendingReopenRecord.set(true)
                        }
                    }
                }
            }
            .build()

        audioFocusRequest = focusReq
        audioManager.requestAudioFocus(focusReq)
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        applyAudioRouting(outputMode)
    }

    private fun applyAudioRouting(outputMode: LiveAudioOutputMode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val devices = audioManager.availableCommunicationDevices
            val targetDevice = when (outputMode) {
                LiveAudioOutputMode.MEDIA_SPEAKER -> {
                    devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                }
                LiveAudioOutputMode.HEADSET_PRIORITY -> {
                    findPreferredHeadset(devices)
                        ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                }
                LiveAudioOutputMode.AUTO_SPEAKER -> {
                    findPreferredHeadset(devices)
                        ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                }
            }
            if (targetDevice != null) {
                audioManager.setCommunicationDevice(targetDevice)
            } else {
                audioManager.clearCommunicationDevice()
            }
        } else {
            @Suppress("DEPRECATION")
            val hasHeadset = hasExternalHeadsetConnected()
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = when (outputMode) {
                LiveAudioOutputMode.MEDIA_SPEAKER -> true
                LiveAudioOutputMode.HEADSET_PRIORITY -> false
                LiveAudioOutputMode.AUTO_SPEAKER -> !hasHeadset
            }
        }
    }

    private fun findPreferredHeadset(devices: List<AudioDeviceInfo>): AudioDeviceInfo? {
        val priorityTypes = listOf(
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        )
        for (type in priorityTypes) {
            val match = devices.firstOrNull { it.type == type }
            if (match != null) return match
        }
        return null
    }

    fun hasExternalHeadsetConnected(): Boolean {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { device ->
            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                device.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
    }

    private fun restoreAudioFocusAndRouting() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = previousSpeakerphoneOn
            }
            audioManager.mode = previousAudioMode
            audioFocusRequest?.let { req ->
                audioManager.abandonAudioFocusRequest(req)
            }
            audioFocusRequest = null
        }
    }

    companion object {
        fun computeNormalizedRms(pcm16Le: ByteArray, byteLength: Int = pcm16Le.size): Float {
            if (byteLength < 2) return 0f
            var sumSq = 0.0
            var sampleCount = 0
            var i = 0
            while (i + 1 < byteLength) {
                val lo = pcm16Le[i].toInt() and 0xFF
                val hi = pcm16Le[i + 1].toInt()
                val sample = (hi shl 8) or lo
                val normalized = sample / 32768.0
                sumSq += normalized * normalized
                sampleCount++
                i += 2
            }
            if (sampleCount == 0) return 0f
            val rms = sqrt(sumSq / sampleCount).toFloat()
            return (rms * 4.2f).coerceIn(0f, 1f)
        }
    }
}
