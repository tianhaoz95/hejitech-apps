package com.hejitech.kiln.clock

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import com.hejitech.kiln.core.acp.KilnJson
import com.hejitech.kiln.core.clock.Alarm
import com.hejitech.kiln.core.clock.AlarmTimes
import com.hejitech.kiln.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Origami's alarm clocks (decision #99). The alarms are kept here, in device-protected storage so
 * they still ring after a restart before the first unlock, and given to Android with
 * `setAlarmClock` (shown in the status bar and on the lock screen). Their view is the bundled Alarms
 * plugin; the agent and plugins reach them through the broker (`alarm.*`).
 */
object Alarms {
    const val CHANNEL = "alarm-ringing"
    private const val FILE = "alarms.json"
    private val ser = ListSerializer(Alarm.serializer())
    private val _all = MutableStateFlow<List<Alarm>?>(null)

    private fun dp(context: Context): Context = context.applicationContext.createDeviceProtectedStorageContext()
    private fun file(context: Context) = File(dp(context).filesDir, FILE)

    fun all(context: Context): List<Alarm> = _all.value ?: synchronized(this) {
        val f = file(context)
        val list = if (f.exists()) runCatching { KilnJson.decodeFromString(ser, f.readText()) }.getOrDefault(emptyList()) else migrate(context)
        _all.value = list
        list
    }

    /** The list as it changes, for the shell and Home. */
    fun changes(context: Context): StateFlow<List<Alarm>?> { all(context); return _all }

    @Synchronized
    private fun save(context: Context, list: List<Alarm>) {
        val f = file(context)
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeText(KilnJson.encodeToString(ser, list))
        tmp.renameTo(f)
        _all.value = list
        scheduleAll(context)
    }

    /** The one-shot alarms `alarm.set` kept before #99 (SharedPreferences `kiln-alarms`). */
    private fun migrate(context: Context): List<Alarm> {
        val prefs = context.getSharedPreferences("kiln-alarms", Context.MODE_PRIVATE)
        val old = prefs.getString("alarms", null) ?: return emptyList()
        val now = System.currentTimeMillis()
        val list = runCatching {
            KilnJson.decodeFromString(ListSerializer(com.hejitech.kiln.broker.AlarmEntry.serializer()), old)
        }.getOrDefault(emptyList()).filter { it.at > now }.map { e ->
            val t = Instant.ofEpochMilli(e.at).atZone(ZoneId.systemDefault()).toLocalDateTime()
            Alarm(e.id, t.hour, t.minute, label = e.label, exact = e.at, by = e.by)
        }
        prefs.edit().remove("alarms").apply()
        file(context).parentFile?.mkdirs()
        file(context).writeText(KilnJson.encodeToString(ser, list))
        return list
    }

    fun get(context: Context, id: Int) = all(context).firstOrNull { it.id == id }

    fun add(context: Context, a: Alarm): Alarm {
        val list = all(context)
        val made = a.copy(id = (list.maxOfOrNull { it.id } ?: 0) + 1)
        save(context, list + made)
        return made
    }

    fun change(context: Context, id: Int, f: (Alarm) -> Alarm): Alarm {
        val list = all(context)
        val was = list.firstOrNull { it.id == id } ?: throw NoSuchElementException("no alarm $id")
        val now = f(was)
        save(context, list.map { if (it.id == id) now else it })
        return now
    }

    fun remove(context: Context, id: Int): Alarm {
        val list = all(context)
        val was = list.firstOrNull { it.id == id } ?: throw NoSuchElementException("no alarm $id")
        cancel(context, was)
        save(context, list - was)
        return was
    }

    fun next(a: Alarm, now: LocalDateTime = LocalDateTime.now()): LocalDateTime? =
        AlarmTimes.next(a, now, a.snoozedUntil?.let(::local), a.exact?.let(::local))

    fun local(ms: Long): LocalDateTime = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDateTime()
    fun epoch(t: LocalDateTime): Long = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** What rings next, for Home and the lock screen. */
    fun soonest(context: Context): Pair<Alarm, LocalDateTime>? =
        all(context).mapNotNull { a -> next(a)?.let { a to it } }.minByOrNull { it.second }

    private fun ringIntent(context: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(
        context, 40_000 + id,
        Intent(context, AlarmRingReceiver::class.java).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun showIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 40_000,
        Intent(context, MainActivity::class.java).putExtra("screen", "alarms").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun cancel(context: Context, a: Alarm) =
        context.getSystemService(AlarmManager::class.java).cancel(ringIntent(context, a.id))

    /** Hands every alarm's next ring to Android (after any change, at boot, and when the time zone changes). */
    fun scheduleAll(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        val now = LocalDateTime.now()
        all(context).forEach { a ->
            val at = next(a, now)
            if (at == null) cancel(context, a)
            else am.setAlarmClock(AlarmManager.AlarmClockInfo(epoch(at), showIntent(context)), ringIntent(context, a.id))
        }
    }

    /** After it rang and was stopped: a one-off turns off, a repeating one waits for its next day. */
    fun stopped(context: Context, id: Int) {
        runCatching {
            change(context, id) { a -> if (a.repeats) a.copy(snoozedUntil = null) else a.copy(enabled = false, snoozedUntil = null, exact = null) }
        }
    }

    fun snoozed(context: Context, id: Int, minutes: Int = SNOOZE_MINUTES) {
        runCatching { change(context, id) { it.copy(snoozedUntil = System.currentTimeMillis() + minutes * 60_000L) } }
    }

    const val SNOOZE_MINUTES = 9

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        // Silent: the ringing service plays the alarm sound itself (so it loops and can be stopped).
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Ringing alarms", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            enableVibration(false)
            setBypassDnd(true)
        })
    }
}

/** An alarm's time came: ring it. Direct-boot aware, so alarms ring after a restart before unlocking. */
class AlarmRingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra("id", -1)
        val a = Alarms.get(context, id) ?: return
        if (!a.enabled) return
        AlarmRinging.start(context, a)
    }
}

/** Re-hands the alarms to Android after a restart, an update, or a clock or time-zone change. */
class AlarmBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Alarms.scheduleAll(context)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            runCatching { Reminders.get(context).scheduleAll() }
        }
    }
}
