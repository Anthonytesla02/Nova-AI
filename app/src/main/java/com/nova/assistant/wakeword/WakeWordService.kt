package com.nova.assistant.wakeword

import android.annotation.SuppressLint
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.nova.assistant.NovaApplication
import com.nova.assistant.util.PermissionHelper
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Dedicated battery-conscious Android Foreground Service (`foregroundServiceType="microphone"`)
 * for continuous offline wake-word standby ("Hey Nova") via `SherpaOnnxWakeWordEngine`.
 *
 * Engineered to survive hours of deep sleep & aggressive OEM killers:
 * - Heartbeat watchdog detects stalled `AudioRecord.read()` calls or dead/flat-noise audio HALs
 * - Listens to Doze exit (`ACTION_DEVICE_IDLE_MODE_CHANGED`), `ACTION_SCREEN_ON`, and `ACTION_USER_PRESENT`
 * - Feeds 300ms pre-roll onset audio so the quiet "Hey" syllable is never clipped after long silence
 * - Alternates between `VOICE_RECOGNITION` and `MIC` AudioSource if OEM Doze silences one source
 * - Protects ONLY native ONNX model loading with `WakeWordBootGuard` so transient background kills
 *   never permanently disable wake-word standby.
 */
class WakeWordService : Service() {

    private val captureLifecycleMutex = Mutex()
    private val serviceExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        shouldCapture.set(false)
        releaseCaptureWakeLock()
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
    private val wakeLockGuard = Any()

    private lateinit var notificationManager: WakeWordNotificationManager
    private lateinit var wakeWordManager: WakeWordManager
    private lateinit var engine: WakeWordEngine
    private var audioManager: AudioManager? = null
    private var powerManager: PowerManager? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var captureThread: Thread? = null
    private var captureLatch: CountDownLatch? = null
    private var audioRecord: AudioRecord? = null
    private var statusObserverJob: Job? = null
    private var recoveryJob: Job? = null
    private var watchdogJob: Job? = null
    private var screenWakeReceiver: BroadcastReceiver? = null
    private var audioRecordingCallback: AudioManager.AudioRecordingCallback? = null

    private val shouldCapture = AtomicBoolean(false)
    private val intentionalStop = AtomicBoolean(false)
    private val isOsMicSilenced = AtomicBoolean(false)
    private val latestConsecutiveFlatFrames = AtomicInteger(0)
    private val lastAudioReadAtMs = AtomicLong(0L)
    private val lastLiveAudioEnergyAtMs = AtomicLong(0L)

    @Volatile
    private var activeAudioSessionId: Int = AudioManager.AUDIO_SESSION_ID_GENERATE

    @Volatile
    private var recoveryAttemptCount: Int = 0

    @Volatile
    private var preferFallbackMicSource: Boolean = false

    @Volatile
    private var lastSilenceRefreshMs: Long = 0L

    @Volatile
    private var activeSettings: WakeWordSettings = WakeWordSettings()

