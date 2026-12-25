@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.hejitech.kiln.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.BuildConfig
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.core.caps.Capabilities
import com.hejitech.kiln.core.plugins.PluginState
import com.hejitech.kiln.runtime.ModelSettings
import com.hejitech.kiln.runtime.PhoneModel
import com.hejitech.kiln.runtime.PhoneModelStatus
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.delay
import com.hejitech.kiln.broker.AuditEntry
import com.hejitech.kiln.core.plugins.Glance
import com.hejitech.kiln.core.plugins.Glances
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableLongStateOf
import java.util.Date

/**
 * The plugins the agent built: Kiln's answer to an app drawer. A library of cards (icon, name, what
 * it is, its glance), held to a readable width on a tablet, two to a row on a phone. Tap opens;
 * long press or ⋯ opens the plugin's sheet.
 */
@Composable
fun PluginsScreen(kiln: Kiln, onOpen: (String) -> Unit, onMenu: (String) -> Unit, onNew: () -> Unit = {}) {
    val changes by kiln.store.changes.collectAsState()
    // Files: read off the UI thread (#145).
    val read = rememberRead(changes) {
        val ps = kiln.store.list().filter { it.currentVersion != null }.sortedBy { it.currentVersion!!.manifest.name.lowercase() }
        ps to ps.associate { it.id to kiln.store.glance(it.id) }
    }
    val plugins = read.first
    val glances = read.second
    if (plugins.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Nothing built yet", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("Ask the agent for something you'll come back to (a timer, a list, a tracker) and it lands here.", color = K.dim, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp).widthIn(max = 420.dp))
            Text("Make one", color = K.onEmber, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 18.dp).clip(CircleShape).background(K.ember).clickable(onClick = onNew).padding(horizontal = 22.dp, vertical = 11.dp))
        }
        return
    }
    // Countdowns (a glance with `until`) tick; nothing else needs a clock.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val ticking = glances.values.any { it?.until != null }
    if (ticking) LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = minOf(maxWidth, 960.dp)
        val columns = if (w < 600.dp) 2 else (w / 300.dp).toInt().coerceIn(3, 4)
        LazyVerticalGrid(
            GridCells.Fixed(columns),
            modifier = Modifier.readable(960.dp).testTag("plugins-grid"),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (plugins.size == 1) "1 plugin" else "${plugins.size} plugins", color = K.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            items(plugins, key = { it.id }) { p ->
                PluginCard(p, glances[p.id], now, compact = columns == 2 && w < 600.dp, onOpen = { onOpen(p.id) }, onMenu = { onMenu(p.id) })
            }
            // Making another is one tap from the list of what's been made (#139): a fresh
            // conversation, opened on its build suggestions; the current one stays in History.
            item(key = "new") {
                Column(
                    Modifier.fillMaxWidth().height(if (columns == 2 && w < 600.dp) 222.dp else 216.dp).clip(RoundedCornerShape(18.dp))
                        .border(1.5.dp, K.line, RoundedCornerShape(18.dp)).clickable(onClick = onNew).padding(16.dp).testTag("plugin-new"),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(K.ember.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                        Text("+", color = K.ember, fontSize = 26.sp, fontWeight = FontWeight.Light)
                    }
                    Text("New plugin", color = K.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                    Text("Describe it; Origami builds it", color = K.dim, fontSize = 12.5.sp, lineHeight = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

@Composable
private fun PluginCard(p: PluginState, g: Glance?, now: Long, compact: Boolean, onOpen: () -> Unit, onMenu: () -> Unit) {
    val v = p.currentVersion!!
    val m = v.manifest
    val tint = pluginTint(p.id)
    Column(
        Modifier.fillMaxWidth().height(if (compact) 222.dp else 216.dp).paper(18.dp)
            .combinedClickable(onLongClick = onMenu, onClick = onOpen).padding(start = 16.dp, top = 16.dp, end = 6.dp, bottom = 16.dp)
            .testTag("plugin-card-${p.id}"),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(if (compact) 48.dp else 56.dp).clip(RoundedCornerShape(16.dp)).background(tint.copy(alpha = 0.14f))
                    .border(1.dp, tint.copy(alpha = 0.25f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) { PluginGlyph(m.icon, if (compact) 24.sp else 28.sp) }
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onMenu).testTag("plugin-menu-${p.id}"), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.MoreHoriz, "Details for ${m.name}", tint = K.dim, modifier = Modifier.size(20.dp))
            }
        }
        Row(Modifier.padding(top = 12.dp, end = 10.dp), verticalAlignment = Alignment.Bottom) {
            Text(m.name, color = K.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
        if (m.description.isNotBlank()) {
            Text(m.description, color = K.dim, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp, end = 10.dp))
        }
        Spacer(Modifier.weight(1f))
        if (g != null) {
            Box(Modifier.padding(top = 10.dp, end = 10.dp).fillMaxWidth().height(1.dp).background(K.line.copy(alpha = 0.6f)))
            // Narrow cards put the note under the value rather than cut it short ("Next alarm · …").
            if (compact) Column(Modifier.padding(top = 8.dp, end = 10.dp)) {
                Text(Glances.display(g, now), color = tint, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (g.text.isNotEmpty()) Text(g.text, color = K.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else Row(Modifier.padding(top = 10.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(Glances.display(g, now), color = tint, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (g.text.isNotEmpty()) Text("  " + g.text, color = K.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            g.progress?.let {
                Box(Modifier.padding(top = 8.dp, end = 10.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(K.line)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(it / 100f).clip(CircleShape).background(tint))
                }
            }
        }
    }
}

/**
 * A plugin's sheet, from a long press anywhere it shows (Home's cards and dock, All plugins): what
 * it can do, its versions, open, and remove. Remove asks once more; data collections stay.
 */
@Composable
fun PluginSheet(kiln: Kiln, id: String, onOpen: (String) -> Unit, onClose: () -> Unit) {
    val changes by kiln.store.changes.collectAsState()
    val p = remember(changes, id) { kiln.store.state(id) }
    val cur = p?.currentVersion ?: run { LaunchedEffect(Unit) { onClose() }; return }
    var confirm by remember(id) { mutableStateOf(false) }
    Box(
        Modifier.fillMaxSize().background(K.scrim.copy(alpha = 0.35f)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.systemBarsPadding().widthIn(max = 560.dp).fillMaxWidth().padding(10.dp).paper(22.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}.padding(18.dp).testTag("plugin-sheet"),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PluginGlyph(cur.manifest.icon, 30.sp)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(cur.manifest.name, color = K.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    if (cur.manifest.description.isNotBlank()) Text(cur.manifest.description, color = K.dim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Text("Can", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 2.dp))
            if (cur.approved.isEmpty()) Text("Nothing: no access to your phone or data", color = K.text, fontSize = 14.sp)
            cur.approved.forEach { Text("· " + Capabilities.describe(it), color = K.text, fontSize = 14.sp) }
            Text("Versions", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
            // In words (#120): "Version 4", when, and "In use" or "Go back to this". The newest three;
            // older ones on request (built-in plugins gain one with each Origami update).
            var older by remember(id) { mutableStateOf(false) }
            val all = p.versions.sortedByDescending { it.version }
            (if (older) all else all.take(3)).forEach { v ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Version ${v.version}", color = if (v.version == p.current) K.text else K.dim, fontSize = 14.sp, fontWeight = if (v.version == p.current) FontWeight.SemiBold else FontWeight.Normal)
                        Text(whenMade(v.createdAt), color = K.faint, fontSize = 12.sp)
                    }
                    when {
                        v.version == p.current -> Text("In use", color = K.ok, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        v.approved.isNotEmpty() || v.manifest.capabilities.isEmpty() -> Text(
                            "Go back to this", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(CircleShape).clickable { kiln.store.rollback(id, v.version) }.padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                        else -> Text("Not approved", color = K.faint, fontSize = 12.sp)
                    }
                }
            }
            if (all.size > 3 && !older) Text(
                "Show ${all.size - 3} older", color = K.dim, fontSize = 13.sp,
                modifier = Modifier.padding(top = 2.dp).clip(CircleShape).clickable { older = true }.padding(vertical = 6.dp),
            )
            if (!confirm) Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SheetButton("Remove", K.bad.copy(alpha = 0.12f), K.bad, Modifier.weight(1f).testTag("plugin-remove")) { confirm = true }
                SheetButton("Open", K.ember, K.onEmber, Modifier.weight(1f)) { onClose(); onOpen(id) }
            } else Column(Modifier.padding(top = 18.dp)) {
                Text("Remove ${cur.manifest.name} and all its versions? What it saved in your data collections stays.", color = K.text, fontSize = 14.sp)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SheetButton("Keep", K.panel2, K.text, Modifier.weight(1f)) { confirm = false }
                    SheetButton("Remove", K.bad, Color.White, Modifier.weight(1f).testTag("plugin-remove-confirm")) {
                        kiln.store.remove(id); kiln.home.forget(id)
                        kiln.audit.record(com.hejitech.kiln.broker.AuditEntry(System.currentTimeMillis(), "you", "plugin.remove", "plugin:$id", "allowed", "Removed ${cur.manifest.name}"))
                        onClose()
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetButton(label: String, bg: Color, fg: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.height(46.dp).clip(RoundedCornerShape(14.dp)).background(bg).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, color = fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** One row of Activity: a run of identical entries (same caller, summary, grant, outcome) in a row. */
private data class ActivityRun(val first: AuditEntry, val count: Int, val oldest: Long)

private sealed interface ActivityItem {
    data class Day(val label: String, val count: Int) : ActivityItem
    data class Line(val run: ActivityRun, val top: Boolean, val bottom: Boolean) : ActivityItem
}

private fun dayKey(t: Long): Int = Calendar.getInstance().run { timeInMillis = t; get(Calendar.YEAR) * 1000 + get(Calendar.DAY_OF_YEAR) }

private fun dayLabel(t: Long, now: Long): String {
    val k = dayKey(t)
    if (k == dayKey(now)) return "Today"
    if (k == dayKey(Calendar.getInstance().run { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -1); timeInMillis })) return "Yesterday"
    val sameYear = Calendar.getInstance().run { timeInMillis = t; get(Calendar.YEAR) } == Calendar.getInstance().run { timeInMillis = now; get(Calendar.YEAR) }
    val skeleton = if (sameYear) "EEEEMMMMd" else "EEEMMMdyyyy"
    return SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton), Locale.getDefault()).format(Date(t))
}

/** Newest first in, day headings and collapsed runs out. */
private fun activityItems(entries: List<AuditEntry>, now: Long): List<ActivityItem> {
    val out = ArrayList<ActivityItem>()
    entries.groupBy { dayKey(it.at) }.values.forEach { day ->
        val runs = ArrayList<ActivityRun>()
        // Routine use (allowed without asking: not high risk) is one row per day however it interleaves (#124): the
        // built-in plugins re-read the calendar, reminders and alarms each time they refresh, and
        // buried everything else. Anything that asked or was refused keeps its place in time.
        val routine = HashMap<List<String>, Int>()
        day.forEach { e ->
            // A plugin's version isn't part of who did it: an update mid-day is still the same Alarms.
            val key = listOf(e.caller.substringBefore('@'), e.summary, e.grant, e.outcome)
            val seen = routine[key]
            val last = runs.lastOrNull()
            when {
                seen != null -> runs[seen] = runs[seen].let { it.copy(count = it.count + 1, oldest = e.at) }
                last != null && last.first.caller.substringBefore('@') == e.caller.substringBefore('@') && last.first.summary == e.summary && last.first.grant == e.grant && last.first.outcome == e.outcome ->
                    runs[runs.size - 1] = last.copy(count = last.count + 1, oldest = e.at)
                else -> {
                    runs += ActivityRun(e, 1, e.at)
                    if (e.outcome == "allowed" && com.hejitech.kiln.core.caps.Capabilities.of(e.grant)?.risk.let { it != null && it != com.hejitech.kiln.core.caps.Risk.HIGH }) routine[key] = runs.lastIndex
                }
            }
        }
        out += ActivityItem.Day(dayLabel(day.first().at, now), day.size)
        runs.forEachIndexed { i, r -> out += ActivityItem.Line(r, top = i == 0, bottom = i == runs.lastIndex) }
    }
    return out
}

/**
 * Everything the broker did, newest first: who, what, and whether it was allowed. Grouped by day;
 * the same thing done again and again (a plugin reading its list each time it opens) is one row
 * with a count and the time it spans.
 */
@Composable
fun ActivityScreen(kiln: Kiln) {
    val entries by kiln.audit.entries.collectAsState()
    if (entries.isEmpty()) {
        Text("Nothing yet. Every use of the phone's hardware and your data shows up here.", color = K.dim, modifier = Modifier.padding(24.dp))
        return
    }
    val changes by kiln.store.changes.collectAsState()
    val names = rememberRead(changes) { kiln.store.list().mapNotNull { s -> s.currentVersion?.manifest?.let { s.id to it } }.toMap() }
    val items = remember(entries) { activityItems(entries.take(500), System.currentTimeMillis()) }
    val fmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    LazyColumn(Modifier.readable(760.dp).testTag("activity-list"), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 24.dp)) {
        items(items) { item ->
            when (item) {
                is ActivityItem.Day -> Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.label, color = K.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(if (item.count == 1) "1 event" else "${item.count} events", color = K.faint, fontSize = 12.sp)
                }
                is ActivityItem.Line -> ActivityRow(item, names, fmt)
            }
        }
    }
}

@Composable
private fun ActivityRow(item: ActivityItem.Line, names: Map<String, com.hejitech.kiln.core.caps.PluginManifest>, fmt: DateFormat) {
    val r = item.run
    val e = r.first
    val (color, label) = when (e.outcome) {
        "denied" -> K.bad to "denied"
        "asked-denied" -> K.bad to "you said no"
        "asked-allowed" -> K.ok to "you allowed"
        "auto-allowed" -> K.ok to "auto review allowed"
        "full-access" -> K.warn to "full access"
        "failed" -> K.warn to "failed"
        else -> K.ok to null
    }
    val pluginId = e.caller.takeIf { it.startsWith("plugin:") }?.removePrefix("plugin:")?.substringBefore('@')
    val m = pluginId?.let { names[it] }
    val who = when {
        m != null -> m.name
        pluginId != null -> pluginId
        e.caller == "agent" || e.caller == "kiln" -> "Origami" // the agent, and Origami itself (weather), as the product names them (#124)
        e.caller == "you" -> "You"
        else -> e.caller
    }
    val r16 = 16.dp
    val shape = RoundedCornerShape(topStart = if (item.top) r16 else 0.dp, topEnd = if (item.top) r16 else 0.dp, bottomStart = if (item.bottom) r16 else 0.dp, bottomEnd = if (item.bottom) r16 else 0.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(K.panel)) {
        if (!item.top) Box(Modifier.padding(start = 40.dp).fillMaxWidth().height(1.dp).background(K.line.copy(alpha = 0.55f)))
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            // Who and when on top, what it did in full under it, then how it was allowed, what it
            // used and how often, in words (#113).
            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (m != null) PluginGlyph(m.icon, 13.sp, Modifier.padding(end = 5.dp))
                    Text(who, color = K.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(fmt.format(Date(e.at)), color = K.faint, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                }
                Text(e.summary, color = K.text, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
                val meta = listOfNotNull(
                    com.hejitech.kiln.core.caps.Capabilities.label(e.grant).takeIf { it.isNotBlank() },
                    if (r.count > 1) "${r.count} times since ${fmt.format(Date(r.oldest))}" else null,
                ).joinToString("  ·  ")
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (label != null) Text(label.replaceFirstChar { it.uppercase() } + if (meta.isNotEmpty()) "  ·  " else "", color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text(meta, color = K.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** "Today, 11:04 PM", "Yesterday, 9:10 AM", or the date and time. */
private fun whenMade(at: Long): String {
    val day = Calendar.getInstance().apply { timeInMillis = at }
    val today = Calendar.getInstance()
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))
    fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    val yesterday = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    return when {
        same(day, today) -> "Today, $time"
        same(day, yesterday) -> "Yesterday, $time"
        else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(at)) + ", " + time
    }
}
