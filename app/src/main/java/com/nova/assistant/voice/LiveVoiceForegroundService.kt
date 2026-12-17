package com.nova.assistant.voice

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.nova.assistant.MainActivity
import com.nova.assistant.NovaApplication
import com.nova.assistant.R
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Dedicated microphone Foreground Service (`foregroundServiceType="microphone"`) that keeps
 * active Gemini Live Companion and Skydive Co-Pilot conversations alive across third-party apps
 * (WhatsApp, Chrome, Notes, etc.) on Android 14/15 and aggressive OEM ROMs (HiOS/XOS/MIUI/OneUI).
 *
 * Holds a non-reference-counted `PARTIAL_WAKE_LOCK` while active and promotes to foreground in both
 * `onCreate` and `onStartCommand` so rapid mode switches (e.g. Translate -> Skydive) never leave
 * `runningFlag` stale or allow Android to revoke background microphone access.
 */
class LiveVoiceForegroundService : Service() {

    private var powerManager: PowerManager? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val wakeLockGuard = Any()

    override fun onCreate() {
        super.onCreate()
        powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        ensureChannel()
        val promoted = promoteToForeground(
            accessibilityReady = true,
            isSkydive = lastRequestedSkydive
        )
        if (!promoted) {
            runningFlag.set(false)
            startPendingFlag.set(false)
            stopSelf()
            return
        }
        acquireWakeLock()
        runningFlag.set(true)
        startPendingFlag.set(false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_END_VOICE -> {
                runningFlag.set(false)
                startPendingFlag.set(false)
                releaseWakeLock()
                runCatching {
                    (application as NovaApplication).coordinator.closeVoiceMode()
                }
                stopSelf()
                return START_NOT_STICKY
            }

            null -> {
                // OS restarted service after process death — no active WebSocket exists in the new process.
                // Exit cleanly instead of holding an idle foreground notification; WakeWordService handles persistent standby.
                runningFlag.set(false)
                startPendingFlag.set(false)
                releaseWakeLock()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START_OR_UPDATE -> {
                val screenVisionReady = intent.getBooleanExtra(EXTRA_SCREEN_VISION_READY, true)
                val isSkydive = intent.getBooleanExtra(EXTRA_IS_SKYDIVE, lastRequestedSkydive)
                lastRequestedSkydive = isSkydive
                val promoted = promoteToForeground(
                    accessibilityReady = screenVisionReady,
                    isSkydive = isSkydive
                )
                if (!promoted) {
                    runningFlag.set(false)
                    startPendingFlag.set(false)
                    releaseWakeLock()
                    stopSelf()
                    return START_NOT_STICKY
                }
                acquireWakeLock()
                runningFlag.set(true)
                startPendingFlag.set(false)
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        runningFlag.set(false)
        startPendingFlag.set(false)
        releaseWakeLock()
        super.onDestroy()
    }

    private fun promoteToForeground(accessibilityReady: Boolean, isSkydive: Boolean): Boolean {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        return runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(accessibilityReady = accessibilityReady, isSkydive = isSkydive),
                fgsType
            )
            true
        }.getOrElse { false }
    }

    private fun acquireWakeLock() {
        synchronized(wakeLockGuard) {
            runCatching {
                val lock = wakeLock ?: powerManager?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "Nova:LiveVoiceActive"
                )?.apply {
                    setReferenceCounted(false)
                }.also { wakeLock = it }
                if (lock != null && !lock.isHeld) {
                    lock.acquire()
                }
            }
        }
    }

    private fun releaseWakeLock() {
        synchronized(wakeLockGuard) {
            runCatching {
                if (wakeLock?.isHeld == true) {
                    wakeLock?.release()
                }
            }
        }
    }

    private fun ensureChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Nova Live Voice & Skydive",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Keeps Nova's active Live Voice and Skydive Co-Pilot microphone running across apps."
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(accessibilityReady: Boolean, isSkydive: Boolean): Notification {
        val openVoiceIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_OPEN_VOICE_MODE, true)
            putExtra(MainActivity.EXTRA_ATTACH_EXISTING_LIVE, true)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            REQ_OPEN_VOICE,
            openVoiceIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val endVoicePendingIntent = PendingIntent.getService(
            this,
            REQ_END_VOICE,
            Intent(this, LiveVoiceForegroundService::class.java).apply {
                action = ACTION_END_VOICE
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = if (isSkydive) "Nova Skydive Co-Pilot active" else "Nova Live Voice active"
        val body = when {
            isSkydive && accessibilityReady ->
                "Watching & listening live across apps — speak anytime or say \"Nova sleep\"."
            accessibilityReady ->
                "Listening live — switch to any app and ask Nova what's on your screen."
            else ->
                "Listening live across apps. Tap to return to Voice Mode."
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nova_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "End Voice", endVoicePendingIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "nova_live_voice_active_channel"
        private const val NOTIFICATION_ID = 4302
        private const val REQ_OPEN_VOICE = 401
        private const val REQ_END_VOICE = 402
        const val ACTION_START_OR_UPDATE = "com.nova.assistant.voice.START_OR_UPDATE"
        const val ACTION_END_VOICE = "com.nova.assistant.voice.END"
        const val EXTRA_SCREEN_VISION_READY = "extra_screen_vision_ready"
        const val EXTRA_IS_SKYDIVE = "extra_is_skydive"

        private val runningFlag = AtomicBoolean(false)
        private val startPendingFlag = AtomicBoolean(false)

        @Volatile
        private var lastRequestedSkydive: Boolean = false

        fun isRunning(): Boolean = runningFlag.get()

        fun isRunningOrStarting(): Boolean = runningFlag.get() || startPendingFlag.get()

        fun startOrUpdate(
            context: Context,
            screenVisionReady: Boolean,
            isSkydive: Boolean = false
        ): Boolean {
            lastRequestedSkydive = isSkydive
            startPendingFlag.set(true)
            val intent = Intent(context, LiveVoiceForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_SCREEN_VISION_READY, screenVisionReady)
                putExtra(EXTRA_IS_SKYDIVE, isSkydive)
            }
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    try {
                        context.startForegroundService(intent)
                    } catch (_: ForegroundServiceStartNotAllowedException) {
                        startPendingFlag.set(false)
                        return false
                    }
                } else {
                    context.startForegroundService(intent)
                }
                true
            }.getOrElse {
                startPendingFlag.set(false)
                false
            }
        }

        /**
         * Starts/updates the foreground microphone service and briefly waits until Android has
         * promoted it to `FOREGROUND_SERVICE_TYPE_MICROPHONE` BEFORE opening `AudioRecord`.
         * Prevents Android 14/15 from binding `AudioRecord` only to the foreground Activity.
         */
        suspend fun startAndAwaitReady(
            context: Context,
            screenVisionReady: Boolean,
            isSkydive: Boolean = false,
            timeoutMs: Long = 1_400L
        ): Boolean {
            val dispatched = startOrUpdate(
                context = context,
                screenVisionReady = screenVisionReady,
                isSkydive = isSkydive
            )
            if (!dispatched) return false
            val deadline = System.currentTimeMillis() + timeoutMs
            while (!runningFlag.get() && startPendingFlag.get() && System.currentTimeMillis() < deadline) {
                delay(25L)
            }
            return runningFlag.get()
        }

        fun stop(context: Context) {
            runningFlag.set(false)
            startPendingFlag.set(false)
            runCatching {
                context.stopService(Intent(context, LiveVoiceForegroundService::class.java))
            }
        }
    }
}