    override fun onCreate() {
        super.onCreate()
        activeInstance.set(this)
        notificationManager = WakeWordNotificationManager(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val coordinator = (application as NovaApplication).coordinator
        wakeWordManager = coordinator.wakeWordManager
        engine = wakeWordManager.wakeWordEngine

        val initialSnapshot = wakeWordManager.status.value.copy(serviceRunning = true)
        if (!promoteForeground(initialSnapshot)) {
            wakeWordManager.onServiceError(
                "Android blocked starting the microphone service in the background: open Nova once to re-arm."
            )
            stopSelf()
            return
        }

        registerRecordingCallback()
        registerScreenAndDozeReceiver()
        wakeWordManager.onServiceBound(this)
        statusObserverJob = serviceScope.launch {
            wakeWordManager.status.collectLatest { snapshot ->
                if (snapshot.serviceRunning) {
                    notificationManager.updateNotification(snapshot)
                }
            }
        }
        startHeartbeatWatchdog()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Re-assert foreground promotion on every start command (including Android 14+ sleep handoff)
        promoteForeground(wakeWordManager.status.value.copy(serviceRunning = true))

        when (intent?.action) {
            ACTION_STOP_STANDBY -> {
                intentionalStop.set(true)
                recoveryJob?.cancel()
                WakeWordKeepaliveReceiver.cancelNextPing(this)
                WakeWordBootGuard.markCleared(this)
                serviceScope.launch {
                    wakeWordManager.disableWakeWordStandby()
                }
                stopStandbyInternal(clearStateToDisabled = true)
                return START_NOT_STICKY
            }

            ACTION_PREPARE_STANDBY_PAUSED,
            ACTION_PAUSE_MIC -> {
                intentionalStop.set(true)
                recoveryJob?.cancel()
                serviceScope.launch {
                    captureLifecycleMutex.withLock {
                        pauseCaptureInternal(markIntentional = true)
                    }
                }
                return START_STICKY
            }

            ACTION_RESUME_STANDBY,
            ACTION_START_STANDBY -> {
                intentionalStop.set(false)
                recoveryAttemptCount = 0
                WakeWordKeepaliveReceiver.scheduleNextPing(this)
                startOrResumeCapture(forceReopen = false)
            }

            null -> {
                // System restarted service after memory/idle trim: verify settings before capturing
                intentionalStop.set(false)
                serviceScope.launch {
                    val persisted = wakeWordManager.awaitLatestSettings()
                    if (!persisted.enabled || !PermissionHelper.isMicrophoneGranted(this@WakeWordService)) {
                        stopStandbyInternal(clearStateToDisabled = true)
                    } else {
                        startOrResumeCapture(forceReopen = true)
                    }
                }
            }

            else -> {
                intentionalStop.set(false)
                startOrResumeCapture(forceReopen = false)
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        intentionalStop.set(true)
        watchdogJob?.cancel()
        watchdogJob = null
        recoveryJob?.cancel()
        recoveryJob = null
        statusObserverJob?.cancel()
        statusObserverJob = null
        unregisterRecordingCallback()
        unregisterScreenAndDozeReceiver()
        pauseCaptureInternal(markIntentional = true)
        releaseCaptureWakeLock()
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

    private fun promoteForeground(snapshot: WakeWordStatusSnapshot): Boolean {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        return runCatching {
            ServiceCompat.startForeground(
                this,
                WakeWordNotificationManager.NOTIFICATION_ID,
                notificationManager.buildNotification(snapshot),
                fgsType
            )
            true
        }.getOrElse { false }
    }

    fun isActivelyCapturing(): Boolean {
        val rec = synchronized(recordLock) { audioRecord }
        return shouldCapture.get() &&
            captureThread?.isAlive == true &&
            rec?.recordingState == AudioRecord.RECORDSTATE_RECORDING
    }

    fun isAudioStreamStaleOrSilenced(): Boolean {
        val lastRead = lastAudioReadAtMs.get()
        val readStalled = shouldCapture.get() &&
            lastRead > 0L &&
            (System.currentTimeMillis() - lastRead) > STALL_TIMEOUT_MS
        return readStalled || isOsMicSilenced.get() || latestConsecutiveFlatFrames.get() >= 50
    }

    fun needsPostSleepRefresh(): Boolean {
        val lastEnergy = lastLiveAudioEnergyAtMs.get()
        return isAudioStreamStaleOrSilenced() ||
            (lastEnergy > 0L && System.currentTimeMillis() - lastEnergy > POST_SLEEP_IDLE_MS)
    }

    fun refreshCaptureInForeground() {
        intentionalStop.set(false)
        recoveryJob?.cancel()
        recoveryAttemptCount = 0
        preferFallbackMicSource = false
        isOsMicSilenced.set(false)
        latestConsecutiveFlatFrames.set(0)
        startOrResumeCapture(forceReopen = true)
    }

    fun startOrResumeCapture(forceReopen: Boolean = false) {
        if (!PermissionHelper.isMicrophoneGranted(this)) {
            wakeWordManager.onServiceError("Microphone permission is required for \"Hey Nova\" standby listening.")
            stopSelf()
            return
        }

        intentionalStop.set(false)
        recoveryJob?.cancel()

        serviceScope.launch {
            captureLifecycleMutex.withLock {
                if (intentionalStop.get()) return@withLock

                val latestSettings = wakeWordManager.awaitLatestSettings()
                if (!latestSettings.enabled) {
                    stopStandbyInternal(clearStateToDisabled = true)
                    return@withLock
                }

                if (!forceReopen && isActivelyCapturing() && !isAudioStreamStaleOrSilenced()) {
                    wakeWordManager.onStandbyListeningActive(latestSettings.wakePhrase)
                    return@withLock
                }

                activeSettings = latestSettings
                wakeWordManager.audioProcessor.updateSettings(
                    sensitivity = latestSettings.sensitivity,
                    cooldownMs = latestSettings.cooldownMs
                )

                // Ensure any previous AudioRecord loop is completely torn down first
                pauseCaptureInternal(markIntentional = false)
                if (intentionalStop.get()) return@withLock

                val needsInit = synchronized(engineLock) { !engine.isInitialized() }
                if (needsInit) {
                    // Only native ONNX model initialization uses BootGuard crash-loop protection
                    WakeWordBootGuard.markAttemptStarted(this@WakeWordService)
                    val initResult = engine.initialize(latestSettings)
                    if (initResult.isFailure) {
                        val msg = initResult.exceptionOrNull()?.localizedMessage
                            ?: "Failed to initialize offline wake-word engine."
                        wakeWordManager.onServiceError(msg)
                        return@withLock
                    }
                    WakeWordBootGuard.markHealthy(this@WakeWordService)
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
                pauseCaptureInternal(markIntentional = false)
                val initResult = engine.initialize(newSettings)
                if (initResult.isFailure) {
                    val msg = initResult.exceptionOrNull()?.localizedMessage
                        ?: "Could not apply new wake-word sensitivity."
                    wakeWordManager.onServiceError(msg)
                    return@withLock
                }
                WakeWordBootGuard.markHealthy(this@WakeWordService)
                if (wakeWordManager.shouldStandbyBeActive()) {
                    startCaptureThread(newSettings)
                }
            }
        }
    }

    /**
     * Stops the capture thread and releases Android `AudioRecord` synchronously BEFORE returning
     * so `AndroidLiveAudioEngine` never hits a busy mic hardware conflict.
     */
    fun pauseCaptureBlocking() {
        pauseCaptureInternal(markIntentional = true)
    }

    private fun pauseCaptureInternal(markIntentional: Boolean) {
        if (markIntentional) {
            intentionalStop.set(true)
            recoveryJob?.cancel()
        }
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
        activeAudioSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE
        captureThread = null
        captureLatch = null
        lastAudioReadAtMs.set(0L)
        releaseCaptureWakeLock()
        if (::wakeWordManager.isInitialized) {
            wakeWordManager.markMicHardwareReleased(true)
        }
    }

    private fun stopStandbyInternal(clearStateToDisabled: Boolean) {
        pauseCaptureInternal(markIntentional = true)
        WakeWordBootGuard.markCleared(this)
        if (clearStateToDisabled && ::wakeWordManager.isInitialized) {
            wakeWordManager.onServiceStoppedCleanly()
        }
        stopSelf()
    }

    private fun startHeartbeatWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = serviceScope.launch {
            while (isActive) {
                delay(WATCHDOG_INTERVAL_MS)
                if (intentionalStop.get() || !::wakeWordManager.isInitialized) continue
                if (!wakeWordManager.shouldStandbyBeActive()) continue

                val activelyCapturing = isActivelyCapturing()
                val staleOrSilenced = isAudioStreamStaleOrSilenced()

                if (!activelyCapturing) {
                    if (recoveryJob?.isActive != true) {
                        startOrResumeCapture(forceReopen = true)
                    }
                } else if (staleOrSilenced && !isOsMicSilenced.get()) {
                    val now = System.currentTimeMillis()
                    if (now - lastSilenceRefreshMs >= 20_000L) {
                        lastSilenceRefreshMs = now
                        preferFallbackMicSource = !preferFallbackMicSource
                        startOrResumeCapture(forceReopen = true)
                    }
                }
            }
        }
    }

    private fun requestCaptureRefresh(reason: String) {
        if (intentionalStop.get() || !wakeWordManager.shouldStandbyBeActive()) return
        recoveryJob?.cancel()
        recoveryJob = serviceScope.launch {
            delay(320L)
            if (!intentionalStop.get() && wakeWordManager.shouldStandbyBeActive()) {
                startOrResumeCapture(forceReopen = true)
            }
        }
    }

    private fun scheduleRecovery(reason: String) {
        if (intentionalStop.get() || !wakeWordManager.shouldStandbyBeActive()) return
        if (!PermissionHelper.isMicrophoneGranted(this)) {
            wakeWordManager.onServiceError("Microphone permission revoked.")
            stopSelf()
            return
        }

        val attempt = ++recoveryAttemptCount
        // Alternate audio source on even attempts in case OEM Doze silenced VOICE_RECOGNITION
        preferFallbackMicSource = (attempt % 2 == 0)

        val delayMs = when (attempt) {
            1 -> 900L
            2 -> 2_000L
            3 -> 4_000L
            else -> 8_000L
        }

        // Keep state in STARTING (not sticky ERROR) so background self-healing keeps retrying seamlessly
        if (isOsMicSilenced.get()) {
            wakeWordManager.onStreamTemporarilyInterrupted(
                message = "Microphone paused while another app uses it — resuming automatically.",
                isSilencedByOtherApp = true
            )
        } else {
            wakeWordManager.onStreamTemporarilyInterrupted(
                message = "Refreshing \"${activeSettings.wakePhrase}\" listener ($reason)...",
                isSilencedByOtherApp = false
            )
        }

        recoveryJob?.cancel()
        recoveryJob = serviceScope.launch {
            delay(delayMs)
            if (!intentionalStop.get() && wakeWordManager.shouldStandbyBeActive() && !isActivelyCapturing()) {
                startOrResumeCapture(forceReopen = true)
            }
        }
    }

    private fun registerRecordingCallback() {
        val am = audioManager ?: return
        val callback = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                val mySessionId = activeAudioSessionId
                if (mySessionId == AudioManager.AUDIO_SESSION_ID_GENERATE) return
                val mine = configs.firstOrNull { it.clientAudioSessionId == mySessionId } ?: return
                val silenced = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    mine.isClientSilenced
                } else {
                    false
                }
                val wasSilenced = isOsMicSilenced.getAndSet(silenced)
                if (!wasSilenced && silenced) {
                    if (!intentionalStop.get() && wakeWordManager.shouldStandbyBeActive()) {
                        wakeWordManager.onStreamTemporarilyInterrupted(
                            message = "Microphone paused while another app uses it — will resume automatically.",
                            isSilencedByOtherApp = true
                        )
                    }
                } else if (wasSilenced && !silenced) {
                    latestConsecutiveFlatFrames.set(0)
                    recoveryAttemptCount = 0
                    requestCaptureRefresh("system_unsilenced")
                }
            }
        }
        runCatching {
            am.registerAudioRecordingCallback(callback, null)
            audioRecordingCallback = callback
        }
    }

    private fun unregisterRecordingCallback() {
        val am = audioManager ?: return
        audioRecordingCallback?.let { cb ->
            runCatching { am.unregisterAudioRecordingCallback(cb) }
        }
        audioRecordingCallback = null
    }

    private fun registerScreenAndDozeReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                val isWakeEvent = action == Intent.ACTION_SCREEN_ON ||
                    action == Intent.ACTION_USER_PRESENT ||
                    (action == PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED && powerManager?.isDeviceIdleMode == false)

                if (isWakeEvent && !intentionalStop.get() && ::wakeWordManager.isInitialized && wakeWordManager.shouldStandbyBeActive()) {
                    if (!isActivelyCapturing() || needsPostSleepRefresh()) {
                        refreshCaptureInForeground()
                    } else {
                        // Even if AudioRecord is running, reset Zipformer stream cleanly on phone wake
                        // so hours of ambient drift cannot degrade first-try "Hey Nova" accuracy.
                        synchronized(engineLock) {
                            engine.resetStream()
                        }
                        wakeWordManager.audioProcessor.resetAudioGate()
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            screenWakeReceiver = receiver
        }
    }

    private fun unregisterScreenAndDozeReceiver() {
        screenWakeReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        screenWakeReceiver = null
    }

    private fun acquireCaptureWakeLock() {
        synchronized(wakeLockGuard) {
            runCatching {
                val lock = wakeLock ?: powerManager?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "Nova:WakeWordStandby"
                )?.apply {
                    setReferenceCounted(false)
                }.also { wakeLock = it }
                if (lock != null && !lock.isHeld) {
                    lock.acquire()
                }
            }
        }
    }

