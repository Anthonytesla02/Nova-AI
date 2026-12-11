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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.nova.assistant.MainActivity
import com.nova.assistant.NovaApplication
import com.nova.assistant.R
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight microphone Foreground Service used during active manual Gemini Live sessions
 * when WakeWordService isn't already holding the foreground microphone slot. Keeps the session
 * alive smoothly across apps (on Android 14/15+) so the user can switch to any screen and ask
 * Nova what is visible without pressing a button.
 */
class LiveVoiceForegroundService : Service() {

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        val started = runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(accessibilityReady = true),
                fgsType
            )
            true
        }.getOrElse { false }
        if (!started) {
            runningFlag.set(false)
            stopSelf()
            return
        }
        runningFlag.set(true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_END_VOICE -> {
                runningFlag.set(false)
                runCatching {
                    (application as NovaApplication).coordinator.closeVoiceMode()
                }
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START_OR_UPDATE -> {
                val screenVisionReady = intent.getBooleanExtra(EXTRA_SCREEN_VISION_READY, true)
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                runCatching {
                    manager.notify(NOTIFICATION_ID, buildNotification(screenVisionReady))
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        runningFlag.set(false)
        super.onDestroy()
    }

    private fun ensureChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Nova Live Voice",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps Nova's active Live Voice conversation running across apps."
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(accessibilityReady: Boolean): Notification {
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

        val body = if (accessibilityReady) {
            "Listening live — switch to any app and ask Nova what's on your screen."
        } else {
            "Listening live across apps. Tap to return to Voice Mode."
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nova_notification)
            .setContentTitle("Nova Live Voice active")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, "End Voice", endVoicePendingIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "nova_live_voice_channel"
        private const val NOTIFICATION_ID = 4302
        private const val REQ_OPEN_VOICE = 401
        private const val REQ_END_VOICE = 402
        const val ACTION_START_OR_UPDATE = "com.nova.assistant.voice.START_OR_UPDATE"
        const val ACTION_END_VOICE = "com.nova.assistant.voice.END"
        const val EXTRA_SCREEN_VISION_READY = "extra_screen_vision_ready"

        private val runningFlag = AtomicBoolean(false)

        fun isRunning(): Boolean = runningFlag.get()

        fun startOrUpdate(context: Context, screenVisionReady: Boolean): Boolean {
            val intent = Intent(context, LiveVoiceForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_SCREEN_VISION_READY, screenVisionReady)
            }
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    try {
                        context.startForegroundService(intent)
                    } catch (_: ForegroundServiceStartNotAllowedException) {
                        return false
                    }
                } else {
                    context.startForegroundService(intent)
                }
                true
            }.getOrElse { false }
        }

        fun stop(context: Context) {
            runningFlag.set(false)
            runCatching {
                context.stopService(Intent(context, LiveVoiceForegroundService::class.java))
            }
        }
    }
}
