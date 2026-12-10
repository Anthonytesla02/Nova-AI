package com.nova.assistant.wakeword

import android.content.Context

/**
 * Pure state-transition rules for persistent Safe-Boot crash recovery of wake-word standby.
 */
object WakeWordBootRecoveryPolicy {
    const val STATE_IDLE = "IDLE"
    const val STATE_STARTING = "STARTING"
    const val STATE_HEALTHY = "HEALTHY"

    /**
     * Returns true if a prior standby launch left [STATE_STARTING] unfinished because
     * the process crashed before the audio/inference loop stabilized.
     */
    fun didPreviousAttemptCrash(persistedState: String?): Boolean {
        return persistedState == STATE_STARTING
    }
}

/**
 * Synchronous SharedPreferences-backed watchdog (`commit()` instead of async `apply()`)
 * so native or uncaught crashes during wake-word startup cannot trap Nova in an
 * auto-start boot loop on subsequent launches.
 */
object WakeWordBootGuard {
    private const val PREFS_NAME = "nova_wakeword_boot_guard"
    private const val KEY_STATE = "standby_boot_state"
    private const val KEY_UPDATED_AT_MS = "standby_boot_updated_at"

    @Volatile
    private var startupCheckCompleted = false

    fun markAttemptStarted(context: Context) {
        startupCheckCompleted = true
        prefs(context).edit()
            .putString(KEY_STATE, WakeWordBootRecoveryPolicy.STATE_STARTING)
            .putLong(KEY_UPDATED_AT_MS, System.currentTimeMillis())
            .commit()
    }

    fun markHealthy(context: Context) {
        prefs(context).edit()
            .putString(KEY_STATE, WakeWordBootRecoveryPolicy.STATE_HEALTHY)
            .putLong(KEY_UPDATED_AT_MS, System.currentTimeMillis())
            .commit()
    }

    fun markCleared(context: Context) {
        prefs(context).edit()
            .putString(KEY_STATE, WakeWordBootRecoveryPolicy.STATE_IDLE)
            .putLong(KEY_UPDATED_AT_MS, System.currentTimeMillis())
            .commit()
    }

    /**
     * Checks once per cold app process whether the previous standby start died mid-startup.
     * Clears the dirty state atomically so the next manual Retry works cleanly.
     */
    fun consumeInterruptedAttemptOnStartup(context: Context): Boolean {
        if (startupCheckCompleted) return false
        startupCheckCompleted = true

        val p = prefs(context)
        val prevState = p.getString(KEY_STATE, WakeWordBootRecoveryPolicy.STATE_IDLE)
        val crashed = WakeWordBootRecoveryPolicy.didPreviousAttemptCrash(prevState)
        if (crashed) {
            p.edit()
                .putString(KEY_STATE, WakeWordBootRecoveryPolicy.STATE_IDLE)
                .putLong(KEY_UPDATED_AT_MS, System.currentTimeMillis())
                .commit()
        }
        return crashed
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