    private fun releaseCaptureWakeLock() {
        synchronized(wakeLockGuard) {
            runCatching {
                if (wakeLock?.isHeld == true) {
                    wakeLock?.release()
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createStandbyAudioRecord(minBufBytes: Int): AudioRecord? {
        val sources = if (preferFallbackMicSource) {
            listOf(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_RECOGNITION)
        } else {
            listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
        }
        for (src in sources) {
            val candidate = runCatching {
                AudioRecord(
                    src,
                    WakeWordAudioProcessor.SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBufBytes
                )
            }.getOrNull() ?: continue
            if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            }
            runCatching { candidate.release() }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun startCaptureThread(settings: WakeWordSettings) {
        if (shouldCapture.get()) return
        shouldCapture.set(true)
        latestConsecutiveFlatFrames.set(0)
        val nowStart = System.currentTimeMillis()
        lastAudioReadAtMs.set(nowStart)
        lastLiveAudioEnergyAtMs.set(nowStart)
        val doneLatch = CountDownLatch(1)
        captureLatch = doneLatch

        val worker = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            var cleanupRecord: AudioRecord? = null
            var recoveryReason: String? = null
            try {
                val frameSamples = WakeWordAudioProcessor.FRAME_SAMPLES
                val frameBytes = frameSamples * 2
                val minBufBytes = AudioRecord.getMinBufferSize(
                    WakeWordAudioProcessor.SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(frameBytes * 3)

                val createdRecord = createStandbyAudioRecord(minBufBytes)
                if (createdRecord == null) {
                    shouldCapture.set(false)
                    wakeWordManager.markMicHardwareReleased(true)
                    recoveryReason = "Standby microphone busy (used by another app)"
                    return@Thread
                }

                cleanupRecord = createdRecord
                synchronized(recordLock) {
                    audioRecord = createdRecord
                }
                activeAudioSessionId = createdRecord.audioSessionId
                wakeWordManager.markMicHardwareReleased(false)
                wakeWordManager.audioProcessor.resetAudioGate()
                synchronized(engineLock) {
                    engine.resetStream()
                }

                acquireCaptureWakeLock()
                createdRecord.startRecording()
                wakeWordManager.onStandbyListeningActive(settings.wakePhrase)

                // Reused fixed buffers -> zero allocations inside capture loop
                val pcmShortBuffer = ShortArray(frameSamples)
                val normalizedFloatBuffer = FloatArray(frameSamples)
                val processor = wakeWordManager.audioProcessor
                val loopStartedAtMs = System.currentTimeMillis()
                var healthyConfirmed = false
                var consecutiveZeroReads = 0
                var consecutiveFlatFrames = 0

                while (shouldCapture.get()) {
                    val read = createdRecord.read(pcmShortBuffer, 0, frameSamples, AudioRecord.READ_BLOCKING)
                    val nowMs = System.currentTimeMillis()
                    lastAudioReadAtMs.set(nowMs)
                    if (!shouldCapture.get()) break

                    if (read > 0) {
                        consecutiveZeroReads = 0
                        if (!healthyConfirmed && nowMs - loopStartedAtMs >= 2_000L) {
                            healthyConfirmed = true
                            WakeWordBootGuard.markHealthy(this@WakeWordService)
                        }

                        val rms = processor.normalizePcm16(pcmShortBuffer, read, normalizedFloatBuffer)
                        // Real microphones always have >0.00005 ambient thermal noise; exact 0 or ultra-flat
                        // 1-LSB digital dither sustained for 15s indicates OEM Doze silenced the Audio HAL.
                        if (rms > FLAT_SILENCE_RMS_THRESHOLD) {
                            consecutiveFlatFrames = 0
                            latestConsecutiveFlatFrames.set(0)
                            lastLiveAudioEnergyAtMs.set(nowMs)
                            if (recoveryAttemptCount > 0 || isOsMicSilenced.get()) {
                                recoveryAttemptCount = 0
                                isOsMicSilenced.set(false)
                                if (wakeWordManager.status.value.state != WakeWordState.LISTENING) {
                                    wakeWordManager.onStandbyListeningActive(settings.wakePhrase)
                                }
                            }
                        } else {
                            consecutiveFlatFrames++
                            latestConsecutiveFlatFrames.set(consecutiveFlatFrames)
                            val isHardwareMuted = audioManager?.isMicrophoneMute == true
                            if (consecutiveFlatFrames >= 90 &&
                                !isHardwareMuted &&
                                !isOsMicSilenced.get() &&
                                nowMs - lastSilenceRefreshMs >= 12_000L
                            ) {
                                lastSilenceRefreshMs = nowMs
                                recoveryReason = "Audio HAL went silent after idle"
                                break
                            }
                        }

                        if (!processor.shouldProcessFrame(rms, nowMs)) {
                            processor.recordPreRollFrame(normalizedFloatBuffer, read)
                            if (processor.consumeSleepStreamReset()) {
                                synchronized(engineLock) {
                                    engine.resetStream()
                                }
                            }
                            continue
                        }

                        var detected: String? = null
                        synchronized(engineLock) {
                            // Flush 300ms pre-roll onset audio right before triggering frame so "Hey" isn't clipped
                            processor.consumePreRollFrames { preBuf, preLen ->
                                if (detected == null) {
                                    val preSlice = if (preLen == preBuf.size) preBuf else preBuf.copyOf(preLen)
                                    detected = engine.processPcmFrame(preSlice, WakeWordAudioProcessor.SAMPLE_RATE_HZ)
                                }
                            }
                            if (detected == null) {
                                val slice = if (read == frameSamples) {
                                    normalizedFloatBuffer
                                } else {
                                    normalizedFloatBuffer.copyOf(read)
                                }
                                detected = engine.processPcmFrame(slice, WakeWordAudioProcessor.SAMPLE_RATE_HZ)
                            }
                        }

                        val hitPhrase = detected
                        if (hitPhrase != null && processor.shouldAcceptDetection(hitPhrase, nowMs)) {
                            WakeWordBootGuard.markHealthy(this@WakeWordService)
                            intentionalStop.set(true)
                            recoveryAttemptCount = 0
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
                            activeAudioSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE
                            cleanupRecord = null
                            releaseCaptureWakeLock()
                            wakeWordManager.markMicHardwareReleased(true)
                            wakeWordManager.onWakePhraseDetected(
                                detectedPhrase = hitPhrase,
                                detectedAtMs = nowMs
                            )
                            break
                        }
                    } else if (read == 0) {
                        consecutiveZeroReads++
                        if (createdRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING ||
                            consecutiveZeroReads >= 15
                        ) {
                            recoveryReason = "Microphone stream stalled"
                            break
                        }
                    } else {
                        recoveryReason = "Microphone stream interrupted (code $read)"
                        break
                    }
                }
            } catch (t: Throwable) {
                if (shouldCapture.get() && !intentionalStop.get()) {
                    recoveryReason = t.localizedMessage ?: "Unexpected error in wake-word microphone listener"
                }
            } finally {
                shouldCapture.set(false)
                activeAudioSessionId = AudioManager.AUDIO_SESSION_ID_GENERATE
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
                releaseCaptureWakeLock()
                wakeWordManager.markMicHardwareReleased(true)
                doneLatch.countDown()
                val reason = recoveryReason
                if (reason != null && !intentionalStop.get()) {
                    scheduleRecovery(reason)
                }
            }
        }, "NovaWakeWordThread")

        captureThread = worker
        worker.start()
    }

    companion object {
        const val ACTION_START_STANDBY = "com.nova.assistant.wakeword.START"
        const val ACTION_STOP_STANDBY = "com.nova.assistant.wakeword.STOP"
        const val ACTION_PAUSE_MIC = "com.nova.assistant.wakeword.PAUSE_MIC"
        const val ACTION_PREPARE_STANDBY_PAUSED = "com.nova.assistant.wakeword.PREPARE_PAUSED"
        const val ACTION_RESUME_STANDBY = "com.nova.assistant.wakeword.RESUME"

        private const val WATCHDOG_INTERVAL_MS = 10_000L
        private const val STALL_TIMEOUT_MS = 9_000L
        private const val POST_SLEEP_IDLE_MS = 35_000L
        private const val FLAT_SILENCE_RMS_THRESHOLD = 0.00005f

        private val activeInstance = AtomicReference<WakeWordService?>(null)

        fun getActiveService(): WakeWordService? = activeInstance.get()

        fun startStandby(context: Context): Result<Unit> = runCatching {
            val intent = Intent(context, WakeWordService::class.java).apply {
                action = ACTION_START_STANDBY
            }
            startForegroundServiceCompat(context, intent)
        }

        /**
         * Promotes `WakeWordService` to foreground while `LiveVoiceForegroundService` is still active
         * (with mic paused so there is zero `AudioRecord` contention), allowing safe Sleep Mode handoff
         * even when Nova is in the background over another app on Android 14/15.
         */
        fun prepareStandbyPaused(context: Context): Result<Unit> = runCatching {
            val intent = Intent(context, WakeWordService::class.java).apply {
                action = ACTION_PREPARE_STANDBY_PAUSED
            }
            startForegroundServiceCompat(context, intent)
        }

        private fun startForegroundServiceCompat(context: Context, intent: Intent) {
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
