package com.nova.assistant.wakeword

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.nova.assistant.MainActivity
import com.nova.assistant.R

/**
 * Builds and updates the transparent persistent Foreground Service notification
 * required for microphone wake-word standby on Android, including immediate
 * one-tap Stop Listening and Voice Screen actions.
 */
class WakeWordNotificationManager(private val context: Context) {

    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.wakeword_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Transparent indicator while Nova listens locally for \"Hey Nova\"."
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    fun buildNotification(snapshot: WakeWordStatusSnapshot): Notification {
        ensureChannel()

        val openTargetIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (snapshot.state == WakeWordState.CONVERSATION ||
                snapshot.state == WakeWordState.CONNECTING ||
                snapshot.state == WakeWordState.WAKE_DETECTED
            ) {
                putExtra(MainActivity.EXTRA_OPEN_VOICE_MODE, true)
                putExtra(MainActivity.EXTRA_ATTACH_EXISTING_LIVE, true)
            } else {
                putExtra(MainActivity.EXTRA_OPEN_TAB, 4)
            }
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_APP,
            openTargetIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopPendingIntent = PendingIntent.getService(
            context,
            REQ_STOP_STANDBY,
            Intent(context, WakeWordService::class.java).apply {
                action = WakeWordService.ACTION_STOP_STANDBY
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val title = when (snapshot.state) {
            WakeWordState.LISTENING -> context.getString(R.string.wakeword_notification_title)
            WakeWordState.STARTING -> "Starting \"${snapshot.activePhrase}\" standby..."
            WakeWordState.WAKE_DETECTED -> "Heard \"${snapshot.activePhrase}\""
            WakeWordState.CONNECTING -> "Connecting Nova Live voice..."
            WakeWordState.CONVERSATION -> "Nova Live conversation active"
            WakeWordState.RETURNING_TO_STANDBY -> "Returning to \"${snapshot.activePhrase}\" standby..."
            WakeWordState.ERROR -> "Wake-word standby needs attention"
            WakeWordState.DISABLED -> "Wake-word standby paused"
        }

        val body = when (snapshot.state) {
            WakeWordState.LISTENING -> context.getString(R.string.wakeword_notification_body)
            WakeWordState.CONVERSATION -> "Tap to view Voice Mode or speak naturally hands-free."
            WakeWordState.ERROR -> snapshot.errorMessage ?: snapshot.statusMessage
            else -> snapshot.statusMessage
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nova_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(contentPendingIntent)
            .setOngoing(snapshot.state != WakeWordState.DISABLED)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, "Stop Listening", stopPendingIntent)

        if (snapshot.state == WakeWordState.CONVERSATION || snapshot.state == WakeWordState.CONNECTING) {
            val openVoiceIntent = PendingIntent.getActivity(
                context,
                REQ_OPEN_VOICE,
                Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(MainActivity.EXTRA_OPEN_VOICE_MODE, true)
                    putExtra(MainActivity.EXTRA_ATTACH_EXISTING_LIVE, true)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(0, "Open Voice", openVoiceIntent)
        }

        return builder.build()
    }

    fun updateNotification(snapshot: WakeWordStatusSnapshot) {
        runCatching {
            manager.notify(NOTIFICATION_ID, buildNotification(snapshot))
        }
    }

    companion object {
        const val CHANNEL_ID = "nova_wakeword_standby_channel"
        const val NOTIFICATION_ID = 4301
        private const val REQ_OPEN_APP = 301
        private const val REQ_STOP_STANDBY = 302
        private const val REQ_OPEN_VOICE = 303
    }
}
