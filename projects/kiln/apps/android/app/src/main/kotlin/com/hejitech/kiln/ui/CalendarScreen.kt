package com.hejitech.kiln.ui

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.calendar.OrigamiCalendar
import com.hejitech.kiln.core.calendar.EventTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** An event on the screen: the day(s) it covers in local terms. */
private data class Shown(val e: OrigamiCalendar.Event, val first: LocalDate, val last: LocalDate)

private fun shown(e: OrigamiCalendar.Event): Shown {
    val zone = if (e.allDay) ZoneOffset.UTC else ZoneId.systemDefault()
    val first = Instant.ofEpochMilli(e.begin).atZone(zone).toLocalDate()
    val last = Instant.ofEpochMilli(maxOf(e.begin, e.end - 1)).atZone(zone).toLocalDate()
    return Shown(e, first, if (last.isBefore(first)) first else last)
}

private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

/**
 * Origami's calendar (decision #96): a month next to the chosen day's events on a tablet, the month
 * above them on a phone. It shows every calendar in Android's calendar store (Origami's own and any
 * synced one); new events go to the default calendar. Tap an event to change or remove it, + to add.
 */
@Composable
fun CalendarScreen(kiln: Kiln) {
    val cal = kiln.calendar
    val scope = rememberCoroutineScope()
    val changes by cal.changes.collectAsState()
    var month by remember { mutableStateOf(YearMonth.now()) }
    var day by remember { mutableStateOf(LocalDate.now()) }
    var editing by remember { mutableStateOf<Pair<LocalDate, OrigamiCalendar.Event?>?>(null) }
    var allowed by remember { mutableStateOf(cal.canRead()) }

    if (!allowed) {
        Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Origami needs the calendar permission to show and keep your events.", color = K.dim, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            Pill("Allow calendar") {
                scope.launch { allowed = kiln.permissions.ensure(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR) }
            }
        }
        return
    }

    val first = month.atDay(1).minusDays(7)
    val last = month.atEndOfMonth().plusDays(8)
    val events by produceState(emptyList<Shown>(), month, changes) {
        value = withContext(Dispatchers.IO) {
            val z = ZoneId.systemDefault()
            cal.events(first.atStartOfDay(z).toInstant().toEpochMilli(), last.atStartOfDay(z).toInstant().toEpochMilli(), 2000).map(::shown)
        }
    }
    val calendars by produceState(emptyList<OrigamiCalendar.Cal>(), changes) { value = withContext(Dispatchers.IO) { cal.calendars() } }
    val defaultId by produceState(-1L, changes) { value = withContext(Dispatchers.IO) { runCatching { cal.defaultCalendar().id }.getOrDefault(-1L) } }

    val pick: (LocalDate) -> Unit = { d -> day = d; if (YearMonth.from(d) != month) month = YearMonth.from(d) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        if (wide) {
            Row(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
                Column(Modifier.weight(0.56f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(end = 18.dp, bottom = 24.dp)) {
                    MonthHeader(month, onMonth = { month = it }, onToday = { pick(LocalDate.now()) })
                    MonthGrid(month, day, events, onPick = pick)
                    CalendarsList(calendars, defaultId) { id -> scope.launch(Dispatchers.IO) { cal.setDefault(id) } }
                }
                Box(Modifier.weight(0.44f).fillMaxHeight()) {
                    DayEvents(day, events, calendars, onOpen = { editing = day to it }, onAdd = { editing = day to null })
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                MonthHeader(month, onMonth = { month = it }, onToday = { pick(LocalDate.now()) })
                MonthGrid(month, day, events, compact = true, onPick = pick)
                Box(Modifier.weight(1f).padding(top = 8.dp)) {
                    DayEvents(day, events, calendars, onOpen = { editing = day to it }, onAdd = { editing = day to null })
                }
            }
        }
    }
    editing?.let { (d, e) -> EventSheet(kiln, d, e, calendars, defaultId, onClose = { editing = null }) }
}

@Composable
private fun MonthHeader(month: YearMonth, onMonth: (YearMonth) -> Unit, onToday: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            month.month.getDisplayName(TextStyle.FULL, Locale.US) + (if (month.year != LocalDate.now().year) " ${month.year}" else ""),
            color = K.text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).testTag("calendar-month"),
        )
        Pill("Today", quiet = true, onClick = onToday)
        Spacer(Modifier.width(6.dp))
        RoundButton(Icons.Outlined.ChevronLeft, "Previous month") { onMonth(month.minusMonths(1)) }
        RoundButton(Icons.Outlined.ChevronRight, "Next month") { onMonth(month.plusMonths(1)) }
    }
}

