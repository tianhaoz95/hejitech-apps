package com.hejitech.weehours

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hejitech.weehours.core.Baby
import com.hejitech.weehours.core.EventRegistry
import com.hejitech.weehours.core.FieldValue
import com.hejitech.weehours.core.LogEvent
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The 20 baby teeth as the spec lists them (`teething.tooth` options): the upper arch then the lower,
 * each from the child's right to their left (left to right for someone facing the child).
 */
object Teeth {
    data class Tooth(val key: String, val label: String, val index: Int) {
        val upper get() = index < 10
        val kind: String get() = listOf("central_incisor", "lateral_incisor", "canine", "first_molar", "second_molar").firstOrNull { key.endsWith(it) } ?: "canine"
    }

    val all: List<Tooth> by lazy {
        val opts = EventRegistry.shared.type("teething")?.fields?.firstOrNull { it.key == "tooth" }?.options.orEmpty()
        opts.mapIndexed { i, o -> Tooth(o.key, o.label, i) }
    }

    fun tooth(key: String?) = all.firstOrNull { it.key == key }

    fun color(kind: String) = when (kind) {
        "central_incisor" -> Color(0xFFED6B61)
        "lateral_incisor" -> Color(0xFFF59E4C)
        "canine" -> Color(0xFFE6BF40)
        "first_molar" -> Color(0xFF8CC25C)
        else -> Color(0xFF59ADBF)
    }

    sealed class State {
        object None : State()
        data class Coming(val at: Date) : State()
        data class Erupted(val at: Date) : State()
    }

    /** Came through on a tooth's first "erupted" entry (a tooth without a stage counts as came through), else coming in. */
    fun states(events: List<LogEvent>): Map<String, State> {
        val out = mutableMapOf<String, State>()
        for (e in events.filter { it.type == "teething" }.sortedBy { it.occurredAt }) {
            val key = (e.fields["tooth"] as? FieldValue.Str)?.value ?: continue
            if (out[key] is State.Erupted) continue
            val erupted = ((e.fields["stage"] as? FieldValue.Str)?.value ?: "erupted") == "erupted"
            out[key] = if (erupted) State.Erupted(e.occurredAt) else State.Coming(e.occurredAt)
        }
        return out
    }

    /** "1y 2m 30d (week 66)": the child's age on that day. */
    fun age(at: Date, birth: Date?): String? {
        if (birth == null || at.before(birth)) return null
        val b = Calendar.getInstance().apply { time = birth }
        val d = Calendar.getInstance().apply { time = at }
        var y = d.get(Calendar.YEAR) - b.get(Calendar.YEAR)
        var m = d.get(Calendar.MONTH) - b.get(Calendar.MONTH)
        var day = d.get(Calendar.DAY_OF_MONTH) - b.get(Calendar.DAY_OF_MONTH)
        if (day < 0) {
            m -= 1
            val prev = (d.clone() as Calendar).apply { add(Calendar.MONTH, -1) }
            day += prev.getActualMaximum(Calendar.DAY_OF_MONTH)
        }
        if (m < 0) { y -= 1; m += 12 }
        val days = ((at.time - birth.time) / 86_400_000L).toInt()
        val parts = buildList {
            if (y > 0) add("${y}y")
            if (m > 0 || y > 0) add("${m}m")
            add("${day}d")
        }
        return parts.joinToString(" ") + " (week ${days / 7 + 1})"
    }

    fun dateText(d: Date): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(d)
}

