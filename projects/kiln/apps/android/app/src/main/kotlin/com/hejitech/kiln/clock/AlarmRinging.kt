package com.hejitech.kiln.clock

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import com.hejitech.kiln.R
import com.hejitech.kiln.core.clock.Alarm
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.DateFormat
import java.util.Date

/**
 * A ringing alarm (decision #99): a foreground service plays the alarm sound on the alarm stream
 * and vibrates until it's stopped, snoozed, or 10 minutes pass; a full-screen notification opens
 * [AlarmRingActivity] over the lock screen. Nothing here touches Kiln itself, so it also works
 * before the first unlock after a restart.
 */
object AlarmRinging {
    private const val NOTE = 41_000
    private const val GIVE_UP_MS = 10 * 60_000L
    /** The alarm ringing now, for the ringing screen. */
    val ringing = MutableStateFlow<Alarm?>(null)

    fun start(context: Context, a: Alarm) {
        ringing.value = a
        context.startForegroundService(Intent(context, AlarmRingService::class.java).putExtra("id", a.id))
    }

    fun stop(context: Context, snooze: Boolean) {
        val a = ringing.value
        ringing.value = null
        context.stopService(Intent(context, AlarmRingService::class.java))
        context.getSystemService(NotificationManager::class.java).cancel(NOTE)
        if (a != null) { if (snooze) Alarms.snoozed(context, a.id) else Alarms.stopped(context, a.id) }
    }

    internal fun notification(context: Context, a: Alarm): Notification {
        Alarms.ensureChannel(context)
        val screen = PendingIntent.getActivity(
            context, NOTE, Intent(context, AlarmRingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(what: String, code: Int) = PendingIntent.getBroadcast(
            context, NOTE + code, Intent(context, AlarmActionReceiver::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, Alarms.CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(a.label.ifBlank { "Alarm" })
            .setContentText(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setFullScreenIntent(screen, true)
            .setContentIntent(screen)
            .addAction(0, "Snooze", action(ACTION_SNOOZE, 1))
            .addAction(0, "Stop", action(ACTION_STOP, 2))
            .build()
    }

    const val ACTION_STOP = "com.hejitech.kiln.alarm.STOP"
    const val ACTION_SNOOZE = "com.hejitech.kiln.alarm.SNOOZE"
    internal const val NOTE_ID = NOTE
    internal const val TIMEOUT = GIVE_UP_MS
}

class AlarmRingService : Service() {
    private var player: MediaPlayer? = null
    private var wake: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getIntExtra("id", -1) ?: -1
        val a = Alarms.get(this, id) ?: AlarmRinging.ringing.value ?: run { stopSelf(); return START_NOT_STICKY }
        AlarmRinging.ringing.value = a
        startForeground(AlarmRinging.NOTE_ID, AlarmRinging.notification(this, a), ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        wake = wake ?: getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kiln:alarm").apply { acquire(AlarmRinging.TIMEOUT) }
        ring()
        // Nobody stopped it: it gives up quietly after 10 minutes (and a repeating one waits for its next day).
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ AlarmRinging.stop(this, snooze = false) }, AlarmRinging.TIMEOUT)
        // Over an open app the full-screen intent is only a heads-up: show the ringing screen anyway when allowed.
        runCatching { startActivity(Intent(this, AlarmRingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        return START_NOT_STICKY
    }

    private fun ring() {
        if (player != null) return
        val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(this@AlarmRingService, uri)
                isLooping = true
                prepare()
                start()
            }
        }.onFailure { android.util.Log.w("KilnAlarm", "no alarm sound", it) }.getOrNull()
        getSystemService(VibratorManager::class.java)?.defaultVibrator?.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0),
            android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM),
        )
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { player?.stop() }; player?.release(); player = null
        getSystemService(VibratorManager::class.java)?.defaultVibrator?.cancel()
        wake?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }
}

class AlarmActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AlarmRinging.stop(context, snooze = intent.action == AlarmRinging.ACTION_SNOOZE)
    }
}

/** The ringing screen, over the lock screen: the time, what it's for, Snooze and Stop. */
class AlarmRingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        // Its dark ground runs under clear bars (#117).
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            val a = remember { AlarmRinging.ringing.value }
            LaunchedEffect(Unit) { AlarmRinging.ringing.collect { if (it == null) finish() } }
            if (a == null) { LaunchedEffect(Unit) { finish() }; return@setContent }
            Ringing(a, onSnooze = { AlarmRinging.stop(this, snooze = true); finish() }, onStop = { AlarmRinging.stop(this, snooze = false); finish() })
        }
    }
}

private val Paper = Color(0xFF1F1B16)
private val Ink = Color(0xFFF4EEE4)
private val Dim = Color(0xFFB9AE9F)
private val Accent = Color(0xFFD9573B)

@Composable
private fun Ringing(a: Alarm, onSnooze: () -> Unit, onStop: () -> Unit) {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now.longValue = System.currentTimeMillis() } }
    Box(Modifier.fillMaxSize().background(Paper).systemBarsPadding().padding(28.dp)) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Alarm", color = Accent, fontSize = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 2.sp)
            Spacer(Modifier.height(10.dp))
            Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(now.longValue)), color = Ink, fontSize = 76.sp, fontWeight = FontWeight.Light)
            if (a.label.isNotBlank()) Text(a.label, color = Dim, fontSize = 22.sp, textAlign = TextAlign.Center)
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
            Round("Snooze\n${Alarms.SNOOZE_MINUTES} min", Color(0xFF3A342C), Ink, 104, onSnooze)
            Round("Stop", Accent, Color.White, 128, onStop)
        }
    }
}

@Composable
private fun Round(text: String, bg: Color, fg: Color, size: Int, onClick: () -> Unit) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(bg).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, color = fg, fontSize = 18.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}
