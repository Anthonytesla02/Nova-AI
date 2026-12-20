package com.nova.assistant.wakeword

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import com.nova.assistant.NovaApplication
import com.nova.assistant.util.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Lightweight self-healing watchdog receiver for aggressive OEM Android builds (HiOS/XOS/MIUI/MagicOS).
 *
 * When "Hey Nova" standby is enabled:
 * - Re-arms `WakeWordService` after device reboot or app update (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`).
 * - Runs a battery-friendly periodic `AlarmManager.setAndAllowWhileIdle` health check every 15 minutes
 *   so if the OS kills the standby service overnight during deep sleep, Nova automatically wakes it
 *   back up (or refreshes a stalled AudioRecord stream) without forcing the user to open the app.
 */
class WakeWordKeepaliveReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? NovaApplication ?: return@launch
                val settings = app.coordinator.settingsRepository.settingsFlow.first()
                if (!settings.wakeWordEnabled || !PermissionHelper.isMicrophoneGranted(context)) {
                    cancelNextPing(context)
                    return@launch
                }

                // Always reschedule the next periodic safety check first
                scheduleNextPing(context)

                val manager = app.coordinator.wakeWordManager
                val activeService = WakeWordService.getActiveService()
                if (activeService != null) {
                    if (manager.shouldStandbyBeActive() &&
                        (!activeService.isActivelyCapturing() || activeService.needsPostSleepRefresh())
                    ) {
                        activeService.refreshCaptureInForeground()
                    }
                    return@launch
                }

                // Service was killed while standby should be active -> try safe foreground restart
                if (manager.shouldStandbyBeActive()) {
                    runCatching {
                        WakeWordService.startStandby(context)
                    }
                }
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }

    companion object {
        const val ACTION_KEEPALIVE_PING = "com.nova.assistant.wakeword.KEEPALIVE_PING"
        private const val REQUEST_CODE = 44091
        private const val KEEPALIVE_INTERVAL_MS = 15 * 60 * 1000L // 15 min Doze-safe check

        private val SUPPORTED_ACTIONS = setOf(
            ACTION_KEEPALIVE_PING,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED
        )

        fun scheduleNextPing(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = buildPendingIntent(context)
            val triggerAtMs = SystemClock.elapsedRealtime() + KEEPALIVE_INTERVAL_MS
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAtMs, pi)
                } else {
                    am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAtMs, pi)
                }
            }
        }

        fun cancelNextPing(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            runCatching {
                am.cancel(buildPendingIntent(context))
            }
        }

        private fun buildPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, WakeWordKeepaliveReceiver::class.java).apply {
                action = ACTION_KEEPALIVE_PING
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
        }
    }
}
