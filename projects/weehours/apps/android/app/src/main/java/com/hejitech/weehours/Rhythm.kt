package com.hejitech.weehours

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.weehours.core.DerivedLog
import com.hejitech.weehours.core.Household
import com.hejitech.weehours.core.LogEvent
import com.hejitech.weehours.core.Session
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Day ribbons: the iPhone's RhythmCompare.swift and TimelineDays.swift, and the web's logrhythm.ts.
 * Sleep as bars, feeds as ticks, diapers as dots, placed by clock time (0 to 1 across a day).
 */
object DayRibbon {
    enum class Kind { SLEEP, FEED, DIAPER, NURSING }
    /** `icon`: what the mark shows (bottle, nursing, solids, diaper; a moon at a sleep's start). */
    data class Mark(val kind: Kind, val from: Double, val to: Double, val event: UUID?, val icon: ImageVector? = null,
                    val parts: List<SidePart> = emptyList())
    /** One stretch of a nursing feed (0 to 1 across the day), by side. */
    data class SidePart(val from: Double, val to: Double, val side: String?)

    /** Nursing's side colors: left in the feed color, right in rose (NursingSides in RhythmCompare.swift). */
    val LeftColor get() = WeeColors.FeedOrange
    val RightColor = Color(0xFFD9577D)
    fun sideColor(side: String?): Color = when (side) { "right" -> RightColor; "left" -> LeftColor; else -> WeeColors.FeedOrange.copy(alpha = 0.5f) }

    /** A nursing feed's stretches between side switches, clipped to the day. Empty for a start that never finished. */
    fun nursingParts(s: Session, byId: Map<UUID, LogEvent>, now: Date, dayStart: Date): List<SidePart> {
        if (s.kind != Session.Kind.BREAST) return emptyList()
        val start = s.start ?: return emptyList()
        val next = nextDay(dayStart)
        val end = s.end ?: if (s.isOpen) now else start
        if (!end.after(start) || !end.after(dayStart) || !start.before(next)) return emptyList()
        val points = mutableListOf<Pair<Date, String?>>(start to (s.startEvent?.let { byId[it]?.string("side") } ?: s.sides.firstOrNull()))
        for (id in s.switchEvents) byId[id]?.let { points += it.occurredAt to it.string("side") }
        points.sortBy { it.first }
        val out = mutableListOf<SidePart>()
        points.forEachIndexed { i, (at, side) ->
            val to = if (i + 1 < points.size) points[i + 1].first else end
            val a = if (at.before(dayStart)) dayStart else at
            val b = if (to.after(next)) next else to
            if (b.after(a)) out += SidePart(frac(a, dayStart), if (b == next) 1.0 else frac(b, dayStart), side)
        }
        return out
    }

