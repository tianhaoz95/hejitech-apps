package com.hejitech.kiln.broker

import android.content.Context
import com.hejitech.kiln.clock.AlarmRinging
import com.hejitech.kiln.clock.Alarms
import com.hejitech.kiln.clock.Reminders
import com.hejitech.kiln.core.clock.Alarm
import com.hejitech.kiln.core.clock.AlarmTimes
import com.hejitech.kiln.core.clock.Reminder
import com.hejitech.kiln.core.clock.ReminderTimes
import com.hejitech.kiln.core.mcp.Schema
import com.hejitech.kiln.core.mcp.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Alarms and reminders as broker actions (decision #99): the agent's `phone_alarm_*` and
 * `phone_reminders_*` tools, and `kiln.alarms` / `kiln.reminders` for plugins (the bundled Alarms
 * and Reminders views among them). The data is Origami's ([Alarms], [Reminders]).
 */
class ClockActions(private val context: Context) {
    private val reminders get() = Reminders.get(context)

    fun all(): Map<String, Action> = listOf(
        alarmList(), alarmSet(), alarmChange(), alarmCancel(), alarmStop(),
        remindersList(), remindersAdd(), remindersChange(), remindersComplete(), remindersRemove(), remindersClear(),
    ).associateBy { it.name }

    // --- alarms ---

    private fun alarmJson(a: Alarm, now: LocalDateTime = LocalDateTime.now()) = obj(
        "id" to a.id, "time" to a.time, "label" to a.label,
        "days" to JsonArray(a.days.sorted().map { JsonPrimitive(DayOfWeek.of(it).name.lowercase().take(3)) }),
        "repeat" to AlarmTimes.describe(a), "date" to a.date, "enabled" to a.enabled,
        "next" to Alarms.next(a, now)?.let { it.withNano(0).toString() },
        "nextSpoken" to Alarms.next(a, now)?.let { spoken(it, true) },
        "snoozed" to (a.snoozedUntil?.let { it > System.currentTimeMillis() } == true), "by" to a.by,
    )

    private fun alarmList() = Action(
        "alarm.list", "The alarm clocks: each with its id, time (24-hour), repeat days, label, whether it's on, and when it rings next.",
        Schema.obj(props = emptyMap()), { "alarm" }, { "See your alarms" },
    ) {
        val now = LocalDateTime.now()
        JsonArray(Alarms.all(context).sortedWith(compareBy({ it.hour }, { it.minute })).map { alarmJson(it, now) })
    }

    private fun when_(a: JsonObject): Pair<Long?, Pair<Int, Int>?> {
        a.long("inMinutes")?.let { return System.currentTimeMillis() + it * 60_000 to null }
        a.int("inSeconds")?.let { return System.currentTimeMillis() + it * 1000L to null }
        a.str("at")?.takeIf { it.isNotBlank() }?.let { at ->
            val ms = runCatching { Instant.parse(at).toEpochMilli() }.getOrElse {
                runCatching { Alarms.epoch(LocalDateTime.parse(at.replace(' ', 'T'))) }
                    .getOrElse { throw BrokerException("\"at\" is a local time like 2026-12-22T07:30") }
            }
            return ms to null
        }
        a.str("time")?.takeIf { it.isNotBlank() }?.let { return null to (AlarmTimes.parseTime(it) ?: throw BrokerException("\"time\" is like 07:30 or 7:30 pm")) }
        throw BrokerException("give \"time\" (07:30, with \"days\" to repeat), \"at\", \"inMinutes\" or \"inSeconds\"")
    }

    private fun days(a: JsonObject): Set<Int>? = (a["days"] as? JsonArray)?.let { arr ->
        AlarmTimes.days(arr.mapNotNull { (it as? JsonPrimitive)?.content })
    } ?: a.str("days")?.takeIf { it.isNotBlank() }?.let { AlarmTimes.days(it.split(',', ' ').filter(String::isNotBlank)) }

    private fun relative(a: JsonObject): String? {
        a.long("inMinutes")?.let { m ->
            val h = m / 60; val r = m % 60
            fun unit(n: Long, w: String) = "$n $w${if (n == 1L) "" else "s"}"
            return "in " + listOfNotNull(unit(h, "hour").takeIf { h > 0 }, unit(r, "minute").takeIf { r > 0 || h == 0L }).joinToString(" ")
        }
        a.int("inSeconds")?.let { return "in $it second${if (it == 1) "" else "s"}" }
        return null
    }

    private fun alarmSet() = Action(
        "alarm.set",
        "Set an alarm clock: it rings full screen with sound, even if the phone sleeps. Either \"time\" (07:30, 24-hour or with am/pm) " +
            "with optional \"days\" to repeat ([\"mon\",\"wed\"], or [\"weekdays\"], [\"weekends\"], [\"every day\"]) or a \"date\" (2026-12-31) — " +
            "without either it rings the next time that time comes — or a one-off \"at\" (local 2026-12-22T07:30), \"inMinutes\" or \"inSeconds\" (a timer). " +
            "For something to do rather than to wake up to, use reminders.add.",
        Schema.obj(
            emptyList(),
            mapOf(
                "time" to Schema.str("Time of day, e.g. 07:30 or 6:45 am"),
                "days" to Schema.arr(Schema.str("mon … sun, weekdays, weekends or every day"), "Days it repeats"),
                "date" to Schema.str("A one-off on this local date (yyyy-MM-dd)"),
                "label" to Schema.str("What it's for (shown when it rings)"),
                "at" to Schema.str("A one-off at this local time, ISO 8601"),
                "inMinutes" to Schema.int("A one-off this many minutes from now"),
                "inSeconds" to Schema.int("A one-off this many seconds from now"),
            ),
        ),
        { "alarm" },
        // A relative time counts from when the person approves, so the sheet says "in 2 minutes" (#70).
        { a ->
            val what = a.str("label")?.takeIf { it.isNotBlank() }?.let { " \"$it\"" }.orEmpty()
            relative(a)?.let { "Set an alarm$what $it" } ?: runCatching {
                val (ms, hm) = when_(a)
                if (ms != null) "Set an alarm$what for ${spoken(Alarms.local(ms), true)}"
                else "Set an alarm$what for ${clock(hm!!.first, hm.second)}" + (days(a)?.takeIf { it.isNotEmpty() }?.let { ", ${AlarmTimes.describe(Alarm(0, 0, 0, days = it))}" }.orEmpty())
            }.getOrDefault("Set an alarm$what")
        },
    ) { a ->
        val (ms, hm) = when_(a)
        val label = a.str("label").orEmpty().take(100)
        val alarm = if (ms != null) {
            if (ms < System.currentTimeMillis() - 60_000) throw BrokerException("that time is in the past")
            val t = Alarms.local(ms)
            Alarm(0, t.hour, t.minute, label = label, exact = ms)
        } else {
            val date = a.str("date")?.takeIf { it.isNotBlank() }?.let { d -> runCatching { LocalDate.parse(d).toString() }.getOrElse { throw BrokerException("\"date\" is like 2026-12-31") } }
            Alarm(0, hm!!.first, hm.second, days = days(a).orEmpty(), date = date, label = label)
        }
        val made = Alarms.add(context, alarm)
        val next = Alarms.next(made) ?: run { Alarms.remove(context, made.id); throw BrokerException("that time is in the past") }
        obj(
            "id" to made.id, "ringsAt" to next.withNano(0).toString(), "alarm" to alarmJson(made),
            "say" to "Alarm set for ${spoken(next, true)}" + (relative(a)?.let { ", $it" } ?: "") + (if (made.repeats) ", ${AlarmTimes.describe(made).lowercase()}" else "") + ".",
        )
    }

    private fun alarmChange() = Action(
        "alarm.change", "Change an alarm by id: its time, repeat days, label, or turn it on or off (\"enabled\").",
        Schema.obj(
            listOf("id"),
            mapOf(
                "id" to Schema.int("Alarm id from alarm.list"),
                "time" to Schema.str("New time of day"),
                "days" to Schema.arr(Schema.str("mon … sun, weekdays, weekends or every day"), "New repeat days ([] for once)"),
                "label" to Schema.str("New label"),
                "enabled" to Schema.bool("On or off"),
            ),
        ),
        { "alarm" },
        { a ->
            val was = a.int("id")?.let { Alarms.get(context, it) }
            val name = was?.let { "the ${clock(it.hour, it.minute)} alarm" } ?: "an alarm"
            when {
                a.bool("enabled") == false -> "Turn off $name"
                a.bool("enabled") == true && a.str("time") == null -> "Turn on $name"
                else -> "Change $name"
            }
        },
    ) { a ->
        val id = a.int("id") ?: throw BrokerException("missing \"id\"")
        val hm = a.str("time")?.takeIf { it.isNotBlank() }?.let { AlarmTimes.parseTime(it) ?: throw BrokerException("\"time\" is like 07:30") }
        val ds = days(a)
        val changed = runCatching {
            Alarms.change(context, id) { was ->
                var n = was
                if (hm != null) n = n.copy(hour = hm.first, minute = hm.second, exact = null, snoozedUntil = null)
                if (ds != null) n = n.copy(days = ds, date = if (ds.isNotEmpty()) null else n.date)
                a.str("label")?.let { n = n.copy(label = it.take(100)) }
                a.bool("enabled")?.let { on -> n = n.copy(enabled = on, snoozedUntil = null, exact = if (on && (n.exact ?: 0) < System.currentTimeMillis()) null else n.exact) }
                n
            }
        }.getOrElse { throw BrokerException(it.message ?: "no alarm $id") }
        obj("alarm" to alarmJson(changed), "say" to (Alarms.next(changed)?.let { "It rings ${spoken(it, true)}." } ?: "It's off."))
    }

    private fun alarmCancel() = Action(
        "alarm.cancel", "Delete an alarm by id.",
        Schema.obj(listOf("id"), mapOf("id" to Schema.int("Alarm id from alarm.set or alarm.list"))),
        { "alarm" }, { a -> a.int("id")?.let { Alarms.get(context, it) }?.let { "Delete the ${clock(it.hour, it.minute)} alarm" } ?: "Delete an alarm" },
    ) { a ->
        val id = a.int("id") ?: throw BrokerException("missing \"id\"")
        runCatching { Alarms.remove(context, id) }.getOrElse { throw BrokerException("no alarm $id") }
        obj("cancelled" to id)
    }

    private fun alarmStop() = Action(
        "alarm.stop", "Stop the alarm that is ringing now, or snooze it (\"snooze\": true, ${Alarms.SNOOZE_MINUTES} minutes).",
        Schema.obj(props = mapOf("snooze" to Schema.bool("Snooze instead of stopping"))),
        { "alarm" }, { a -> if (a.bool("snooze") == true) "Snooze the alarm" else "Stop the alarm" },
    ) { a ->
        val ringing = AlarmRinging.ringing.value ?: throw BrokerException("no alarm is ringing")
        AlarmRinging.stop(context, snooze = a.bool("snooze") == true)
        obj("stopped" to ringing.id, "snoozed" to (a.bool("snooze") == true))
    }

    // --- reminders ---

    private fun reminderJson(r: Reminder, today: LocalDate = LocalDate.now()) = obj(
        "id" to r.id, "title" to r.title, "notes" to r.notes, "due" to r.due,
        "dueSpoken" to r.due?.let { d -> if (ReminderTimes.hasTime(d)) spoken(LocalDateTime.parse(d), true) else day(LocalDate.parse(d)) },
        "hasTime" to (r.due?.let(ReminderTimes::hasTime) == true),
        "overdue" to (r.due?.let { d -> !r.done && ReminderTimes.alertAt(d).isBefore(if (ReminderTimes.hasTime(d)) LocalDateTime.now() else today.atStartOfDay()) } == true),
        "repeat" to r.repeat, "list" to r.list, "flagged" to r.flagged, "done" to r.done, "by" to r.by,
    )

    private fun remindersList() = Action(
        "reminders.list",
        "The person's reminders (things to do), not done ones unless \"done\": true. Each has its id (to change, tick off or remove it), " +
            "title, notes, due (local date or date and time) with dueSpoken, overdue, repeat, list and flagged. Also the lists.",
        Schema.obj(props = mapOf(
            "list" to Schema.str("Only this list"),
            "done" to Schema.bool("Include ticked-off ones"),
            "days" to Schema.int("Only those due within this many days (and overdue ones)"),
        )),
        { "reminders" }, { a -> a.str("list")?.let { "Read your $it reminders" } ?: "Read your reminders" },
    ) { a ->
        val list = a.str("list")?.takeIf { it.isNotBlank() }
        val withDone = a.bool("done") == true
        val within = a.int("days")?.let { LocalDate.now().plusDays(it.toLong()) }
        val today = LocalDate.now()
        val rs = reminders.all().filter { r ->
            (withDone || !r.done) && (list == null || r.list.equals(list, true)) &&
                (within == null || r.due?.let { d -> !LocalDate.parse(d.take(10)).isAfter(within) } == true)
        }.sortedWith(compareBy<Reminder>({ it.done }, { it.due == null }, { it.due ?: "" }, { it.id }))
        obj(
            "reminders" to JsonArray(rs.map { reminderJson(it, today) }),
            "lists" to JsonArray(reminders.lists().map(::JsonPrimitive)),
            "say" to if (rs.isEmpty()) "No reminders${list?.let { " in $it" }.orEmpty()}." else "",
        )
    }

    private fun repeatArg(a: JsonObject): String? = a.str("repeat")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "none" && it != "never" }?.let { r ->
        r.takeIf { it in ReminderTimes.REPEATS } ?: throw BrokerException("\"repeat\" is one of ${ReminderTimes.REPEATS.joinToString()}")
    }

    private fun dueArg(a: JsonObject): String? = runCatching { ReminderTimes.normalize(a.str("due")) }.getOrElse { throw BrokerException(it.message ?: "bad due") }

    private fun remindersAdd() = Action(
        "reminders.add",
        "Add a reminder: something to do, optionally due on a date (2026-12-25: told at 9:00 that day) or at a time (2026-12-25T17:30: told then), " +
            "optionally repeating (daily, weekdays, weekly, monthly, yearly). Goes to the \"Reminders\" list unless \"list\" names another (made if new).",
        Schema.obj(
            listOf("title"),
            mapOf(
                "title" to Schema.str("What to do"),
                "due" to Schema.str("Local date or date and time"),
                "repeat" to Schema.str("daily | weekdays | weekly | monthly | yearly"),
                "notes" to Schema.str("More detail"),
                "list" to Schema.str("Which list (e.g. Groceries)"),
                "flagged" to Schema.bool("Mark as important"),
            ),
        ),
        { "reminders.write" },
        { a -> "Add a reminder \"${a.str("title").orEmpty().take(60)}\"" + (runCatching { dueArg(a) }.getOrNull()?.let { d -> if (ReminderTimes.hasTime(d)) " for ${spoken(LocalDateTime.parse(d), true)}" else " for ${day(LocalDate.parse(d))}" }.orEmpty()) },
    ) { a ->
        val title = a.str("title")?.trim()?.takeIf { it.isNotEmpty() } ?: throw BrokerException("missing \"title\"")
        val made = runCatching {
            reminders.add(Reminder(0, title.take(200), notes = a.str("notes").orEmpty().take(2000), due = dueArg(a), repeat = repeatArg(a),
                list = a.str("list")?.trim()?.takeIf { it.isNotEmpty() }?.take(40) ?: Reminders.DEFAULT_LIST, flagged = a.bool("flagged") == true))
        }.getOrElse { throw BrokerException(it.message ?: "couldn't add it") }
        obj("added" to reminderJson(made), "say" to "Added \"${made.title}\"" + (made.due?.let { d -> if (ReminderTimes.hasTime(d)) ", I'll remind you ${spoken(LocalDateTime.parse(d), true)}" else ", due ${day(LocalDate.parse(d))}" }.orEmpty()) + ".")
    }

    private fun remindersChange() = Action(
        "reminders.change",
        "Change a reminder by id: title, notes, due (\"\" clears it), repeat (\"none\" stops it), list or flagged.",
        Schema.obj(
            listOf("id"),
            mapOf(
                "id" to Schema.int("Reminder id from reminders.list"),
                "title" to Schema.str("New title"),
                "due" to Schema.str("New due date or date and time; \"\" for none"),
                "repeat" to Schema.str("daily | weekdays | weekly | monthly | yearly | none"),
                "notes" to Schema.str("New notes"),
                "list" to Schema.str("Move to this list"),
                "flagged" to Schema.bool("Important or not"),
            ),
        ),
        { "reminders.write" },
        { a -> "Change the reminder \"${a.long("id")?.let { reminders.get(it)?.title } ?: "?"}\"" },
    ) { a ->
        val id = a.long("id") ?: throw BrokerException("missing \"id\"")
        val due = if (a.containsKey("due")) dueArg(a) else null
        val changed = runCatching {
            reminders.change(id) { r ->
                var n = r
                a.str("title")?.trim()?.takeIf { it.isNotEmpty() }?.let { n = n.copy(title = it.take(200)) }
                a.str("notes")?.let { n = n.copy(notes = it.take(2000)) }
                if (a.containsKey("due")) n = n.copy(due = due, repeat = if (due == null) null else n.repeat)
                if (a.containsKey("repeat")) n = n.copy(repeat = repeatArg(a))
                a.str("list")?.trim()?.takeIf { it.isNotEmpty() }?.let { n = n.copy(list = it.take(40)) }
                a.bool("flagged")?.let { n = n.copy(flagged = it) }
                n
            }
        }.getOrElse { throw BrokerException(it.message ?: "no reminder $id") }
        obj("changed" to reminderJson(changed), "say" to "Changed.")
    }

    private fun remindersComplete() = Action(
        "reminders.complete",
        "Tick a reminder off by id (a repeating one moves to its next due), or bring it back with \"done\": false.",
        Schema.obj(listOf("id"), mapOf("id" to Schema.int("Reminder id"), "done" to Schema.bool("false to un-tick"))),
        { "reminders.write" },
        { a -> (if (a.bool("done") == false) "Bring back " else "Tick off ") + "\"${a.long("id")?.let { reminders.get(it)?.title } ?: "?"}\"" },
    ) { a ->
        val id = a.long("id") ?: throw BrokerException("missing \"id\"")
        val r = runCatching { reminders.complete(id, a.bool("done") != false) }.getOrElse { throw BrokerException(it.message ?: "no reminder $id") }
        obj("reminder" to reminderJson(r), "say" to when {
            !r.done && r.repeat != null && a.bool("done") != false -> "Done. Next: ${r.due?.let { d -> if (ReminderTimes.hasTime(d)) spoken(LocalDateTime.parse(d), true) else day(LocalDate.parse(d)) }}."
            r.done -> "Done."
            else -> "It's back on your list."
        })
    }

    private fun remindersRemove() = Action(
        "reminders.remove", "Delete a reminder by id.",
        Schema.obj(listOf("id"), mapOf("id" to Schema.int("Reminder id"))),
        { "reminders.write" }, { a -> "Delete the reminder \"${a.long("id")?.let { reminders.get(it)?.title } ?: "?"}\"" },
    ) { a ->
        val id = a.long("id") ?: throw BrokerException("missing \"id\"")
        val r = runCatching { reminders.remove(id) }.getOrElse { throw BrokerException(it.message ?: "no reminder $id") }
        obj("removed" to reminderJson(r))
    }

    private fun remindersClear() = Action(
        "reminders.clearDone", "Delete the ticked-off reminders (in one list, or all).",
        Schema.obj(props = mapOf("list" to Schema.str("Only this list"))),
        { "reminders.write" }, { a -> "Clear the done reminders" + (a.str("list")?.let { " in $it" }.orEmpty()) },
    ) { a ->
        obj("cleared" to reminders.clearDone(a.str("list")?.takeIf { it.isNotBlank() }))
    }

    // --- words ---

    private fun clock(h: Int, m: Int) = "${(h % 12).let { if (it == 0) 12 else it }}:${"%02d".format(m)} ${if (h < 12) "AM" else "PM"}"

    private fun day(d: LocalDate): String {
        val today = LocalDate.now()
        return when (d) {
            today -> "today"
            today.plusDays(1) -> "tomorrow"
            today.minusDays(1) -> "yesterday"
            else -> d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "EEEE, MMMM d" else "EEEE, MMMM d, yyyy", Locale.US))
        }
    }

    private fun spoken(t: LocalDateTime, withDay: Boolean) = clock(t.hour, t.minute) + if (withDay) " ${day(t.toLocalDate()).let { if (it == "today" || it == "tomorrow" || it == "yesterday") it else "on $it" }}" else ""

    private fun JsonObject.int(k: String) = this[k]?.let { (it as? JsonPrimitive)?.intOrNull }
    private fun JsonObject.long(k: String) = this[k]?.let { (it as? JsonPrimitive)?.longOrNull }
    private fun JsonObject.bool(k: String) = this[k]?.let { (it as? JsonPrimitive)?.booleanOrNull }

    private fun obj(vararg pairs: Pair<String, Any?>): JsonObject = buildJsonObject {
        pairs.forEach { (k, v) ->
            put(k, when (v) {
                null -> JsonNull
                is JsonElement -> v
                is String -> JsonPrimitive(v)
                is Number -> JsonPrimitive(v)
                is Boolean -> JsonPrimitive(v)
                else -> JsonPrimitive(v.toString())
            })
        }
    }

}
