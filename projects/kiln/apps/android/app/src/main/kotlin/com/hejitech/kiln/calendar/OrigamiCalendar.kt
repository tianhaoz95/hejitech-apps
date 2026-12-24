package com.hejitech.kiln.calendar

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.util.Log
import com.hejitech.kiln.core.calendar.EventTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.ZoneId

/**
 * Origami's calendar (decision #96). Everything lives in Android's own calendar store
 * (CalendarContract), which Home, the lock screen, the agent and plugins already read:
 *
 * - **Origami** is a local calendar Origami creates there on first use (account type LOCAL), so the
 *   person has a calendar with no account at all. It never leaves the device.
 * - A service the person syncs later (CalDAV: iCloud, Fastmail, Google…) is another account in the
 *   same store, with its own calendars next to Origami's; nothing that reads the store changes.
 *   On a stock phone, Google Calendar's and Outlook's synced calendars are already there.
 *
 * New events go to [defaultCalendar]: the one the person picked, else Origami's own.
 */
class OrigamiCalendar(private val context: Context) {

    data class Cal(val id: Long, val name: String, val account: String, val accountType: String, val color: Int, val writable: Boolean, val visible: Boolean) {
        val local get() = accountType == CalendarContract.ACCOUNT_TYPE_LOCAL
    }

    data class Event(
        val id: Long, val calendarId: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean,
        val location: String, val notes: String, val color: Int,
    )

    private val prefs = context.getSharedPreferences("kiln-calendar", Context.MODE_PRIVATE)

    /** Bumped whenever anything in the calendar store changes (any app, any sync). */
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes

