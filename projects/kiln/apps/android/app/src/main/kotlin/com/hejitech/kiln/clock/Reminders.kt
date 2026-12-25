package com.hejitech.kiln.clock

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.hejitech.kiln.R
import com.hejitech.kiln.core.acp.KilnJson
import com.hejitech.kiln.core.clock.Reminder
import com.hejitech.kiln.core.clock.ReminderTimes
import com.hejitech.kiln.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Origami's reminders (decision #99): things to do, with an optional due date or time and a
 * repeat. Kept here (`files/reminders.json`); Android is told only when to wake Origami to say one
 * is due, and the notification can tick it off or put it off an hour. The view is the bundled
 * Reminders plugin; the agent and plugins reach them through the broker (`reminders.*`).
 */
class Reminders private constructor(private val context: Context) {
    @Serializable
    private data class Saved(val reminders: List<Reminder> = emptyList(), val told: Map<Long, String> = emptyMap(), val lists: List<String> = listOf(DEFAULT_LIST))

    private val file = File(context.filesDir, "reminders.json")
    private val state = MutableStateFlow(load())
    val changes: StateFlow<List<Reminder>> get() = _list
    private val _list = MutableStateFlow(state.value.reminders)

    private fun load(): Saved = if (file.exists()) runCatching { KilnJson.decodeFromString(Saved.serializer(), file.readText()) }.getOrDefault(Saved()) else Saved()