/** The two arches as an oval: came through is filled, coming in outlined in the tooth's colour, the rest dashed. */
@Composable
fun ToothChart(states: Map<String, Teeth.State>, selected: String?, onSelect: ((String?) -> Unit)?, modifier: Modifier = Modifier) {
    val dashed = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
    val outline = MaterialTheme.colorScheme.outline
    val accent = WeeColors.Amber
    Canvas(
        modifier = modifier
            .size(width = 230.dp, height = 236.dp)
            .semantics { contentDescription = "Tooth chart, ${states.values.count { it is Teeth.State.Erupted }} of 20 teeth" }
            .pointerInput(onSelect) {
                if (onSelect != null) detectTapGestures { p ->
                    val hit = Teeth.all.minByOrNull { t -> place(t, size.width.toFloat(), size.height.toFloat()).first.let { hypot(it.x - p.x, it.y - p.y) } }
                    val c = hit?.let { place(it, size.width.toFloat(), size.height.toFloat()).first }
                    if (hit != null && c != null && hypot(c.x - p.x, c.y - p.y) < 30.dp.toPx()) onSelect(if (selected == hit.key) null else hit.key)
                }
            }
    ) {
        for (t in Teeth.all) {
            val (c, angle) = place(t, size.width, size.height)
            val s = size.width / 230f
            val (w, h) = when (t.kind) {
                "second_molar" -> 27f to 24f
                "first_molar" -> 24f to 21f
                "canine" -> 18f to 19f
                "lateral_incisor" -> 17f to 18f
                else -> 19f to 18f
            }
            val sz = Size(w * s, h * s)
            val tl = Offset(c.x - sz.width / 2, c.y - sz.height / 2)
            val r = CornerRadius(minOf(sz.width, sz.height) * 0.45f)
            val color = Teeth.color(t.kind)
            rotate(degrees = (angle * 180 / PI).toFloat(), pivot = c) {
                when (states[t.key] ?: Teeth.State.None) {
                    is Teeth.State.Erupted -> drawRoundRect(color, tl, sz, r)
                    is Teeth.State.Coming -> {
                        drawRoundRect(color.copy(alpha = 0.18f), tl, sz, r)
                        drawRoundRect(color, tl, sz, r, style = Stroke(width = 2 * density))
                    }
                    Teeth.State.None -> drawRoundRect(outline.copy(alpha = 0.6f), tl, sz, r, style = Stroke(width = 1.2f * density, pathEffect = dashed))
                }
                if (selected == t.key) {
                    val pad = 4 * density
                    drawRoundRect(accent, Offset(tl.x - pad, tl.y - pad), Size(sz.width + 2 * pad, sz.height + 2 * pad), CornerRadius(r.x + pad), style = Stroke(width = 2.5f * density))
                }
            }
        }
    }
}

/** Where a tooth sits on the oval (centre, rotation in radians): molars at the back, incisors at the front. */
private fun place(t: Teeth.Tooth, w: Float, h: Float): Pair<Offset, Double> {
    val i = (if (t.upper) t.index else t.index - 10).toDouble()
    val margin = w * 16f / 230f
    val a = w / 2 - margin
    val b = h / 2 - margin
    val gap = h * 0.05
    val phi = PI * (0.97 - 0.94 * (i + 0.5) / 10)
    val x = w / 2 + a * cos(phi)
    val dy = b * sin(phi) + gap
    val y = if (t.upper) h / 2 - dy else h / 2 + dy
    val angle = if (t.upper) -(PI / 2 - phi) else (PI / 2 - phi)
    return Offset(x.toFloat(), y.toFloat()) to angle
}

