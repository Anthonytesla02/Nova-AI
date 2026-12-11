package com.nova.assistant.wakeword

import android.content.Context

/**
 * Pure state-transition rules for persistent Safe-Boot crash recovery of wake-word standby.
 */
object WakeWordBootRecoveryPolicy {
    const val STATE_IDLE = "IDLE"
    const val STATE_STARTING = "STARTING"
    const val STATE_HEALTHY = "HEALTHY"
    const val MAX_CONSECUTIVE_STARTUP_FAILURES = 2

    /**
     * Returns true only when [persistedState] remained [STATE_STARTING] across repeated
     * consecutive attempts ([consecutiveFailures] >= [MAX_CONSECUTIVE_STARTUP_FAILURES]),
     * preventing a single transient OS background kill from permanently disabling standby.
     */
    fun didPreviousAttemptCrash(
        persistedState: String?,
        consecutiveFailures: Int = MAX_CONSECUTIVE_STARTUP_FAILURES
    ): Boolean {
        return persistedState == STATE_STARTING &&
            consecutiveFailures >= MAX_CONSECUTIVE_STARTUP_FAILURES
    }
}

/**
 * Synchronous SharedPreferences-backed watchdog (`commit()` instead of async `apply()`)
 * so native or uncaught crash loops during wake-word startup cannot trap Nova on launch.
 */
object WakeWordBootGuard {
    private const val PREFS_NAME = "nova_wakeword_boot_guard"
    private const val KEY_STATE = "standby_boot_state"
    private const val KEY_UPDATED_AT_MS = "standby_boot_updated_at"
    private const val KEY_CONSECUTIVE_FAILURES = "standby_consecutive_failures"

    @Volatile
    private var startupCheckCompleted = false

    fun markAttemptStarted(context: Context) {
        startupCheckCompleted = true
        val p = prefs(context)
        val nextFailures = p.getInt(KEY_CONSECUTIVE_FAILURES, 0) + 1
        p.edit()
            .putString(KEY_STATE, WakeWordBootRecoveryPolicy.STATE_STARTING)
            .putInt(KEY_CONSECUTIVE_FAILURES, nextFailures)
            .putLong(KEY_UPDATED_AT_MS, System.currentTimeMillis())
            .commit()
    }

    fun markHealthy(context: Context) {
        prefs(context).edit()
            .putString(KEY_STATE, WakeWordBootRecoveryPolicy.STATE_HEALTHY)
            .putInt(KEY_CONSECUTIVE_FAILURES, 0)
            .putLong(KEY_UPDATED_AT_MS, System.currentTimeMillis())
            .commit()
    }

    fun markCleared(context: Context) {
        prefs(context).edit()
            .putString(KEY_STATE, WakeWordBootRecoveryPolicy.STATE_IDLE)
            .putInt(KEY_CONSECUTIVE_FAILURES, 0)
            .putLong(KEY_UPDATED_AT_MS, System.currentTimeMillis())
            .commit()
    }

    /**
     * Checks once per cold app process whether repeated startup crashes interrupted standby.
     * Clears the dirty state atomically so a manual Retry always starts fresh.
     */
    fun consumeInterruptedAttemptOnStartup(context: Context): Boolean {
        if (startupCheckCompleted) return false
        startupCheckCompleted = true

        val p = prefs(context)
        val prevState = p.getString(KEY_STATE, WakeWordBootRecoveryPolicy.STATE_IDLE)
        val failures = p.getInt(KEY_CONSECUTIVE_FAILURES, 0)
        val crashedRepeatedly = WakeWordBootRecoveryPolicy.didPreviousAttemptCrash(prevState, failures)
        if (crashedRepeatedly) {
            p.edit()
                .putString(KEY_STATE, WakeWordBootRecoveryPolicy.STATE_IDLE)
                .putInt(KEY_CONSECUTIVE_FAILURES, 0)
                .putLong(KEY_UPDATED_AT_MS, System.currentTimeMillis())
                .commit()
        } else if (prevState == WakeWordBootRecoveryPolicy.STATE_STARTING) {
            // Single transient interruption (e.g. OS kill right during init): clear STARTING
            // state so auto-recovery can re-arm standby cleanly.
            p.edit()
                .putString(KEY_STATE, WakeWordBootRecoveryPolicy.STATE_IDLE)
                .putLong(KEY_UPDATED_AT_MS, System.currentTimeMillis())
                .commit()
        }
        return crashedRepeatedly
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