    fun dayStart(d: Date, back: Int = 0): Date = Calendar.getInstance().apply {
        time = d
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -back)
    }.time

    fun nextDay(d: Date): Date = Calendar.getInstance().apply { time = d; add(Calendar.DAY_OF_YEAR, 1) }.time

    fun frac(d: Date, dayStart: Date): Double {
        if (!d.after(dayStart)) return 0.0
        if (!d.before(nextDay(dayStart))) return 1.0
        val c = Calendar.getInstance().apply { time = d }
        return (c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)) / 1440.0
    }

    fun marks(log: DerivedLog, dayStart: Date, now: Date): List<Mark> {
        val next = nextDay(dayStart)
        val out = mutableListOf<Mark>()
        val byId = log.all.associateBy { it.id }
        for (s in log.sessions) {
            val parts = nursingParts(s, byId, now, dayStart)
            if (parts.isNotEmpty()) out += Mark(Kind.NURSING, parts.first().from, parts.last().to, s.startEvent, parts = parts)
        }
        for (s in log.sessions) {
            val start = s.start ?: continue
            if (s.kind == Session.Kind.SLEEP) {
                val end = s.end ?: if (s.isOpen) now else start
                if (!end.after(dayStart) || !start.before(next)) continue
                val a = if (start.before(dayStart)) dayStart else start
                val b = if (end.after(next)) next else end
                out += Mark(Kind.SLEEP, frac(a, dayStart), if (b == next) 1.0 else frac(b, dayStart), s.startEvent, Icons.Default.Bedtime)
            } else if (!s.anchor.before(dayStart) && s.anchor.before(next)) {
                val f = frac(s.anchor, dayStart)
                out += Mark(Kind.FEED, f, f, s.startEvent ?: s.endEvent, if (s.kind == Session.Kind.BREAST) Icons.Default.Favorite else Icons.Default.LocalDrink)
            }
        }
        for (e in log.counted) {
            if (e.type != "diaper" && e.type != "feed.solids") continue
            if (e.occurredAt.before(dayStart) || !e.occurredAt.before(next)) continue
            val f = frac(e.occurredAt, dayStart)
            out += Mark(if (e.type == "diaper") Kind.DIAPER else Kind.FEED, f, f, e.id, if (e.type == "diaper") Icons.Default.WaterDrop else Icons.Default.Restaurant)
        }
        return out
    }

    data class Totals(val sleepMin: Int, val feeds: Int, val ml: Double, val diapers: Int)

    /** Totals over [from, until): sleep minutes, feeds (bottle and nursing sessions, solids), ml and diapers. */
    fun totals(log: DerivedLog, household: Household, from: Date, until: Date): Totals {
        var sleep = 0L
        var feeds = 0
        var ml = 0.0
        for (s in log.sessions) {
            val start = s.start ?: continue
            if (s.kind == Session.Kind.SLEEP) {
                val end = s.end ?: if (s.isOpen) until else continue
                val a = maxOf(start.time, from.time)
                val b = minOf(end.time, until.time)
                if (b > a) sleep += b - a
            } else if (!s.anchor.before(from) && s.anchor.before(until)) {
                feeds += 1
                ml += s.consumedMl ?: 0.0
            }
        }
        var diapers = 0
        for (e in log.counted) {
            if (e.occurredAt.before(from) || !e.occurredAt.before(until)) continue
            if (e.type == "diaper") diapers += 1
            if (e.type == "feed.solids") feeds += 1
        }
        return Totals((sleep / 60000).toInt(), feeds, ml, diapers)
    }
}

private fun minutesText(m: Int): String = if (m >= 60) "${m / 60}h${(m % 60).toString().padStart(2, '0')}m" else "${m}m"

/** Night hours (21:00–07:00 wraps midnight) as one or two bands. */
private fun nightBands(h: Household): List<Pair<Double, Double>> {
    val s = h.nightStart / 1440.0
    val e = h.nightEnd / 1440.0
    return if (s > e) listOf(0.0 to e, s to 1.0) else listOf(s to e)
}