    @Synchronized
    private fun save(s: Saved) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(KilnJson.encodeToString(Saved.serializer(), s))
        tmp.renameTo(file)
        state.value = s
        _list.value = s.reminders
    }

    fun all(): List<Reminder> = state.value.reminders
    fun lists(): List<String> = (state.value.lists + all().map { it.list }).distinct()
    fun get(id: Long) = all().firstOrNull { it.id == id }

    @Synchronized
    fun add(r: Reminder): Reminder {
        val s = state.value
        val made = r.copy(
            id = (s.reminders.maxOfOrNull { it.id } ?: 0) + 1,
            due = ReminderTimes.normalize(r.due),
            created = System.currentTimeMillis(),
        )
        made.repeat?.let { require(it in ReminderTimes.REPEATS) { "repeat is one of ${ReminderTimes.REPEATS.joinToString()}" } }
        require(made.repeat == null || made.due != null) { "a repeating reminder needs a due date" }
        save(s.copy(reminders = s.reminders + made, lists = (s.lists + made.list).distinct()))
        schedule(made)
        return made
    }

    @Synchronized
    fun change(id: Long, f: (Reminder) -> Reminder): Reminder {
        val s = state.value
        val was = s.reminders.firstOrNull { it.id == id } ?: throw NoSuchElementException("no reminder $id")
        val now = f(was).let { it.copy(id = was.id, due = ReminderTimes.normalize(it.due)) }
        now.repeat?.let { require(it in ReminderTimes.REPEATS) { "repeat is one of ${ReminderTimes.REPEATS.joinToString()}" } }
        // A new due time is told again.
        val told = if (now.due != was.due) s.told - id else s.told
        save(s.copy(reminders = s.reminders.map { if (it.id == id) now else it }, told = told, lists = (s.lists + now.list).distinct()))
        schedule(now)
        return now
    }

    /**
     * Ticks one off. A repeating one moves to its next due instead (and says so); undoing
     * (`done = false`) brings a ticked-off one back.
     */
    @Synchronized
    fun complete(id: Long, done: Boolean = true): Reminder {
        val r = get(id) ?: throw NoSuchElementException("no reminder $id")
        val due = r.due; val repeat = r.repeat
        if (done) context.getSystemService(NotificationManager::class.java).cancel(noteId(id))
        if (done && repeat != null && due != null) {
            return change(id) { it.copy(due = ReminderTimes.next(due, repeat, LocalDateTime.now())) }
        }
        return change(id) { it.copy(done = done, doneAt = if (done) System.currentTimeMillis() else null) }
    }

    @Synchronized
    fun remove(id: Long): Reminder {
        val s = state.value
        val was = s.reminders.firstOrNull { it.id == id } ?: throw NoSuchElementException("no reminder $id")
        cancel(was)
        context.getSystemService(NotificationManager::class.java).cancel(noteId(id))
        save(s.copy(reminders = s.reminders - was, told = s.told - id))
        return was
    }

    /** Clears the ticked-off ones (in one list, or all). */
    @Synchronized
    fun clearDone(list: String?): Int {
        val s = state.value
        val gone = s.reminders.filter { it.done && (list == null || it.list == list) }
        save(s.copy(reminders = s.reminders - gone.toSet(), told = s.told - gone.map { it.id }.toSet()))
        return gone.size
    }

    @Synchronized
    fun addList(name: String) { val s = state.value; save(s.copy(lists = (s.lists + name).distinct())) }

    // --- telling the person ---

    private fun noteId(id: Long) = 50_000 + (id % 100_000).toInt()

    private fun alertIntent(id: Long): PendingIntent = PendingIntent.getBroadcast(
        context, noteId(id), Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.DUE).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun cancel(r: Reminder) = context.getSystemService(AlarmManager::class.java).cancel(alertIntent(r.id))

    private fun schedule(r: Reminder) {
        val due = r.due
        if (r.done || due == null) { cancel(r); return }
        if (state.value.told[r.id] == due) return
        val at = ReminderTimes.alertAt(due).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val am = context.getSystemService(AlarmManager::class.java)
        if (at <= System.currentTimeMillis()) { tell(r); return }
        if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alertIntent(r.id))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alertIntent(r.id))
    }

    fun scheduleAll() = all().forEach(::schedule)

    /** The notification for a reminder that's due, with Done and "In 1 hour". */
    @Synchronized
    fun tell(r: Reminder) {
        val due = r.due ?: return
        if (r.done) return
        val s = state.value
        save(s.copy(told = s.told + (r.id to due)))
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH))
        }
        fun act(what: String) = PendingIntent.getBroadcast(
            context, noteId(r.id) + what.hashCode() % 1000, Intent(context, ReminderReceiver::class.java).setAction(what).putExtra("id", r.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            context, noteId(r.id), Intent(context, MainActivity::class.java).putExtra("screen", "reminders").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        nm.notify(noteId(r.id), NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(r.title)
            .setContentText(r.notes.ifBlank { if (ReminderTimes.hasTime(due)) "Reminder" else "Due today" })
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, "Done", act(ReminderReceiver.DONE))
            .addAction(0, "In 1 hour", act(ReminderReceiver.LATER))
            .build())
    }

    /** Puts a due one off: due again in an hour (a dated one gets a time). */
    fun later(id: Long) {
        val at = LocalDateTime.now().plusHours(1).withSecond(0).withNano(0)
        change(id) { it.copy(due = at.toString().take(16)) }
        context.getSystemService(NotificationManager::class.java).cancel(noteId(id))
    }

    companion object {
        const val CHANNEL = "reminders"
        const val DEFAULT_LIST = "Reminders"
        @Volatile private var one: Reminders? = null
        fun get(context: Context): Reminders = one ?: synchronized(this) { one ?: Reminders(context.applicationContext).also { one = it } }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("id", -1)
        val r = Reminders.get(context)
        runCatching {
            when (intent.action) {
                DUE -> r.get(id)?.let(r::tell)
                DONE -> r.complete(id)
                LATER -> r.later(id)
            }
        }.onFailure { android.util.Log.w("KilnReminders", "${intent.action} $id", it) }
        if (intent.action != DUE) context.getSystemService(NotificationManager::class.java).cancel(50_000 + (id % 100_000).toInt())
    }

    companion object {
        const val DUE = "com.hejitech.kiln.reminder.DUE"
        const val DONE = "com.hejitech.kiln.reminder.DONE"
        const val LATER = "com.hejitech.kiln.reminder.LATER"
    }
}
