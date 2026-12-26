package com.hejitech.weehours

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Height
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.PanoramaFishEye
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.weehours.core.Baby
import com.hejitech.weehours.core.EventRegistry
import com.hejitech.weehours.core.FieldValue
import com.hejitech.weehours.core.Household
import com.hejitech.weehours.core.Session
import com.hejitech.weehours.core.StatusSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max

/** The iPhone app's tile colors, so Now's buttons look the same on both. */
object TileColors {
    val Feed = Color(0xFFFAB373)
    val Diaper = Color(0xFF73BFF2)
    val Sleep = Color(0xFF9E94F2)
    val Other = Color(0xFF8CD9A6)
    val Growth = Color(0xFFF5CC6B)
    val Accent = Color(0xFFF29E66)
}

/** Age the way the iPhone title bar shows it: "5 days", "4 weeks", "3 months". */
fun ageText(birth: Date, now: Date = Date()): String {
    val days = max(0L, (now.time - birth.time) / 86_400_000L).toInt()
    return when {
        days == 1 -> "1 day"
        days < 14 -> "$days days"
        days < 120 -> "${days / 7} weeks"
        else -> "${days / 30} months"
    }
}

/**
 * Now's header, as on iPhone and the web: a small row of actions with the age at the right, then
 * the children's names as the title with the child switcher beside them.
 */
@Composable
fun NowHeader(
    model: AppModel,
    onCustomize: () -> Unit,
    onDoctorVisit: () -> Unit
) {
    val revision by model.revision.collectAsState()
    val now by model.nowTick.collectAsState()
    val syncing by model.syncInProgress.collectAsState()
    val selected by model.selectedBabyIds.collectAsState()
    val several = remember(revision) { model.activeBabies.size > 1 }
    // The children being logged for, as the web app's header names the one shown.
    val babies = remember(revision, selected) { model.shownBabies }
    val title = if (babies.size > 3) model.household.name else Household.names(babies)
    val births = babies.mapNotNull { it.birthDate }.map { SimpleDateFormat("yyyyMMdd", Locale.US).format(it) }.toSet()
    val age = when {
        births.size == 1 && babies.all { it.birthDate != null } -> ageText(babies.first().birthDate!!, now)
        babies.size == 1 && babies[0].dueDate != null -> {
            val left = max(0L, (babies[0].dueDate!!.time - now.time) / 86_400_000L)
            "${left}d to due date"
        }
        else -> null
    }
    var menu by remember { mutableStateOf(false) }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onCustomize) {
                Icon(Icons.Default.DashboardCustomize, contentDescription = "Arrange Now", tint = TileColors.Accent)
            }
            IconButton(onClick = { model.toggleNightHud() }) {
                Icon(Icons.Default.NightlightRound, contentDescription = "Night screen")
            }
            if (age != null) {
                Text(age, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                     modifier = Modifier.padding(horizontal = 4.dp))
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Doctor visit summary") }, onClick = { menu = false; onDoctorVisit() })
                    if (model.supabase.isAuthenticated) {
                        DropdownMenuItem(text = { Text(if (syncing) "Syncing…" else "Sync now") }, enabled = !syncing,
                                         onClick = { menu = false; model.syncNow() })
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = when {
                    // beside the switcher: smaller as the names get longer, so they still fit
                    !several || title.length <= 7 -> MaterialTheme.typography.headlineLarge
                    title.length <= 9 -> MaterialTheme.typography.headlineMedium
                    title.length <= 13 -> MaterialTheme.typography.headlineSmall
                    else -> MaterialTheme.typography.titleLarge
                },
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (several) ChildSwitch(model)
        }
    }
}