@Composable
private fun MonthGrid(month: YearMonth, selected: LocalDate, events: List<Shown>, compact: Boolean = false, onPick: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    // Weeks start on Sunday (US); the grid always shows whole weeks.
    val start = month.atDay(1).let { it.minusDays((it.dayOfWeek.value % 7).toLong()) }
    val weeks = ((month.atEndOfMonth().toEpochDay() - start.toEpochDay()) / 7 + 1).toInt()
    val byDay = remember(events) {
        val m = HashMap<LocalDate, MutableList<Shown>>()
        events.forEach { s -> var d = s.first; var n = 0; while (!d.isAfter(s.last) && n < 42) { m.getOrPut(d) { mutableListOf() }.add(s); d = d.plusDays(1); n++ } }
        m
    }
    Column(Modifier.fillMaxWidth().paper(18.dp).padding(8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            listOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY).forEach {
                Text(it.getDisplayName(TextStyle.SHORT, Locale.US), color = K.faint, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
            }
        }
        repeat(weeks) { w ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { i ->
                    val d = start.plusDays((w * 7 + i).toLong())
                    val inMonth = YearMonth.from(d) == month
                    val isSel = d == selected
                    val isToday = d == today
                    val dayEvents = byDay[d].orEmpty()
                    Column(
                        Modifier.weight(1f).then(if (compact) Modifier.height(46.dp) else Modifier.aspectRatio(1.15f)).padding(2.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSel) K.ember.copy(alpha = 0.13f) else Color.Transparent)
                            .clickable { onPick(d) }.padding(top = 5.dp).testTag("day-$d"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(26.dp).clip(CircleShape).background(if (isToday) K.ember else Color.Transparent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                d.dayOfMonth.toString(), fontSize = 13.5.sp,
                                fontWeight = if (isToday || isSel) FontWeight.SemiBold else FontWeight.Normal,
                                color = when { isToday -> K.onEmber; inMonth -> K.text; else -> K.faint },
                            )
                        }
                        if (!compact && dayEvents.isNotEmpty()) {
                            // The first event's title on a tablet; dots for the rest.
                            Text(
                                dayEvents.first().e.title, color = K.dim, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(top = 2.dp)) {
                            dayEvents.drop(if (compact) 0 else 1).take(3).forEach { s ->
                                Box(Modifier.size(5.dp).clip(CircleShape).background(Color(s.e.color or 0xFF000000.toInt())))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayEvents(day: LocalDate, events: List<Shown>, calendars: List<OrigamiCalendar.Cal>, onOpen: (OrigamiCalendar.Event) -> Unit, onAdd: () -> Unit) {
    val list = remember(day, events) {
        events.filter { !day.isBefore(it.first) && !day.isAfter(it.last) }.sortedWith(compareBy({ !it.e.allDay }, { it.e.begin }))
    }
    val names = remember(calendars) { calendars.associate { it.id to it.name } }
    val title = when (day) {
        LocalDate.now() -> "Today"
        LocalDate.now().plusDays(1) -> "Tomorrow"
        LocalDate.now().minusDays(1) -> "Yesterday"
        else -> day.format(DateTimeFormatter.ofPattern("EEEE", Locale.US))
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag("day-events"), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Column(Modifier.padding(top = 10.dp, bottom = 10.dp, start = 4.dp)) {
                    Text(title, color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(day.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US)), color = K.dim, fontSize = 13.sp)
                }
            }
            if (list.isEmpty()) item {
                Text("Nothing planned. Tap + or ask Origami to add something.", color = K.faint, fontSize = 14.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
            }
            items(list, key = { it.e.id.toString() + ":" + it.e.begin }) { s ->
                val e = s.e
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp).paper(14.dp).clickable { onOpen(e) }.padding(12.dp).testTag("event-${e.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.width(74.dp)) {
                        if (e.allDay) Text("All day", color = K.dim, fontSize = 13.sp)
                        else {
                            val z = ZoneId.systemDefault()
                            val b = Instant.ofEpochMilli(e.begin).atZone(z)
                            Text(if (s.first == day) b.format(TIME) else "…", color = K.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(Instant.ofEpochMilli(e.end).atZone(z).let { if (s.last == day) it.format(TIME) else "…" }, color = K.faint, fontSize = 12.sp)
                        }
                    }
                    Box(Modifier.width(4.dp).height(38.dp).clip(CircleShape).background(Color(e.color or 0xFF000000.toInt())))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(e.title, color = K.text, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (e.location.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Place, null, tint = K.faint, modifier = Modifier.size(13.dp))
                            Text(e.location, color = K.dim, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 3.dp))
                        }
                        names[e.calendarId]?.takeIf { calendars.size > 1 }?.let { Text(it, color = K.faint, fontSize = 11.5.sp) }
                    }
                }
            }
        }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 16.dp).size(56.dp).clip(RoundedCornerShape(18.dp)).background(K.ember)
                .clickable(onClick = onAdd).testTag("add-event"),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Add, "Add an event", tint = K.onEmber, modifier = Modifier.size(26.dp)) }
    }
}