/** Teething: tap a tooth on the chart, say it's coming in or came through (and when); the teeth that came through below. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeethingSheet(model: AppModel, onDismiss: () -> Unit) {
    val revision by model.revision.collectAsState()
    val babies = remember(revision) { model.shownBabies.filter { !it.isExpected }.ifEmpty { listOf(model.primaryBaby) } }
    var babyId by remember { mutableStateOf(babies.first().id) }
    val baby: Baby = babies.firstOrNull { it.id == babyId } ?: babies.first()
    val events = remember(revision, baby.id) { model.derived(baby.id).effective.filter { it.type == "teething" } }
    val states = remember(events) { Teeth.states(events) }
    val erupted = Teeth.all.mapNotNull { t -> (states[t.key] as? Teeth.State.Erupted)?.let { t to it.at } }.sortedByDescending { it.second }
    var selected by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var at by remember { mutableStateOf(Date()) }
    var picking by remember { mutableStateOf(false) }

    fun select(key: String?) { selected = key; note = ""; at = Date() }

    fun logTooth(t: Teeth.Tooth, stage: String) {
        val f = mutableMapOf<String, FieldValue>("tooth" to FieldValue.Str(t.key), "stage" to FieldValue.Str(stage))
        if (note.isNotBlank()) f["note"] = FieldValue.Str(note.trim())
        val today = Calendar.getInstance()
        val day = Calendar.getInstance().apply { time = at }
        val sameDay = today.get(Calendar.YEAR) == day.get(Calendar.YEAR) && today.get(Calendar.DAY_OF_YEAR) == day.get(Calendar.DAY_OF_YEAR)
        val time = if (sameDay) Date() else day.apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }.time
        model.logCare("teething", f, babyId = baby.id, at = time)
        select(null)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("${baby.name}'s teeth", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (babies.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    babies.forEach { b -> FilterChip(selected = b.id == baby.id, onClick = { babyId = b.id; select(null) }, label = { Text(b.name) }) }
                }
            }
            Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${erupted.size} of 20 teeth", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        LegendBox(filled = true); Text(" Came through  ", style = MaterialTheme.typography.labelSmall)
                        LegendBox(filled = false); Text(" Coming", style = MaterialTheme.typography.labelSmall)
                    }
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        ToothChart(states, selected, onSelect = { select(it) })
                        Text("Upper\n\nLower", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                    if (selected == null) {
                        Text("Tap a tooth to log it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
                    }
                }
            }

            val t = Teeth.tooth(selected)
            if (t != null) {
                val state = states[t.key] ?: Teeth.State.None
                Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(14.dp).background(Teeth.color(t.kind), RoundedCornerShape(4.dp)))
                            Spacer(Modifier.width(8.dp))
                            Text(t.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            IconButton(onClick = { select(null) }) { Icon(Icons.Default.Close, contentDescription = "Close") }
                        }
                        when (state) {
                            is Teeth.State.Erupted -> Text("Came through ${Teeth.dateText(state.at)}" + (Teeth.age(state.at, baby.birthDate)?.let { " · $it" } ?: ""), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            is Teeth.State.Coming -> Text("Coming in since ${Teeth.dateText(state.at)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Teeth.State.None -> {}
                        }
                        if (state !is Teeth.State.Erupted) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("When", modifier = Modifier.weight(1f))
                                OutlinedButton(onClick = { picking = true }) { Text(Teeth.dateText(at)) }
                            }
                            OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Signs or notes (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (state is Teeth.State.None) OutlinedButton(onClick = { logTooth(t, "coming") }, modifier = Modifier.weight(1f)) { Text("Coming in") }
                                Button(onClick = { logTooth(t, "erupted") }, modifier = Modifier.weight(1f)) { Text("Came through") }
                            }
                        }
                        if (state !is Teeth.State.None) {
                            TextButton(onClick = {
                                events.filter { (it.fields["tooth"] as? FieldValue.Str)?.value == t.key && model.mayChange(it) }.forEach { model.undoEvent(it.id) }
                                select(null)
                            }) { Text("Remove this tooth's entries", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            } else {
                Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Teething signs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Sore gums, drooling, chewing… (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button(onClick = {
                            model.logCare("teething", if (note.isBlank()) emptyMap() else mapOf("note" to FieldValue.Str(note.trim())), babyId = baby.id)
                            onDismiss()
                        }, modifier = Modifier.fillMaxWidth()) { Text("Log teething now") }
                    }
                }
            }

            if (erupted.isNotEmpty()) {
                Card(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Came through", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        erupted.forEach { (tooth, d) ->
                            Row(Modifier.fillMaxWidth().clickable { select(tooth.key) }, verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(14.dp).background(Teeth.color(tooth.kind), RoundedCornerShape(4.dp)))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(tooth.label)
                                    Text(Teeth.age(d, baby.birthDate) ?: Teeth.dateText(d), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(Teeth.dateText(d), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.size(16.dp))
        }
    }

    if (picking) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = at.time,
            selectableDates = object : androidx.compose.material3.SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    utcTimeMillis <= System.currentTimeMillis() && (baby.birthDate == null || utcTimeMillis >= baby.birthDate!!.time - 86_400_000L)
            }
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        // the picker gives UTC midnight; keep that calendar day in local time
                        val utc = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = ms }
                        at = Calendar.getInstance().apply { set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), 12, 0, 0) }.time
                    }
                    picking = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } }
        ) { DatePicker(state = state) }
    }
}

@Composable
private fun LegendBox(filled: Boolean) {
    val c = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(10.dp)) {
        if (filled) drawRoundRect(c, cornerRadius = CornerRadius(3 * density))
        else drawRoundRect(c, cornerRadius = CornerRadius(3 * density), style = Stroke(width = 1.5f * density))
    }
}
