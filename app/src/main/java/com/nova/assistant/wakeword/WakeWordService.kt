package com.nova.assistant.wakeword

import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.Process
import androidx.core.app.ServiceCompat
import com.nova.assistant.NovaApplication
import com.nova.assistant.util.PermissionHelper
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Dedicated battery-conscious Android Foreground Service (`foregroundServiceType="microphone"`)
 * for continuous offline wake-word standby ("Hey Nova") via `SherpaOnnxWakeWordEngine`.
 *
 * Strictly releases `AudioRecord` BEFORE handing off the microphone to `GeminiLiveVoiceProvider`
 * so the two systems never compete for hardware audio capture.
 */
class WakeWordService : Service() {

    private val captureLifecycleMutex = Mutex()
    private val serviceExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        shouldCapture.set(false)
        if (::wakeWordManager.isInitialized) {
            wakeWordManager.onServiceError(
                throwable.localizedMessage ?: "Unexpected error in wake-word standby service."
            )
        }
        runCatching { stopSelf() }
    }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + serviceExceptionHandler)
    private val engineLock = Any()
    private val recordLock = Any()

    private lateinit var notificationManager: WakeWordNotificationManager
    private lateinit var wakeWordManager: WakeWordManager
    private lateinit var engine: WakeWordEngine

    private var captureThread: Thread? = null
    private var captureLatch: CountDownLatch? = null
    private var audioRecord: AudioRecord? = null
    private var statusObserverJob: Job? = null
    private val shouldCapture = AtomicBoolean(false)

    @Volatile
    private var activeSettings: WakeWordSettings = WakeWordSettings()

    override fun onCreate() {
        super.onCreate()
        activeInstance.set(this)
        notificationManager = WakeWordNotificationManager(this)
        val coordinator = (application as NovaApplication).coordinator
        wakeWordManager = coordinator.wakeWordManager
        engine = wakeWordManager.wakeWordEngine

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }

        val initialSnapshot = wakeWordManager.status.value.copy(serviceRunning = true)
        runCatching {
            ServiceCompat.startForeground(
                this,
                WakeWordNotificationManager.NOTIFICATION_ID,
                notificationManager.buildNotification(initialSnapshot),
                fgsType
            )
        }.onFailure { err ->
            wakeWordManager.onServiceError(
                "Android blocked starting the microphone service in the background: ${err.localizedMessage ?: "foreground launch required"}."
            )
            stopSelf()
            return
        }

        wakeWordManager.onServiceBound(this)
        statusObserverJob = serviceScope.launch {
            wakeWordManager.status.collectLatest { snapshot ->
                if (snapshot.serviceRunning) {
                    notificationManager.updateNotification(snapshot)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_STANDBY -> {
                WakeWordBootGuard.markCleared(this)
                serviceScope.launch {
                    wakeWordManager.disableWakeWordStandby()
                }
                stopStandbyInternal(clearStateToDisabled = true)
                return START_NOT_STICKY
            }

            ACTION_PAUSE_MIC -> {
                serviceScope.launch {
                    captureLifecycleMutex.withLock {
                        pauseCaptureBlocking()
                    }
                }
            }

            ACTION_RESUME_STANDBY -> {
                startOrResumeCapture()
            }

            else -> {
                startOrResumeCapture()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        statusObserverJob?.cancel()
        statusObserverJob = null
        pauseCaptureBlocking()
        synchronized(engineLock) {
            runCatching { engine.release() }
        }
        WakeWordBootGuard.markCleared(this)
        if (::wakeWordManager.isInitialized) {
            wakeWordManager.onServiceUnbound(this)
        }
        activeInstance.compareAndSet(this, null)
        serviceScope.cancel()
        super.onDestroy()
    }

    fun startOrResumeCapture() {
        if (!PermissionHelper.isMicrophoneGranted(this)) {
            wakeWordManager.onServiceError("Microphone permission is required for \"Hey Nova\" standby listening.")
            stopSelf()
            return
        }

        serviceScope.launch {
            captureLifecycleMutex.withLock {
                WakeWordBootGuard.markAttemptStarted(this@WakeWordService)
                val latestSettings = wakeWordManager.currentSettings()
                activeSettings = latestSettings
                wakeWordManager.audioProcessor.updateSettings(
                    sensitivity = latestSettings.sensitivity,
                    cooldownMs = latestSettings.cooldownMs
                )

                // Ensure any previous AudioRecord loop is completely torn down first
                pauseCaptureBlocking()

                val needsInit = synchronized(engineLock) { !engine.isInitialized() }
                val initResult = if (needsInit) {
                    engine.initialize(latestSettings)
                } else {
                    Result.success(Unit)
                }

                if (initResult.isFailure) {
                    val msg = initResult.exceptionOrNull()?.localizedMessage
                        ?: "Failed to initialize offline wake-word engine."
                    wakeWordManager.onServiceError(msg)
                    return@withLock
                }

                startCaptureThread(latestSettings)
            }
        }
    }

    fun reinitializeEngineForSettings(newSettings: WakeWordSettings) {
        activeSettings = newSettings
        wakeWordManager.audioProcessor.updateSettings(
            sensitivity = newSettings.sensitivity,
            cooldownMs = newSettings.cooldownMs
        )
        if (!shouldCapture.get()) {
            synchronized(engineLock) {
                runCatching { engine.release() }
            }
            return
        }
        serviceScope.launch {
            captureLifecycleMutex.withLock {
                WakeWordBootGuard.markAttemptStarted(this@WakeWordService)
                pauseCaptureBlocking()
                val initResult = engine.initialize(newSettings)
                if (initResult.isFailure) {
                    val msg = initResult.exceptionOrNull()?.localizedMessage
                        ?: "Could not apply new wake-word sensitivity."
                    wakeWordManager.onServiceError(msg)
                    return@withLock
                }
                if (wakeWordManager.status.value.state in setOf(
                        WakeWordState.STARTING,
                        WakeWordState.LISTENING,
                        WakeWordState.RETURNING_TO_STANDBY
                    )
                ) {
                    startCaptureThread(newSettings)
                } else {
                    WakeWordBootGuard.markCleared(this@WakeWordService)
                }
            }
        }
    }

    /**
     * Stops the capture thread and releases Android `AudioRecord` synchronously BEFORE returning
     * so `AndroidLiveAudioEngine` never hits a busy mic hardware conflict.
     */
    fun pauseCaptureBlocking() {
        shouldCapture.set(false)
        synchronized(recordLock) {
            runCatching { audioRecord?.stop() }
        }
        val thread = captureThread
        val latch = captureLatch
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching {
                latch?.await(900L, TimeUnit.MILLISECONDS)
                thread.join(250L)
            }
        }
        synchronized(recordLock) {
            runCatching {
                audioRecord?.stop()
                audioRecord?.release()
            }
            audioRecord = null
        }
        captureThread = null
        captureLatch = null
        if (::wakeWordManager.isInitialized) {
            wakeWordManager.markMicHardwareReleased(true)
        }
    }

    private fun stopStandbyInternal(clearStateToDisabled: Boolean) {
        pauseCaptureBlocking()
        WakeWordBootGuard.markCleared(this)
        if (clearStateToDisabled) {
            wakeWordManager.onServiceStoppedCleanly()
        }
        stopSelf()
    }

    @SuppressLint("MissingPermission")
    private fun startCaptureThread(settings: WakeWordSettings) {
        if (shouldCapture.get()) return
        shouldCapture.set(true)
        val doneLatch = CountDownLatch(1)
        captureLatch = doneLatch

        val worker = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            var cleanupRecord: AudioRecord? = null
            try {
                val frameSamples = WakeWordAudioProcessor.FRAME_SAMPLES
                val frameBytes = frameSamples * 2
                val minBufBytes = AudioRecord.getMinBufferSize(
                    WakeWordAudioProcessor.SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(frameBytes * 3)

                val createdRecord = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    WakeWordAudioProcessor.SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBufBytes
                )
                if (createdRecord.state != AudioRecord.STATE_INITIALIZED) {
                    createdRecord.release()
                    shouldCapture.set(false)
                    wakeWordManager.markMicHardwareReleased(true)
                    wakeWordManager.onServiceError("Standby microphone failed to initialize (in use by another app).")
                    return@Thread
                }

                cleanupRecord = createdRecord
                synchronized(recordLock) {
                    audioRecord = createdRecord
                }
                wakeWordManager.markMicHardwareReleased(false)
                wakeWordManager.audioProcessor.resetAudioGate()
                synchronized(engineLock) {
                    engine.resetStream()
                }
                createdRecord.startRecording()
                wakeWordManager.onStandbyListeningActive(settings.wakePhrase)

                // Reused fixed buffers -> zero allocations inside capture loop
                val pcmShortBuffer = ShortArray(frameSamples)
                val normalizedFloatBuffer = FloatArray(frameSamples)
                val processor = wakeWordManager.audioProcessor
                val loopStartedAtMs = System.currentTimeMillis()
                var healthyConfirmed = false

                while (shouldCapture.get()) {
                    val read = createdRecord.read(pcmShortBuffer, 0, frameSamples, AudioRecord.READ_BLOCKING)
                    if (!shouldCapture.get()) break

                    if (read > 0) {
                        val nowMs = System.currentTimeMillis()
                        if (!healthyConfirmed && nowMs - loopStartedAtMs >= 2_500L) {
                            healthyConfirmed = true
                            WakeWordBootGuard.markHealthy(this@WakeWordService)
                        }

                        val rms = processor.normalizePcm16(pcmShortBuffer, read, normalizedFloatBuffer)
                        if (!processor.shouldProcessFrame(rms, nowMs)) {
                            continue
                        }

                        val slice = if (read == frameSamples) {
                            normalizedFloatBuffer
                        } else {
                            normalizedFloatBuffer.copyOf(read)
                        }

                        val detected = synchronized(engineLock) {
                            engine.processPcmFrame(slice, WakeWordAudioProcessor.SAMPLE_RATE_HZ)
                        }

                        if (detected != null && processor.shouldAcceptDetection(detected, nowMs)) {
                            WakeWordBootGuard.markHealthy(this@WakeWordService)
                            processor.recordAcceptedDetection(nowMs)
                            shouldCapture.set(false)
                            synchronized(recordLock) {
                                runCatching {
                                    createdRecord.stop()
                                    createdRecord.release()
                                }
                                if (audioRecord === createdRecord) {
                                    audioRecord = null
                                }
                            }
                            cleanupRecord = null
                            wakeWordManager.markMicHardwareReleased(true)
                            wakeWordManager.onWakePhraseDetected(
                                detectedPhrase = detected,
                                detectedAtMs = nowMs
                            )
                            break
                        }
                    } else if (read < 0) {
                        shouldCapture.set(false)
                        wakeWordManager.onServiceError("Microphone stream interrupted (code $read).")
                        break
                    }
                }
            } catch (t: Throwable) {
                if (shouldCapture.get()) {
                    wakeWordManager.onServiceError(
                        t.localizedMessage ?: "Unexpected error in wake-word microphone listener."
                    )
                }
            } finally {
                shouldCapture.set(false)
                synchronized(recordLock) {
                    cleanupRecord?.let { rec ->
                        runCatching {
                            rec.stop()
                            rec.release()
                        }
                        if (audioRecord === rec) {
                            audioRecord = null
                        }
                    }
                }
                wakeWordManager.markMicHardwareReleased(true)
                doneLatch.countDown()
            }
        }, "NovaWakeWordThread")

        captureThread = worker
        worker.start()
    }

    companion object {
        const val ACTION_START_STANDBY = "com.nova.assistant.wakeword.START"
        const val ACTION_STOP_STANDBY = "com.nova.assistant.wakeword.STOP"
        const val ACTION_PAUSE_MIC = "com.nova.assistant.wakeword.PAUSE_MIC"
        const val ACTION_RESUME_STANDBY = "com.nova.assistant.wakeword.RESUME"

        private val activeInstance = AtomicReference<WakeWordService?>(null)

        fun getActiveService(): WakeWordService? = activeInstance.get()

        fun startStandby(context: Context): Result<Unit> = runCatching {
            val intent = Intent(context, WakeWordService::class.java).apply {
                action = ACTION_START_STANDBY
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    context.startForegroundService(intent)
                } catch (e: ForegroundServiceStartNotAllowedException) {
                    throw IllegalStateException(
                        "Android requires Nova to be opened in the foreground before starting always-ready microphone standby.",
                        e
                    )
                }
            } else {
                context.startForegroundService(intent)
            }
        }

        fun stopStandby(context: Context) {
            WakeWordBootGuard.markCleared(context)
            activeInstance.get()?.pauseCaptureBlocking()
            context.stopService(Intent(context, WakeWordService::class.java))
        }
    }
}