@Composable
private fun RibbonBar(
    marks: List<DayRibbon.Mark>,
    nowFrac: Double?,
    height: Dp,
    night: List<Pair<Double, Double>> = emptyList(),
    grid: Boolean = false,
    background: Color = MaterialTheme.colorScheme.surfaceVariant,
    onSelect: ((UUID) -> Unit)? = null,
    /** Two-finger zoom: times magnified, and the part of the day (0 to 1) at the left edge. */
    zoom: Float = 1f,
    lo: Double = 0.0,
) {
    val zoomed = zoom > 1.01f
    val accent = MaterialTheme.colorScheme.primary
    val ringColor = MaterialTheme.colorScheme.surface
    val line = MaterialTheme.colorScheme.onSurface
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .then(
                if (onSelect == null) Modifier else Modifier.pointerInput(marks, zoom, lo) {
                    detectTapGestures { p ->
                        val w = size.width.toFloat() * zoom
                        val x = lo + p.x / w
                        val point = marks.filter { it.kind != DayRibbon.Kind.SLEEP && it.kind != DayRibbon.Kind.NURSING }.minByOrNull { abs(it.from - x) }
                        val bar = marks.firstOrNull { (it.kind == DayRibbon.Kind.SLEEP || it.kind == DayRibbon.Kind.NURSING) && x >= it.from && x <= it.to }
                        val hit = if (point != null && abs(point.from - x) * w < 14.dp.toPx()) point else bar
                        hit?.event?.let(onSelect)
                    }
                }
            )
    ) {
        val w = maxWidth
        val k = w * zoom
        fun at(f: Double): Dp = k * (f - lo).toFloat()
        fun len(d: Double): Dp = k * d.toFloat()
        night.forEach { (a, b) ->
            Box(Modifier.offset(x = at(a)).width(len(b - a)).fillMaxHeight().background(WeeColors.SleepBlue.copy(alpha = 0.08f)))
        }
        if (grid) for (hr in listOf(3, 6, 9, 12, 15, 18, 21)) {
            Box(Modifier.offset(x = at(hr / 24.0)).width(1.dp).fillMaxHeight().background(line.copy(alpha = if (hr % 6 == 0) 0.1f else 0.05f)))
        }
        val mid = height / 2
        val dot = 16.dp
        fun dotX(f: Double): Dp = if (zoomed) at(f) - dot / 2 else minOf(w - dot, maxOf(0.dp, at(f) - dot / 2))
        for (m in marks) if (m.kind == DayRibbon.Kind.SLEEP) {
            val bw = maxOf(3.dp, len(m.to - m.from))
            Box(
                Modifier.offset(x = at(m.from), y = mid - 7.dp).width(bw).height(14.dp)
                    .clip(RoundedCornerShape(3.dp)).background(WeeColors.SleepBlue.copy(alpha = 0.85f)),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (bw >= 16.dp && m.icon != null) Icon(m.icon, null, tint = Color.White, modifier = Modifier.padding(start = 3.dp).size(9.dp))
            }
        }
        // Nursing: a strip from its heart to where it finished, just under the feed row, by side.
        for (m in marks) if (m.kind == DayRibbon.Kind.NURSING) for (p in m.parts) {
            val pw = maxOf(2.dp, len(p.to - p.from))
            if (p.side == "both") {
                Column(Modifier.offset(x = at(p.from), y = mid + 2.dp).width(pw).height(6.dp).clip(RoundedCornerShape(2.dp))) {
                    Box(Modifier.fillMaxWidth().weight(1f).background(DayRibbon.LeftColor))
                    Box(Modifier.fillMaxWidth().weight(1f).background(DayRibbon.RightColor))
                }
            } else {
                Box(Modifier.offset(x = at(p.from), y = mid + 2.dp).width(pw).height(6.dp).clip(RoundedCornerShape(2.dp)).background(DayRibbon.sideColor(p.side)))
            }
        }
        // Feeds a little above the middle, diapers below, so a change and a feed minutes apart both show.
        for (m in marks) if (m.kind != DayRibbon.Kind.SLEEP && m.kind != DayRibbon.Kind.NURSING) {
            val color = if (m.kind == DayRibbon.Kind.DIAPER) WeeColors.DiaperGreen else WeeColors.FeedOrange
            val y = mid - dot / 2 + if (m.kind == DayRibbon.Kind.DIAPER) 7.dp else (-7).dp
            Box(
                Modifier.offset(x = dotX(m.from), y = y).size(dot)
                    .border(1.5.dp, ringColor, CircleShape).padding(1.dp).clip(CircleShape).background(color),
                contentAlignment = Alignment.Center,
            ) {
                m.icon?.let { Icon(it, null, tint = Color.White, modifier = Modifier.size(9.dp)) }
            }
        }
        nowFrac?.let { Box(Modifier.offset(x = at(it) - 1.dp).width(2.dp).fillMaxHeight().background(if (onSelect == null) line.copy(alpha = 0.5f) else accent)) }
    }
}