@Composable
private fun CalendarsList(calendars: List<OrigamiCalendar.Cal>, defaultId: Long, onDefault: (Long) -> Unit) {
    if (calendars.isEmpty()) return
    Text("Calendars", color = K.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 6.dp))
    Column(Modifier.fillMaxWidth().paper(16.dp)) {
        calendars.forEachIndexed { i, c ->
            if (i > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(K.line.copy(alpha = 0.5f)))
            Row(
                Modifier.fillMaxWidth().clickable(enabled = c.writable) { onDefault(c.id) }.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(Color(c.color or 0xFF000000.toInt())))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(c.name, color = K.text, fontSize = 15.sp)
                    Text(
                        when { c.local -> "On this device only"; else -> c.account } + if (!c.writable) " · read-only" else "",
                        color = K.dim, fontSize = 12.sp,
                    )
                }
                if (c.id == defaultId) Text("New events", color = K.ember, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
    Text(
        "Syncing with iCloud, Google or another calendar service is coming; until then Origami's calendar stays on this device.",
        color = K.faint, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp),
    )
}

/** Add an event on [day], or change or remove [event]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EventSheet(kiln: Kiln, day: LocalDate, event: OrigamiCalendar.Event?, calendars: List<OrigamiCalendar.Cal>, defaultId: Long, onClose: () -> Unit) {
    val cal = kiln.calendar
    val scope = rememberCoroutineScope()
    val z = ZoneId.systemDefault()
    val now = LocalTime.now()
    val startAt = event?.let { if (it.allDay) null else Instant.ofEpochMilli(it.begin).atZone(z) }
    var title by remember { mutableStateOf(event?.title.orEmpty()) }
    var allDay by remember { mutableStateOf(event?.allDay ?: false) }
    var date by remember { mutableStateOf(event?.let { shown(it).first } ?: day) }
    var start by remember { mutableStateOf(startAt?.toLocalTime() ?: LocalTime.of(if (day == LocalDate.now()) (now.hour + 1).coerceAtMost(23) else 9, 0)) }
    var minutes by remember { mutableStateOf(event?.let { ((it.end - it.begin) / 60_000).toInt() }?.takeIf { !event.allDay } ?: 60) }
    var location by remember { mutableStateOf(event?.location.orEmpty()) }
    var notes by remember { mutableStateOf(event?.notes.orEmpty()) }
    var calId by remember { mutableStateOf(event?.calendarId ?: defaultId) }
    var error by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<String?>(null) }
    val writable = calendars.filter { it.writable }
    val readOnly = event != null && calendars.firstOrNull { it.id == event.calendarId }?.writable == false

    GlassSheet(onClose) {
        Text(if (event == null) "New event" else if (readOnly) event.title else "Event", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        if (readOnly) Text("This calendar is read-only.", color = K.dim, fontSize = 13.sp)
        Column(Modifier.verticalScroll(rememberScrollState())) {
            GlassField("Title", title, placeholder = "e.g. Dentist") { title = it }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("All day", color = K.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Switch(allDay, { allDay = it }, colors = SwitchDefaults.colors(checkedTrackColor = K.ember))
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Date", date.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.US)), Modifier.weight(1.4f)) { picking = "date" }
                if (!allDay) {
                    Choice("Starts", start.format(TIME), Modifier.weight(1f)) { picking = "start" }
                    Choice("Ends", start.plusMinutes(minutes.toLong()).format(TIME), Modifier.weight(1f)) { picking = "end" }
                }
            }
            GlassField("Where", location, placeholder = "Optional") { location = it }
            GlassField("Notes", notes, placeholder = "Optional") { notes = it }
            if (event == null && writable.size > 1) {
                Text("Calendar", color = K.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    writable.forEach { c -> Pill(c.name, quiet = c.id != calId) { calId = c.id } }
                }
            }
            error?.let { Text(it, color = K.bad, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (event != null && !readOnly) {
                    Row(
                        Modifier.clip(RoundedCornerShape(14.dp)).clickable {
                            scope.launch {
                                runCatching { withContext(Dispatchers.IO) { cal.remove(event.id) } }
                                    .onSuccess { onClose() }.onFailure { error = it.message }
                            }
                        }.padding(horizontal = 12.dp, vertical = 10.dp).testTag("delete-event"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Delete, null, tint = K.bad, modifier = Modifier.size(18.dp))
                        Text("Delete", color = K.bad, fontSize = 15.sp, modifier = Modifier.padding(start = 6.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
                if (!readOnly) Pill(if (event == null) "Add" else "Save") {
                    val t = if (allDay) EventTime.parse(date.toString())
                    else EventTime.parse(date.atTime(start).toString(), minutes = minutes)
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                if (event == null) cal.add(title.ifBlank { "Event" }, t, location, notes, calId.takeIf { it >= 0 })
                                else cal.change(event.id, title.ifBlank { "Event" }, t, location, notes)
                            }
                        }.onSuccess { onClose() }.onFailure { error = it.message }
                    }
                }
            }
        }
    }

    when (picking) {
        "date" -> {
            val st = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
            DatePickerDialog(
                onDismissRequest = { picking = null },
                confirmButton = {
                    TextButton({ st.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }; picking = null }) { Text("OK", color = K.ember) }
                },
                dismissButton = { TextButton({ picking = null }) { Text("Cancel", color = K.dim) } },
            ) { DatePicker(st) }
        }
        "start", "end" -> {
            val t0 = if (picking == "start") start else start.plusMinutes(minutes.toLong())
            val st = rememberTimePickerState(t0.hour, t0.minute, is24Hour = false)
            AlertDialog(
                onDismissRequest = { picking = null },
                confirmButton = {
                    TextButton({
                        val t = LocalTime.of(st.hour, st.minute)
                        if (picking == "start") start = t
                        else minutes = ((t.toSecondOfDay() - start.toSecondOfDay()) / 60).let { if (it <= 0) it + 24 * 60 else it }
                        picking = null
                    }) { Text("OK", color = K.ember) }
                },
                dismissButton = { TextButton({ picking = null }) { Text("Cancel", color = K.dim) } },
                text = { TimePicker(st) },
            )
        }
    }
}

@Composable
private fun Choice(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.padding(top = 4.dp).clip(RoundedCornerShape(14.dp)).background(K.text.copy(alpha = 0.05f)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp)) {
        Text(label, color = K.dim, fontSize = 11.5.sp)
        Text(value, color = K.text, fontSize = 15.sp, maxLines = 1)
    }
}

@Composable
private fun Pill(text: String, quiet: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).then(if (quiet) Modifier.border(1.dp, K.line, RoundedCornerShape(50)) else Modifier.background(K.ember))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
    ) { Text(text, color = if (quiet) K.text else K.onEmber, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
}

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = K.text, modifier = Modifier.size(22.dp))
    }
}
