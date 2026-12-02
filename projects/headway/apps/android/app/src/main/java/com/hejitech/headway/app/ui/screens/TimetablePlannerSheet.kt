package com.hejitech.headway.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.headway.app.HeadwayViewModel
import com.hejitech.headway.app.ui.theme.*
import com.hejitech.headway.core.model.StaticSchedule
import com.hejitech.headway.core.model.StaticScheduleTrain
import com.hejitech.headway.core.model.Station
import java.util.Calendar
import java.util.TimeZone

data class PlannerLaunch(
    val from: String,
    val to: String,
    val day: String, // "weekday" | "weekend"
    val hour: Int,
    val subtitle: String? = null
)

fun pacificServiceDay(epochMs: Long): String {
    val cal = Calendar.getInstance(TimeZone.getTimeZone("America/Los_Angeles")).apply { timeInMillis = epochMs }
    val dow = cal.get(Calendar.DAY_OF_WEEK)
    return if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) "weekend" else "weekday"
}

fun pacificHour(epochMs: Long): Int {
    val cal = Calendar.getInstance(TimeZone.getTimeZone("America/Los_Angeles")).apply { timeInMillis = epochMs }
    return cal.get(Calendar.HOUR_OF_DAY)
}

/** Proposal C: Time-Window Planner bottom sheet for Caltrain's static weekday/weekend timetable. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetablePlannerSheet(
    viewModel: HeadwayViewModel,
    stations: List<Station>,
    initial: PlannerLaunch,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var fromId by remember(initial) { mutableStateOf(initial.from) }
    var toId by remember(initial) { mutableStateOf(initial.to) }
    var day by remember(initial) { mutableStateOf(initial.day) }
    var anchor by remember { mutableStateOf("dep") } // "dep" | "arr"
    var hour by remember(initial) { mutableStateOf(initial.hour.coerceIn(5, 24)) }
    var schedule by remember { mutableStateOf<StaticSchedule?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(fromId, toId, day) {
        if (fromId == toId) {
            schedule = null
            error = null
            return@LaunchedEffect
        }
        loading = true
        error = null
        runCatching { viewModel.apiClient.getTimetable(fromId, toId, day) }
            .onSuccess { schedule = it }
            .onFailure { error = it.message ?: "Could not load timetable" }
        loading = false
    }

    val allTrains = schedule?.trains.orEmpty()
    val targetMin = hour * 60
    val matches = remember(allTrains, anchor, hour) {
        if (anchor == "dep") {
            allTrains.filter { it.depMin >= targetMin }.take(10)
        } else {
            allTrains.filter { it.arrMin <= targetMin }.takeLast(10).reversed()
        }
    }
    val buckets = remember(allTrains, anchor) {
        (5..24).map { h ->
            val list = allTrains.filter { t ->
                val ref = if (anchor == "dep") t.depMin else t.arrMin
                (ref / 60).coerceIn(5, 24) == h
            }
            h to list
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Plan a Trip", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        initial.subtitle?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = StatusGrey)
                        }
                    }
                    TextButton(onClick = onDismiss) { Text("Done", fontWeight = FontWeight.Bold) }
                }
            }

            item(key = "day") {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf("weekday" to "Weekday", "weekend" to "Weekend").forEachIndexed { i, (key, label) ->
                        SegmentedButton(
                            selected = day == key,
                            onClick = { day = key },
                            shape = SegmentedButtonDefaults.itemShape(index = i, count = 2)
                        ) { Text(label) }
                    }
                }
            }

            item(key = "pair") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StationDropdown(
                        label = "From",
                        stations = stations,
                        selectedId = fromId,
                        onSelect = { fromId = it },
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { val tmp = fromId; fromId = toId; toId = tmp },
                        modifier = Modifier.size(36.dp).clip(CircleShape).background(StatusGreen.copy(alpha = 0.14f))
                    ) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = "Swap stations", tint = StatusGreen)
                    }
                    StationDropdown(
                        label = "To",
                        stations = stations,
                        selectedId = toId,
                        onSelect = { toId = it },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item(key = "anchor") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                        listOf("dep" to "Leave after", "arr" to "Arrive by").forEachIndexed { i, (key, label) ->
                            SegmentedButton(
                                selected = anchor == key,
                                onClick = { anchor = key },
                                shape = SegmentedButtonDefaults.itemShape(index = i, count = 2)
                            ) { Text(label, maxLines = 1) }
                        }
                    }
                    HourDropdown(selectedHour = hour, onSelect = { hour = it })
                }
            }

            if (allTrains.isNotEmpty()) {
                item(key = "density") {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DarkSurfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Trains per hour · tap to jump", style = MaterialTheme.typography.labelSmall, color = StatusGrey)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    LegendDot(StatusRed, "EXP")
                                    LegendDot(StatusAmber, "LTD")
                                    LegendDot(StatusGreen, "LOC")
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().height(64.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                buckets.forEach { (h, list) ->
                                    val isSel = h == hour
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(if (isSel) StatusGreen.copy(alpha = 0.16f) else Color.Transparent)
                                            .clickable { hour = h }
                                            .padding(vertical = 3.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Bottom
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 1.dp),
                                            verticalArrangement = Arrangement.spacedBy(1.5.dp)
                                        ) {
                                            list.take(6).reversed().forEach { t ->
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(6.dp)
                                                        .clip(RoundedCornerShape(1.5.dp))
                                                        .background(kindColor(t.kind))
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            if (h % 3 == 0 || isSel) shortHourLabel(h) else "",
                                            fontSize = 8.5.sp,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isSel) StatusGreen else StatusGrey,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (loading && schedule == null) {
                item(key = "loading") {
                    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else if (error != null) {
                item(key = "error") {
                    Text(error!!, color = StatusRed, style = MaterialTheme.typography.bodySmall)
                }
            } else if (fromId == toId) {
                item(key = "same") {
                    Text("Pick two different stations above.", color = StatusGrey, modifier = Modifier.padding(vertical = 12.dp))
                }
            } else if (matches.isEmpty()) {
                item(key = "none") {
                    Text("No trains in this time window. Tap another hour bar above.", color = StatusGrey, modifier = Modifier.padding(vertical = 12.dp))
                }
            } else {
                item(key = "window-hdr") {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            if (anchor == "dep") "Departing after ${formatMin(targetMin)}" else "Arriving by ${formatMin(targetMin)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = StatusGrey
                        )
                        Text("${matches.size} of ${allTrains.size}", style = MaterialTheme.typography.labelMedium, color = StatusGrey)
                    }
                }
                val maxDur = (allTrains.maxOfOrNull { it.durationMin } ?: 1).coerceAtLeast(1)
                val minDur = allTrains.minOfOrNull { it.durationMin } ?: 0
                items(matches, key = { it.id }) { t ->
                    PlannerTrainCard(train = t, maxDuration = maxDur, isFastest = t.durationMin == minDur)
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun StationDropdown(
    label: String,
    stations: List<Station>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = stations.firstOrNull { it.id == selectedId }?.name ?: selectedId
    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(selected, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            stations.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.name) },
                    onClick = { expanded = false; onSelect(s.id) }
                )
            }
        }
    }
}

@Composable
private fun HourDropdown(selectedHour: Int, onSelect: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Text(longHourLabel(selectedHour), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            (5..24).forEach { h ->
                DropdownMenuItem(
                    text = { Text(longHourLabel(h), fontFamily = FontFamily.Monospace) },
                    onClick = { expanded = false; onSelect(h) }
                )
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = StatusGrey)
    }
}

@Composable
private fun PlannerTrainCard(train: StaticScheduleTrain, maxDuration: Int, isFastest: Boolean) {
    val badgeColor = kindColor(train.kind)
    val fraction = (train.durationMin.toFloat() / maxDuration.toFloat()).coerceIn(0.12f, 1f)
    Card(
        colors = CardDefaults.cardColors(containerColor = DarkSurfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(formatMin(train.depMin), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("→ ${formatMin(train.arrMin)}", style = MaterialTheme.typography.bodyMedium, color = StatusGrey)
                }
                Text(
                    formatDuration(train.durationMin) + if (isFastest) " · Fastest" else "",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isFastest) FontWeight.Bold else FontWeight.Medium,
                    color = if (isFastest) StatusGreen else StatusGrey,
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (isFastest) StatusGreen.copy(alpha = 0.16f) else StatusGrey.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        train.kind,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = badgeColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(badgeColor.copy(alpha = 0.16f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                    Text("#${train.train}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = StatusGrey)
                    Text(
                        "· ${if (train.stopsBetween == 0) "Nonstop" else "${train.stopsBetween} stop${if (train.stopsBetween == 1) "" else "s"}"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusGrey
                    )
                }
                if (train.overtaken) {
                    Text("Overtaken", style = MaterialTheme.typography.labelSmall, color = StatusAmber, fontWeight = FontWeight.SemiBold)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(StatusGrey.copy(alpha = 0.16f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(99.dp))
                        .background(badgeColor)
                )
            }
        }
    }
}

private fun kindColor(kind: String): Color = when (kind) {
    "EXP" -> StatusRed
    "LTD" -> StatusAmber
    "SCC" -> Color(0xFF64B5F6)
    else -> StatusGreen
}

private fun formatMin(mins: Int): String {
    val m = ((mins % 1440) + 1440) % 1440
    val h24 = m / 60
    val mm = m % 60
    val h12 = if (h24 % 12 == 0) 12 else h24 % 12
    return "$h12:${mm.toString().padStart(2, '0')}${if (h24 >= 12) "p" else "a"}"
}

private fun shortHourLabel(h: Int): String = if (h == 24) "12a" else "${if (h % 12 == 0) 12 else h % 12}${if (h >= 12) "p" else "a"}"

private fun longHourLabel(h: Int): String = if (h == 24) "12:00a" else "${if (h % 12 == 0) 12 else h % 12}:00${if (h >= 12) "p" else "a"}"

private fun formatDuration(d: Int): String = if (d >= 60) "${d / 60}h ${d % 60}m" else "${d}m"