/**
 * The status card. One child: today's status line and who's on duty. Several: a card per child
 * (tap one to log for it), then who's on duty. Same as the iPhone app.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun NowStatus(model: AppModel) {
    val revision by model.revision.collectAsState()
    val now by model.nowTick.collectAsState()
    val selected by model.selectedBabyIds.collectAsState()
    val babies = remember(revision) { model.activeBabies }
    if (babies.size <= 1) {
        val b = babies.firstOrNull() ?: model.primaryBaby
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(model.statusLine(b.id, now), style = MaterialTheme.typography.titleMedium.copy(fontSize = 20.sp), fontWeight = FontWeight.SemiBold)
            DutyRow(model)
        }
    } else {
        // Several children: the status of the ones being logged for (the switcher is beside the
        // title; these cards don't switch, so there's one switcher, as on the web).
        val shown = remember(revision, selected) { model.shownBabies }
        if (shown.size == 1) {
            val b = shown[0]
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(model.statusLine(b.id, now), style = MaterialTheme.typography.titleMedium.copy(fontSize = 20.sp), fontWeight = FontWeight.SemiBold)
                DutyRow(model)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                shown.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { b -> ChildCard(model, b, model.statusLine(b.id, now), modifier = Modifier.weight(1f)) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                Box(Modifier.padding(horizontal = 4.dp)) { DutyRow(model) }
            }
        }
    }
}

@Composable
private fun ChildCard(model: AppModel, baby: Baby, line: String, modifier: Modifier) {
    val color = WeeColors.childColor(baby.color)
    val parts = line.split(" · ")
    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 96.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(color))
            Text(baby.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Text(parts.first(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2)
        if (parts.size > 1) {
            Text(parts.drop(1).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                 color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}

/** Who is on duty, a note for the next shift, and "I've got it" / "Hand off". */
@Composable
fun DutyRow(model: AppModel) {
    val revision by model.revision.collectAsState()
    val duty = remember(revision) { model.derived(null).duty }
    val onDuty = duty?.caregiver
    var editingNote by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(if (onDuty == null) Icons.Default.Groups else Icons.Default.HowToReg, contentDescription = null,
             tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Text(
            if (onDuty == null) "Nobody on duty · reminders go to everyone" else "${model.household.caregiverName(onDuty)} is on duty",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        SmallPill(onClick = { editingNote = true }) {
            Icon(Icons.Default.EditNote, contentDescription = "Leave a note for the next shift", tint = TileColors.Accent, modifier = Modifier.size(18.dp))
        }
        SmallPill(onClick = { model.toggleDuty(if (onDuty == model.me) null else model.me) }) {
            Text(if (onDuty == model.me) "Hand off" else "I've got it", style = MaterialTheme.typography.labelLarge, color = TileColors.Accent)
        }
    }
    if (editingNote) ShiftNoteDialog(model) { editingNote = false }
}

@Composable
private fun SmallPill(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(TileColors.Accent.copy(alpha = 0.15f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun ShiftNoteDialog(model: AppModel, onDismiss: () -> Unit) {
    val current = remember { model.derived(null).shiftNote ?: "" }
    var draft by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Note for the next shift") },
        text = {
            OutlinedTextField(value = draft, onValueChange = { draft = it }, placeholder = { Text("Vitamin D given, fussy after 2pm…") },
                              modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { TextButton(onClick = { model.saveShiftNote(draft); onDismiss() }) { Text("Save") } },
        dismissButton = {
            Row {
                if (current.isNotBlank()) TextButton(onClick = { model.saveShiftNote(""); onDismiss() }) { Text("Clear") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

/** One of Now's log buttons: icon, what it does, a hint, on a tint of its color (iPhone's Tile). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NowTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 96.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(color.copy(alpha = 0.16f))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(26.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1,
             overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
             maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private data class TileSpec(
    val key: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val color: Color,
    /** A menu to show on tap instead of acting (diaper kinds, how much of the bottle). */
    val menu: List<Pair<String, () -> Unit>>? = null,
    /** Logs it at another time: offered on a long press ("10 min ago"). */
    val backdate: ((Date) -> Unit)? = null,
    val action: () -> Unit = {}
)

/**
 * Now's log buttons, two to a row, as on iPhone: each acts on every child being logged for, and
 * a button turns into what's next (Start bottle → Finish bottle, Fell asleep → Woke up).
 */
@Composable
fun NowTiles(model: AppModel, onOpenCare: (String) -> Unit) {
    val revision by model.revision.collectAsState()
    val now by model.nowTick.collectAsState()
    val h = model.household
    val targets = remember(revision) { model.shownBabies.filter { !it.isExpected }.map { it.id } }
    if (targets.isEmpty()) return
    val many = targets.size > 1
    val logs = remember(revision, targets) { targets.associateWith { model.derived(it) } }
    fun names(ids: List<UUID>) = Household.names(ids.mapNotNull { h.baby(it) })
    val bottles = targets.filter { logs[it]?.openFeedSession()?.kind == Session.Kind.BOTTLE }
    val nursing = targets.filter { logs[it]?.openFeedSession()?.kind == Session.Kind.BREAST }
    val idle = targets.filter { logs[it]?.openFeedSession() == null }
    val asleep = targets.filter { logs[it]?.openSession(Session.Kind.SLEEP) != null }
    val awake = targets - asleep.toSet()

    var feedSheet by remember { mutableStateOf(false) }
    var diaperSheet by remember { mutableStateOf(false) }
    var pumpSheet by remember { mutableStateOf(false) }
    var solidsSheet by remember { mutableStateOf(false) }
    var growthSheet by remember { mutableStateOf(false) }

    val tiles = buildList {
        if ("bottle" in h.enabled) {
            if (bottles.isNotEmpty()) {
                fun finish(f: Double?) = { bottles.forEach { model.finishBottle(fraction = f, babyId = it) } }
                val since = logs[bottles[0]]?.openFeedSession()?.start?.let { SimpleDateFormat("h:mm a", Locale.getDefault()).format(it) } ?: ""
                add(TileSpec("bottle-finish", if (bottles.size > 1) "Finish bottles" else "Finish bottle",
                             if (many) names(bottles) else "since $since", Icons.Default.LocalDrink, TileColors.Feed,
                             menu = listOf("A quarter" to finish(0.25), "Half" to finish(0.5), "Three quarters" to finish(0.75),
                                           "All of it" to finish(1.0), "Not sure" to finish(null))))
            }
            if (idle.isNotEmpty()) {
                val sizes = idle.map { h.bottleMl(it).toInt() }
                val sub = if (sizes.toSet().size <= 1) "${sizes.first()} ml"
                          else idle.zip(sizes).joinToString(" · ") { (id, ml) -> "${h.babyName(id)} $ml" } + " ml"
                add(TileSpec("bottle", if (idle.size > 1) "Start bottles" else "Start bottle", sub, Icons.Default.LocalDrink, TileColors.Feed,
                             backdate = { at -> model.logEach("feed.bottle.start", idle, at = at) },
                             action = { model.logEach("feed.bottle.start", idle) }))
            }
        }
        if ("breast" in h.enabled) {
            if (nursing.isNotEmpty()) {
                val side = logs[nursing[0]]?.openFeedSession()?.sides?.lastOrNull()
                add(TileSpec("nursing-finish", "Finish nursing", if (many) names(nursing) else side?.let { "on $it" } ?: "",
                             Icons.Default.Favorite, TileColors.Feed,
                             backdate = { at -> model.logEach("feed.breast.finish", nursing, at = at) },
                             action = { model.logEach("feed.breast.finish", nursing) }))
                add(TileSpec("switch", "Switch side", if (many) names(nursing) else "to ${if (side == "left") "right" else "left"}",
                             Icons.Default.SwapHoriz, TileColors.Feed, action = { model.switchSideEach(nursing) }))
            }
            if (idle.isNotEmpty()) {
                val sides = idle.map { model.status(it, now).nextSide ?: "left" }
                add(TileSpec("nursing", "Start nursing",
                             if (idle.size == 1) "${sides[0]} side" else idle.zip(sides).joinToString(" · ") { (id, s) -> "${h.babyName(id)} $s" },
                             Icons.Default.Favorite, TileColors.Feed,
                             backdate = { at -> model.startNursingEach(idle, at) },
                             action = { model.startNursingEach(idle) }))
            }
        }
        if ("solids" in h.enabled) {
            add(TileSpec("solids", "Solids", "first foods & reactions", Icons.Default.Restaurant, TileColors.Feed, action = { solidsSheet = true }))
        }
        if ("diaper" in h.enabled) {
            fun d(kind: String) = { targets.forEach { model.logDiaper(kind = kind, babyId = it) } }
            add(TileSpec("diaper", if (many) "Diapers" else "Diaper", "wet · dirty · both", Icons.Default.WaterDrop, TileColors.Diaper,
                         menu = listOf("Wet" to d("wet"), "Dirty" to d("dirty"), "Both" to d("both"), "Dry" to d("dry"),
                                       "Color & details…" to { diaperSheet = true })))
        }
        if ("sleep" in h.enabled) {
            if (awake.isNotEmpty()) {
                add(TileSpec("sleep", "Fell asleep", if (many) names(awake) else "start sleep", Icons.Default.Bedtime, TileColors.Sleep,
                             backdate = { at -> model.logEach("sleep.start", awake, at = at) },
                             action = { model.logEach("sleep.start", awake) }))
            }
            if (asleep.isNotEmpty()) {
                add(TileSpec("wake", "Woke up", if (many) names(asleep) else "end sleep", Icons.Default.WbSunny, TileColors.Sleep,
                             backdate = { at -> model.logEach("sleep.end", asleep, at = at) },
                             action = { model.logEach("sleep.end", asleep) }))
            }
        }
        if ("pumping" in h.enabled) {
            add(TileSpec("pump", "Pumped", if (h.trackMilkStash) "amount & stash" else "both sides", Icons.Default.Opacity, TileColors.Other,
                         action = { pumpSheet = true }))
        }
        if ("growth" in h.enabled) {
            add(TileSpec("weight", "Weight", "tap to log", Icons.Default.MonitorWeight, TileColors.Growth, action = { growthSheet = true }))
            add(TileSpec("length", "Height", "tap to log", Icons.Default.Height, TileColors.Growth, action = { growthSheet = true }))
            add(TileSpec("head", "Head", "tap to log", Icons.Default.PanoramaFishEye, TileColors.Growth, action = { growthSheet = true }))
        }
        // Care, health and activities (temperature, medicine, bath, tummy time…): one button each.
        val primary = targets.first()
        val openTimed = model.service.openTimedActivities(primary)
        EventRegistry.shared.types.filter { it.fields != null && it.category != Baby.MOVEMENT_CATEGORY && it.category in h.enabled }
            .forEach { type ->
                val running = openTimed[type.id]
                val last = logs[primary]?.effective?.lastOrNull { it.type == type.id && it.fields["ongoing"] != FieldValue.Bool(true) }?.occurredAt
                val sub = when {
                    running != null -> "running · ${max(0L, (now.time - running.occurredAt.time) / 60_000L)}m"
                    last != null -> StatusSnapshot.ago((now.time - last.time) / 1000.0)
                    else -> "tap to log"
                }
                add(TileSpec("care.${type.id}", type.label, sub, Icons.Default.MedicalServices, TileColors.Other, action = {
                    when {
                        running != null -> model.stopTimedActivity(type.id, babyId = primary)
                        type.fields.isNullOrEmpty() && !type.isTimed -> model.logCare(type.id, babyId = primary)
                        else -> onOpenCare(type.id)
                    }
                }))
            }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tiles.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { t -> TileWithMenus(t, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }

    if (feedSheet) FeedSheet(model = model, onDismiss = { feedSheet = false })
    if (diaperSheet) DiaperSheet(model = model, onDismiss = { diaperSheet = false })
    if (pumpSheet) PumpSheet(model = model, onDismiss = { pumpSheet = false })
    if (solidsSheet) SolidsSheet(model = model, onDismiss = { solidsSheet = false })
    if (growthSheet) GrowthSheet(model = model, onDismiss = { growthSheet = false })
}

@Composable
private fun TileWithMenus(t: TileSpec, modifier: Modifier) {
    var menu by remember { mutableStateOf(false) }
    var earlier by remember { mutableStateOf(false) }
    Box(modifier) {
        NowTile(
            title = t.title, subtitle = t.subtitle, icon = t.icon, color = t.color,
            modifier = Modifier.fillMaxWidth(),
            onLongClick = t.backdate?.let { { earlier = true } },
            onClick = { if (t.menu != null) menu = true else t.action() }
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            t.menu?.forEach { (label, act) -> DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; act() }) }
        }
        DropdownMenu(expanded = earlier, onDismissRequest = { earlier = false }) {
            Text(t.title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Just now") }, onClick = { earlier = false; t.action() })
            listOf(5, 10, 15, 30).forEach { m ->
                DropdownMenuItem(text = { Text("$m min ago") }, onClick = {
                    earlier = false
                    t.backdate?.invoke(Date(System.currentTimeMillis() - m * 60_000L))
                })
            }
        }
    }
}