/**
 * Now → Today vs yesterday: two ribbons, today up to now against yesterday up to the same time, with
 * totals. Swipe right for earlier days (two whole days compared), left to come back; Today returns.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RhythmCompareCard(model: AppModel) {
    val revision by model.revision.collectAsState()
    val now by model.nowTick.collectAsState()
    var back by remember { mutableIntStateOf(0) }
    val maxBack = 60
    val baby = remember(revision) { model.primaryBaby }
    val log = remember(revision, baby) { model.derived(baby.id) }
    val household = model.household
    val go = { by: Int -> back = (back + by).coerceIn(0, maxBack) }
    val threshold = with(LocalDensity.current) { 56.dp.toPx() }
    // Two-finger zoom on the ribbons, both days together so they stay lined up; zoomed in, one
    // finger slides along the day.
    var zoom by remember { mutableFloatStateOf(1f) }
    var lo by remember { mutableDoubleStateOf(0.0) }
    val clampLo = { x: Double -> x.coerceIn(0.0, maxOf(0.0, 1.0 - 1.0 / zoom)) }
    val zoomBy = { f: Float ->
        val mid = lo + 0.5 / zoom
        zoom = (zoom * f).coerceIn(1f, 24f)
        lo = clampLo(mid - 0.5 / zoom)
    }
    val labelWidth = with(LocalDensity.current) { 44.dp.toPx() }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                var dx = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dx = 0f },
                    onDragEnd = { if (zoom <= 1.01f) { if (dx > threshold) go(1) else if (dx < -threshold) go(-1) } },
                    onHorizontalDrag = { change, amount -> dx += amount; change.consume() },
                )
            }
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction("Previous day") { go(1); true },
                    CustomAccessibilityAction("Next day") { go(-1); true },
                    CustomAccessibilityAction("Zoom in") { zoomBy(2f); true },
                    CustomAccessibilityAction("Zoom out") { zoomBy(0.5f); true },
                )
            }
    ) {
        AnimatedContent(
            targetState = back,
            transitionSpec = {
                val dir = if (targetState > initialState) -1 else 1
                slideInHorizontally { -dir * it / 3 } togetherWith slideOutHorizontally { dir * it / 3 }
            },
            label = "rhythm",
        ) { b ->
            val live = b == 0
            val today = DayRibbon.dayStart(now, b)
            val yesterday = DayRibbon.dayStart(now, b + 1)
            val end = DayRibbon.nextDay(today)
            val cutoff = if (live) now else end
            val yCut = Date(yesterday.time + (cutoff.time - today.time))
            val t = DayRibbon.totals(log, household, today, cutoff)
            val y = DayRibbon.totals(log, household, yesterday, yCut)
            val short = SimpleDateFormat("EEE", Locale.getDefault())
            val long = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
            val title = when {
                live -> "Today vs yesterday"
                b == 1 -> "Yesterday vs ${long.format(yesterday)}"
                else -> "${long.format(today)} vs ${long.format(yesterday)}"
            }
            val labels = if (live) "Today" to "Yest" else if (b == 1) "Yest" to short.format(yesterday) else short.format(today) to short.format(yesterday)
            val nowFrac = if (live) DayRibbon.frac(now, today) else null
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Legend()
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("rhythmRibbons").pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var panning = false
                            var travel = Offset.Zero
                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                val plotW = (size.width - labelWidth).coerceAtLeast(1f)
                                if (pressed.size >= 2) {
                                    // keep the moment between the fingers where it is
                                    val z = event.calculateZoom()
                                    if (z != 1f) {
                                        val ax = ((event.calculateCentroid(useCurrent = true).x - labelWidth) / plotW).coerceIn(0f, 1f)
                                        val at = lo + ax / zoom
                                        zoom = (zoom * z).coerceIn(1f, 24f)
                                        lo = clampLo(at - ax / zoom)
                                    }
                                    event.changes.forEach { it.consume() }
                                } else if (pressed.size == 1 && zoom > 1.01f) {
                                    val ch = pressed[0]
                                    val d = ch.positionChange()
                                    travel += d
                                    if (!panning && abs(travel.x) > viewConfiguration.touchSlop && abs(travel.x) > abs(travel.y)) panning = true
                                    if (panning) {
                                        lo = clampLo(lo - d.x / (plotW * zoom))
                                        ch.consume()
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                            if (zoom < 1.05f) { zoom = 1f; lo = 0.0 }
                        }
                    },
                ) {
                    listOf(labels.first to DayRibbon.marks(log, today, cutoff), labels.second to DayRibbon.marks(log, yesterday, yCut)).forEach { (lbl, marks) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(lbl, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(44.dp))
                            RibbonBar(marks, nowFrac, 30.dp, zoom = zoom, lo = lo)
                        }
                    }
                    ZoomHourLabels(start = 44.dp, zoom = zoom, lo = lo)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Stat("Sleep ${minutesText(t.sleepMin)}", delta(t.sleepMin - y.sleepMin) { minutesText(abs(it)) }, WeeColors.SleepBlue)
                    Stat("${t.feeds} feed${if (t.feeds == 1) "" else "s"}", delta(t.feeds - y.feeds) { "$it" }, WeeColors.FeedOrange)
                    Stat("${t.diapers} diaper${if (t.diapers == 1) "" else "s"}", delta(t.diapers - y.diapers) { "$it" }, WeeColors.DiaperGreen)
                    if (log.sessions.any { it.kind == Session.Kind.BREAST && !it.anchor.before(yesterday) && it.anchor.before(end) }) SideKey()
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (live) "Compared with yesterday up to ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(now)} · swipe for other days"
                        else "Whole days compared · swipe for more",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (zoom > 1.01f) TextButton(onClick = { zoom = 1f; lo = 0.0 }) { Text("Reset zoom") }
                    if (!live) TextButton(onClick = { back = 0 }) { Text("Today") }
                }
            }
        }
    }
}

private fun delta(d: Int, fmt: (Int) -> String): String = when {
    d == 0 -> "same"
    d > 0 -> "+${fmt(d)}"
    else -> "−${fmt(abs(d))}"
}

@Composable
private fun Stat(text: String, delta: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
        Text(delta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
    }
}

/** Nursing's side colors, as short strips like the ribbon's. */
@Composable
private fun SideKey() {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("Left" to DayRibbon.LeftColor, "Right" to DayRibbon.RightColor).forEach { (l, c) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.width(12.dp).height(6.dp).clip(RoundedCornerShape(2.dp)).background(c))
                Text(l, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Legend() {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Sleep" to WeeColors.SleepBlue, "Feed" to WeeColors.FeedOrange, "Diaper" to WeeColors.DiaperGreen).forEach { (l, c) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(c))
                Text(l, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun hourLabel(h: Int): String {
    val d = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, 0) }.time
    return SimpleDateFormat("ha", Locale.getDefault()).format(d).lowercase(Locale.getDefault()).replace("m", "").replace(" ", "")
}

@Composable
private fun HourLabels(start: Dp, hours: List<Int> = listOf(0, 6, 12, 18)) {
    Row(Modifier.fillMaxWidth()) {
        Spacer(Modifier.width(start))
        BoxWithConstraints(Modifier.weight(1f).height(16.dp)) {
            hours.forEach { h ->
                Text(hourLabel(h), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.offset(x = (maxWidth * (h / 24f)) - if (h == 0) 0.dp else 8.dp))
            }
        }
    }
}

/**
 * Timeline → Days: one 24-hour row per day, newest at the top, aligned by clock time so the days line
 * up, with the household's night hours shaded. Tap a mark to open its entry. Each row is its own lazy
 * item, so TimelineView loads earlier days as the list nears the end (back to the birth date).
 */
object DaysTimeline {
    /** How many days back the rows go: the child's birth, else a year (at most three). */
    fun limit(birth: Date?, now: Date): Int {
        birth ?: return 366
        val days = ((DayRibbon.dayStart(now).time - DayRibbon.dayStart(birth).time) / 86_400_000.0).roundToLong().toInt()
        return (days + 1).coerceIn(1, 3 * 366)
    }

    private val top = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
    private val bottom = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)

    @Composable
    fun Header(now: Date, nursing: Boolean = false) {
        Column(Modifier.fillMaxWidth().clip(top).background(MaterialTheme.colorScheme.surface).padding(start = 12.dp, end = 12.dp, top = 10.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(SimpleDateFormat("MMM", Locale.getDefault()).format(now), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(44.dp))
                Box(Modifier.weight(1f)) { HourLabels(0.dp, listOf(0, 3, 6, 9, 12, 15, 18, 21)) }
            }
            if (nursing) Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.End) { SideKey() }
            HorizontalDivider(Modifier.padding(top = 4.dp))
        }
    }

    @Composable
    fun Day(log: DerivedLog, household: Household, now: Date, back: Int, onSelect: (LogEvent) -> Unit) {
        val night = remember(household.nightStart, household.nightEnd) { nightBands(household) }
        val day = remember(now.time / 60_000, back) { DayRibbon.dayStart(now, back) }
        val marks = remember(log, day, now.time / 60_000) { DayRibbon.marks(log, day, now) }
        val isToday = back == 0
        val dom = Calendar.getInstance().apply { time = day }.get(Calendar.DAY_OF_MONTH)
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp)) {
            if (dom == 1 && !isToday) HorizontalDivider(thickness = 2.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(44.dp).semantics {
                    contentDescription = "${SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(day)}: " +
                        "${marks.count { it.kind == DayRibbon.Kind.FEED }} feeds, ${marks.count { it.kind == DayRibbon.Kind.DIAPER }} diapers, " +
                        "${marks.count { it.kind == DayRibbon.Kind.SLEEP }} sleeps"
                },
            ) {
                Column(Modifier.width(44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        SimpleDateFormat(if (dom == 1) "MMM" else "EEE", Locale.getDefault()).format(day), fontSize = 10.sp,
                        fontWeight = if (dom == 1) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (dom == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("$dom", fontWeight = FontWeight.SemiBold,
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
                val byId = remember(log) { log.all.associateBy { it.id } }
                RibbonBar(
                    marks, if (isToday) DayRibbon.frac(now, day) else null, 32.dp, night = night, grid = true,
                    background = Color.Transparent,
                    onSelect = { id -> byId[id]?.let(onSelect) },
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        }
    }

    @Composable
    fun End(text: String) {
        Box(Modifier.fillMaxWidth().clip(bottom).background(MaterialTheme.colorScheme.surface).padding(14.dp), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 0…24 hours as "12a", "6p" or "9:30". */
internal fun clockLabel(hours: Double): String {
    val total = Math.round(hours * 60).toInt() % 1440
    val h = total / 60
    val m = total % 60
    val h12 = if (h % 12 == 0) 12 else h % 12
    return if (m == 0) "$h12${if (h < 12) "a" else "p"}" else "$h12:${m.toString().padStart(2, '0')}"
}

/** Times under the zoomable ribbons: every 6 hours at 1×, down to every 10 minutes zoomed all the way in. */
@Composable
private fun ZoomHourLabels(start: Dp, zoom: Float, lo: Double) {
    val span = 24.0 / zoom
    val from = lo * 24
    val step = listOf(6.0, 3.0, 2.0, 1.0, 0.5, 0.25, 1.0 / 6).firstOrNull { span / it >= 3 } ?: (1.0 / 6)
    val ticks = generateSequence(Math.ceil(from / step - 1e-9) * step) { it + step }.takeWhile { it <= from + span + 1e-6 }.toList()
    Row(Modifier.fillMaxWidth()) {
        Spacer(Modifier.width(start))
        BoxWithConstraints(Modifier.weight(1f).height(16.dp)) {
            val w = maxWidth
            ticks.forEach { h ->
                val x = w * ((h - from) / span).toFloat()
                Text(clockLabel(h), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    modifier = Modifier.offset(x = (x - 14.dp).coerceIn(0.dp, w - 28.dp)))
            }
        }
    }
}
