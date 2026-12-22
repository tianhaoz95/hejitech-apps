package com.hejitech.roarly.app.listening

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.hejitech.roarly.app.MainActivity

/**
 * Keeps Roarly listening and playing ambient loops reliably when the screen dims or goes into
 * Pocket mode, and shows an ongoing notification with a quick Stop action.
 */
class StoryListeningService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            onStopRequested?.invoke()
            stopSelf()
            return START_NOT_STICKY
        }
        val modeTitle = intent?.getStringExtra(EXTRA_MODE_TITLE) ?: "Bedtime"
        val ambientsText = intent?.getStringExtra(EXTRA_AMBIENTS).orEmpty()
        ensureChannel()
        val notification = buildNotification(modeTitle, ambientsText)
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.isSuccess
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Story listening",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Shown while Roarly is listening to your story."
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(modeTitle: String, ambientsText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, StoryListeningService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val content = if (ambientsText.isNotEmpty()) {
            "$modeTitle · $ambientsText"
        } else {
            "$modeTitle mode · Listening for story sounds"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Roarly is listening")
            .setContentText(content)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "roarly_story_listening"
        private const val NOTIFICATION_ID = 4201
        private const val ACTION_STOP = "com.hejitech.roarly.STOP_LISTENING"
        private const val EXTRA_MODE_TITLE = "mode_title"
        private const val EXTRA_AMBIENTS = "ambients"

        @Volatile
        var onStopRequested: (() -> Unit)? = null

        fun start(context: Context, modeTitle: String, ambients: String = "") {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return
            }
            val intent = Intent(context, StoryListeningService::class.java).apply {
                putExtra(EXTRA_MODE_TITLE, modeTitle)
                putExtra(EXTRA_AMBIENTS, ambients)
            }
            runCatching { context.startForegroundService(intent) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, StoryListeningService::class.java)) }
        }
    }
}