    init {
        runCatching {
            context.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { _changes.value++ }
            })
        }
    }

    fun canRead() = granted(Manifest.permission.READ_CALENDAR)
    fun canWrite() = granted(Manifest.permission.WRITE_CALENDAR)
    private fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun calendars(): List<Cal> = if (!canRead()) emptyList() else buildList {
        context.contentResolver.query(
            Calendars.CONTENT_URI,
            arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE,
                Calendars.CALENDAR_COLOR, Calendars.CALENDAR_ACCESS_LEVEL, Calendars.VISIBLE),
            null, null, Calendars._ID + " ASC",
        )?.use { c ->
            while (c.moveToNext()) add(Cal(c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getString(3).orEmpty(),
                c.getInt(4), c.getInt(5) >= Calendars.CAL_ACCESS_CONTRIBUTOR, c.getInt(6) == 1))
        }
    }

    /** Origami's own local calendar, created the first time it's needed. */
    fun ensureOwn(): Cal {
        calendars().firstOrNull { it.local && it.account == ACCOUNT }?.let { return it }
        check(canWrite()) { "calendar permission is off for Origami" }
        val uri = Calendars.CONTENT_URI.asSyncAdapter(ACCOUNT, CalendarContract.ACCOUNT_TYPE_LOCAL)
        val v = ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, ACCOUNT)
            put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, "origami")
            put(Calendars.CALENDAR_DISPLAY_NAME, "Origami")
            put(Calendars.CALENDAR_COLOR, 0xFFD9573B.toInt()) // Origami's ember
            put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
            put(Calendars.OWNER_ACCOUNT, ACCOUNT)
            put(Calendars.VISIBLE, 1)
            put(Calendars.SYNC_EVENTS, 1)
            put(Calendars.CALENDAR_TIME_ZONE, ZoneId.systemDefault().id)
        }
        val id = ContentUris.parseId(context.contentResolver.insert(uri, v) ?: error("the calendar store refused a new calendar"))
        Log.i(TAG, "created Origami's calendar ($id)")
        return calendars().first { it.id == id }
    }

    /** Where new events go: the person's pick (if it still exists and takes events), else Origami's own. */
    fun defaultCalendar(): Cal {
        val picked = prefs.getLong("default", -1)
        return calendars().firstOrNull { it.id == picked && it.writable } ?: ensureOwn()
    }

    fun setDefault(id: Long) { prefs.edit().putLong("default", id).apply(); _changes.value++ }

    /** Events (each repeat as its own instance) from [from] to [to], visible calendars only. */
    fun events(from: Long, to: Long, limit: Int = 200): List<Event> = if (!canRead()) emptyList() else buildList {
        val uri = Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, from); ContentUris.appendId(it, to) }.build()
        context.contentResolver.query(
            uri,
            arrayOf(Instances.EVENT_ID, Instances.CALENDAR_ID, Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY,
                Instances.EVENT_LOCATION, Instances.DESCRIPTION, Instances.DISPLAY_COLOR, Instances.VISIBLE),
            null, null, Instances.BEGIN + " ASC",
        )?.use { c ->
            while (c.moveToNext() && size < limit) {
                if (c.getInt(9) == 0) continue
                add(Event(c.getLong(0), c.getLong(1), c.getString(2).orEmpty().ifBlank { "Busy" }, c.getLong(3), c.getLong(4),
                    c.getInt(5) == 1, c.getString(6).orEmpty(), c.getString(7).orEmpty(), c.getInt(8)))
            }
        }
    }

    fun event(id: Long): Event? = if (!canRead()) null else context.contentResolver.query(
        ContentUris.withAppendedId(Events.CONTENT_URI, id),
        arrayOf(Events._ID, Events.CALENDAR_ID, Events.TITLE, Events.DTSTART, Events.DTEND, Events.ALL_DAY, Events.EVENT_LOCATION,
            Events.DESCRIPTION, Events.DISPLAY_COLOR, Events.DELETED),
        null, null, null,
    )?.use { c ->
        if (!c.moveToFirst() || c.getInt(9) == 1) null
        else Event(c.getLong(0), c.getLong(1), c.getString(2).orEmpty(), c.getLong(3), c.getLong(4), c.getInt(5) == 1,
            c.getString(6).orEmpty(), c.getString(7).orEmpty(), c.getInt(8))
    }

    fun add(title: String, time: EventTime, location: String = "", notes: String = "", calendarId: Long? = null): Event {
        check(canWrite()) { "calendar permission is off for Origami" }
        val cal = calendarId?.let { id -> calendars().firstOrNull { it.id == id && it.writable } ?: error("no calendar $id that takes events") } ?: defaultCalendar()
        val v = ContentValues().apply {
            put(Events.CALENDAR_ID, cal.id)
            put(Events.TITLE, title.trim().ifBlank { "Event" })
            put(Events.DTSTART, time.start)
            put(Events.DTEND, time.end)
            put(Events.ALL_DAY, if (time.allDay) 1 else 0)
            put(Events.EVENT_TIMEZONE, time.zone)
            if (location.isNotBlank()) put(Events.EVENT_LOCATION, location.trim())
            if (notes.isNotBlank()) put(Events.DESCRIPTION, notes.trim())
        }
        val id = ContentUris.parseId(context.contentResolver.insert(Events.CONTENT_URI, v) ?: error("the calendar store refused the event"))
        return event(id) ?: error("the event wasn't saved")
    }

    /** Changes only what is given; returns the event as it is now. */
    fun change(id: Long, title: String? = null, time: EventTime? = null, location: String? = null, notes: String? = null): Event {
        check(canWrite()) { "calendar permission is off for Origami" }
        val before = event(id) ?: error("no event $id")
        val v = ContentValues().apply {
            title?.let { put(Events.TITLE, it.trim()) }
            time?.let {
                put(Events.DTSTART, it.start); put(Events.DTEND, it.end)
                put(Events.ALL_DAY, if (it.allDay) 1 else 0); put(Events.EVENT_TIMEZONE, it.zone)
            }
            location?.let { put(Events.EVENT_LOCATION, it.trim()) }
            notes?.let { put(Events.DESCRIPTION, it.trim()) }
        }
        if (v.size() > 0 && context.contentResolver.update(ContentUris.withAppendedId(Events.CONTENT_URI, id), v, null, null) < 1)
            error("the calendar store didn't change \"${before.title}\" (its calendar may be read-only)")
        return event(id) ?: before
    }

    fun remove(id: Long): Event {
        check(canWrite()) { "calendar permission is off for Origami" }
        val before = event(id) ?: error("no event $id")
        if (context.contentResolver.delete(ContentUris.withAppendedId(Events.CONTENT_URI, id), null, null) < 1)
            error("the calendar store didn't remove \"${before.title}\" (its calendar may be read-only)")
        return before
    }

    fun spoken(e: Event) = EventTime.spoken(e.begin, e.allDay)

    private fun Uri.asSyncAdapter(account: String, type: String): Uri = buildUpon()
        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(Calendars.ACCOUNT_NAME, account)
        .appendQueryParameter(Calendars.ACCOUNT_TYPE, type).build()

    companion object {
        const val ACCOUNT = "Origami"
        private const val TAG = "KilnCalendar"
    }
}
