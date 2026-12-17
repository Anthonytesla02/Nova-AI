package com.nova.assistant.wakeword

import kotlin.math.sqrt

/**
 * Low-power wake-word audio pre-processor and anti-false-trigger guard:
 * - Reuses caller-allocated ShortArray -> FloatArray normalization (zero per-frame heap allocations).
 * - Maintains a 300ms zero-allocation pre-roll ring buffer so the quiet onset of "Hey" is never
 *   clipped when waking Nova after hours of silence or from across a room.
 * - Energy-based silence hangover gating: avoids pushing continuous quiet-room frames through
 *   neural inference once the acoustic tail drains.
 * - Enforces detection cooldown/debounce and self-playback echo suppression.
 */
class WakeWordAudioProcessor(
    sensitivity: WakeWordSensitivity = WakeWordSensitivity.BALANCED,
    cooldownMs: Long = WakeWordSettings.DEFAULT_COOLDOWN_MS
) {
    @Volatile
    private var currentSensitivity: WakeWordSensitivity = sensitivity

    @Volatile
    private var currentCooldownMs: Long = cooldownMs.coerceAtLeast(800L)

    @Volatile
    private var lastTriggerTimestampMs: Long = 0L

    @Volatile
    private var suppressUntilTimestampMs: Long = 0L

    @Volatile
    private var isSelfPlaybackActive: Boolean = false

    private var activeHangoverFrames: Int = 0
    private var trailingSilentFramesFed: Int = 0
    private var gateWasClosed: Boolean = true

    // Zero-allocation 3-frame (300ms) pre-roll ring buffer for clean "Hey" syllable onset
    private val preRollSlots = Array(PRE_ROLL_FRAMES) { FloatArray(FRAME_SAMPLES) }
    private val preRollLengths = IntArray(PRE_ROLL_FRAMES)
    private var preRollWriteIdx: Int = 0
    private var preRollCount: Int = 0
    private var hasPendingPreRollFlush: Boolean = false

    @Volatile
    private var pendingSleepStreamReset: Boolean = false

    fun updateSettings(sensitivity: WakeWordSensitivity, cooldownMs: Long) {
        currentSensitivity = sensitivity
        currentCooldownMs = cooldownMs.coerceAtLeast(800L)
    }

    fun setSelfPlaybackActive(active: Boolean, tailSuppressionMs: Long = 900L, nowMs: Long = System.currentTimeMillis()) {
        isSelfPlaybackActive = active
        if (active) {
            clearPreRoll()
        } else if (tailSuppressionMs > 0L) {
            val candidate = nowMs + tailSuppressionMs
            if (candidate > suppressUntilTimestampMs) {
                suppressUntilTimestampMs = candidate
            }
        }
    }

    fun suppressForMs(durationMs: Long, nowMs: Long = System.currentTimeMillis()) {
        val until = nowMs + durationMs.coerceAtLeast(0L)
        if (until > suppressUntilTimestampMs) {
            suppressUntilTimestampMs = until
        }
    }

    fun isSelfPlaybackSuppressed(nowMs: Long = System.currentTimeMillis()): Boolean {
        return isSelfPlaybackActive || nowMs < suppressUntilTimestampMs
    }

    fun resetAudioGate() {
        activeHangoverFrames = 0
        trailingSilentFramesFed = 0
        gateWasClosed = true
        pendingSleepStreamReset = false
        clearPreRoll()
    }

    fun clearPreRoll() {
        preRollWriteIdx = 0
        preRollCount = 0
        hasPendingPreRollFlush = false
    }

    /**
     * Stores a gated quiet/onset frame into the pre-roll ring buffer without heap allocation.
     */
    fun recordPreRollFrame(floatSamples: FloatArray, sampleCount: Int) {
        val count = sampleCount.coerceIn(0, FRAME_SAMPLES).coerceAtMost(floatSamples.size)
        if (count <= 0) return
        val dest = preRollSlots[preRollWriteIdx]
        floatSamples.copyInto(destination = dest, destinationOffset = 0, startIndex = 0, endIndex = count)
        preRollLengths[preRollWriteIdx] = count
        preRollWriteIdx = (preRollWriteIdx + 1) % PRE_ROLL_FRAMES
        if (preRollCount < PRE_ROLL_FRAMES) {
            preRollCount++
        }
    }

    /**
     * When the energy gate transitions from closed -> open, drains any buffered pre-roll frames
     * in chronological order into [consumer] so the very beginning of "Hey Nova" is preserved.
     */
    fun consumePreRollFrames(consumer: (FloatArray, Int) -> Unit): Int {
        if (!hasPendingPreRollFlush || preRollCount <= 0) {
            hasPendingPreRollFlush = false
            return 0
        }
        val count = preRollCount
        val oldestIdx = (preRollWriteIdx - count + PRE_ROLL_FRAMES) % PRE_ROLL_FRAMES
        for (i in 0 until count) {
            val slotIdx = (oldestIdx + i) % PRE_ROLL_FRAMES
            val len = preRollLengths[slotIdx]
            if (len > 0) {
                consumer(preRollSlots[slotIdx], len)
            }
        }
        clearPreRoll()
        return count
    }

    fun consumeSleepStreamReset(): Boolean {
        val needed = pendingSleepStreamReset
        pendingSleepStreamReset = false
        return needed
    }

    /**
     * Converts 16-bit signed PCM shorts into normalized [-1f, 1f] floats in-place
     * and returns the linear RMS amplitude in [0f, 1f].
     */
    fun normalizePcm16(
        pcmInput: ShortArray,
        sampleCount: Int,
        floatOutput: FloatArray
    ): Float {
        val count = sampleCount.coerceAtMost(pcmInput.size).coerceAtMost(floatOutput.size)
        if (count <= 0) return 0f
        var sumSq = 0.0
        for (i in 0 until count) {
            val norm = pcmInput[i] / 32768.0f
            floatOutput[i] = norm
            sumSq += norm * norm
        }
        return sqrt(sumSq / count).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Battery-saving acoustic gate: returns true when [rms] indicates voice/room energy
     * OR while the brief speech hangover window is draining so Zipformer receives
     * clean trailing frames without churning CPU on continuous background silence.
     */
    fun shouldProcessFrame(rms: Float, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (isSelfPlaybackSuppressed(nowMs)) {
            if (activeHangoverFrames > 0) {
                pendingSleepStreamReset = true
            }
            activeHangoverFrames = 0
            trailingSilentFramesFed = 0
            gateWasClosed = true
            clearPreRoll()
            return false
        }
        if (rms >= currentSensitivity.minRmsGate) {
            if (gateWasClosed && preRollCount > 0) {
                hasPendingPreRollFlush = true
            }
            gateWasClosed = false
            activeHangoverFrames = HANGOVER_FRAMES
            trailingSilentFramesFed = 0
            pendingSleepStreamReset = false
            return true
        }
        if (activeHangoverFrames > 0) {
            activeHangoverFrames--
            trailingSilentFramesFed++
            if (activeHangoverFrames == 0) {
                pendingSleepStreamReset = true
                gateWasClosed = true
            }
            return true
        }
        gateWasClosed = true
        return false
    }

    fun shouldAcceptDetection(
        detectedPhrase: String?,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (detectedPhrase.isNullOrBlank()) return false
        if (isSelfPlaybackSuppressed(nowMs)) return false
        if (lastTriggerTimestampMs > 0L && (nowMs - lastTriggerTimestampMs) < currentCooldownMs) {
            return false
        }
        return true
    }

    fun recordAcceptedDetection(nowMs: Long = System.currentTimeMillis()) {
        lastTriggerTimestampMs = nowMs
        activeHangoverFrames = 0
        trailingSilentFramesFed = 0
        gateWasClosed = true
        clearPreRoll()
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val FRAME_SAMPLES = 1_600 // 100 ms @ 16 kHz (10 wakeups/sec)
        const val HANGOVER_FRAMES = 10 // 1000 ms acoustic tail for natural "Hey ... Nova" cadence
        const val PRE_ROLL_FRAMES = 3 // 300 ms lookback so the quiet "Hey" onset is never clipped
    }
}
