package com.hejitech.weehours

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.filled.Timer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.material.icons.filled.PersonAddAlt1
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
import androidx.compose.ui.text.withStyle
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.TimeInput
import androidx.compose.material3.FilterChip
import java.util.Calendar
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType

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
    var menu by remember { mutableStateOf(false) }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            DutyButtons(model)
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    // Arrange and the night screen live here, so the top row keeps room for duty and the note.
                    DropdownMenuItem(text = { Text("Arrange Now") }, onClick = { menu = false; onCustomize() },
                                     leadingIcon = { Icon(Icons.Default.DashboardCustomize, contentDescription = null, tint = TileColors.Accent) })
                    DropdownMenuItem(text = { Text("Night screen") }, onClick = { menu = false; model.toggleNightHud() },
                                     leadingIcon = { Icon(Icons.Default.NightlightRound, contentDescription = null) })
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
 * The status card: the child (or children) picked in the title's switcher, one line each. Who's on
 * duty and the shift note are icons at the top (DutyButtons). Same as the iPhone app and the web.
 */
@Composable
fun NowStatus(model: AppModel) {
    val revision by model.revision.collectAsState()
    val now by model.nowTick.collectAsState()
    val selected by model.selectedBabyIds.collectAsState()
    val shown = remember(revision, selected) { model.shownBabies.ifEmpty { listOf(model.primaryBaby) } }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (shown.size == 1 && !shown[0].isExpected) {
            val b = shown[0]
            val st = model.status(b.id, now)
            val every = com.hejitech.weehours.core.ReminderPlanner.expectedFeedInterval(model.derived(b.id), model.household.reminders, now)
            StatusStrip(st, now, every, Modifier.semantics(mergeDescendants = true) { contentDescription = model.statusLine(b.id, now) })
        } else if (shown.size == 1) {
            Text(model.statusLine(shown[0].id, now), style = MaterialTheme.typography.titleMedium.copy(fontSize = 20.sp), fontWeight = FontWeight.SemiBold)
        } else {
            shown.forEach { b ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(WeeColors.childColor(b.color)))
                    Text(b.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(model.statusLine(b.id, now), style = MaterialTheme.typography.bodyMedium,
                         color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** One child's status as four glanceable tiles (the iPhone's StatusStrip, the web's stat strip): last
 *  feed with a bar filling toward the next one, the breast side to start on, the last diaper, and
 *  asleep or awake. The plain status line stays the screen reader's text. */
@Composable
fun StatusStrip(st: StatusSnapshot, now: Date, feedEvery: Int?, modifier: Modifier = Modifier) {
    val clock = { d: Date -> java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(d) }
    val dur = { from: Date -> StatusSnapshot.duration((now.time - from.time) / 1000.0) }
    val ago = { from: Date? -> if (from == null) null else if (now.time - from.time < 60_000) "just now" else dur(from) + " ago" }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(IntrinsicSize.Max)) {
            val mod = Modifier.weight(1f).fillMaxHeight()
            val open = st.openFeedSince
            val last = st.lastFeedAt
            when {
                open != null -> StatTile(TileColors.Feed, Icons.Default.Timer, "Feeding", dur(open), "since ${clock(open)}", live = true, modifier = mod)
                last != null -> {
                    val due = feedEvery?.let { Date(last.time + it * 60_000L) }
                    val progress = feedEvery?.let { ((now.time - last.time) / (it * 60_000.0)).toFloat().coerceIn(0f, 1f) }
                    val overdue = due != null && !now.before(due)
                    val sub = when {
                        due == null -> clock(last)
                        overdue && now.time - due.time < 600_000 -> "Next feed due"
                        overdue -> "Due ${dur(due)} ago"
                        else -> "Next ~${clock(due)}"
                    }
                    StatTile(TileColors.Feed, Icons.Default.LocalDrink, "Last feed", ago(last), sub, subAlert = overdue, progress = progress, modifier = mod)
                }
                else -> StatTile(TileColors.Feed, Icons.Default.LocalDrink, "Last feed", null, "None yet", modifier = mod)
            }
            val side = st.nextSide
            StatTile(TileColors.Feed, Icons.Default.Favorite, "Next side", side?.replaceFirstChar { it.uppercase() },
                if (side != null) "breast" else "No nursing yet", badge = side?.let { if (it == "left") "L" else "R" }, modifier = mod)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(IntrinsicSize.Max)) {
            val mod = Modifier.weight(1f).fillMaxHeight()
            StatTile(TileColors.Diaper, Icons.Default.WaterDrop, "Last diaper", ago(st.lastDiaperAt), st.lastDiaperAt?.let(clock) ?: "None yet", modifier = mod)
            val sleeping = st.sleepingSince
            val woke = st.lastWakeAt
            if (sleeping != null) StatTile(TileColors.Sleep, Icons.Default.Bedtime, "Asleep", dur(sleeping), "since ${clock(sleeping)}", live = true, modifier = mod)
            else StatTile(TileColors.Sleep, Icons.Default.WbSunny, if (woke == null) "Sleep" else "Awake", woke?.let(dur), woke?.let { "since ${clock(it)}" } ?: "None yet", modifier = mod)
        }
    }
}

/** A tile: tinted icon and label, the big value (digits big, units small), a small line and an optional bar. */
@Composable
private fun StatTile(color: Color, icon: ImageVector, label: String, value: String?, sub: String,
                     modifier: Modifier = Modifier, live: Boolean = false, subAlert: Boolean = false,
                     progress: Float? = null, badge: String? = null) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = 0.12f)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = color, modifier = Modifier.size(14.dp))
            }
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (badge != null) {
                Box(Modifier.size(30.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
                    Text(badge, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            Text(figures(value ?: "–"), fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (live) Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            Text(sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                 fontWeight = if (subAlert) FontWeight.SemiBold else FontWeight.Normal,
                 color = if (subAlert) TileColors.Accent else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (progress != null) {
            Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(color.copy(alpha = 0.22f))) {
                Box(Modifier.fillMaxWidth(progress.coerceAtLeast(0.03f)).height(5.dp).clip(CircleShape)
                    .background(if (progress >= 1f) TileColors.Accent else color))
            }
        }
    }
}

/** "2h40m ago" with the digits big and the rest small, so the number is what the eye finds first. */
private fun figures(text: String) = androidx.compose.ui.text.buildAnnotatedString {
    Regex("\\d+|\\D+").findAll(text).forEach { m ->
        if (m.value[0].isDigit()) append(m.value)
        else withStyle(androidx.compose.ui.text.SpanStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.Gray)) { append(m.value) }
    }
}

/** Now's top buttons: a note for the next shift, and duty ("I've got it" in one tap, "Hand off" when it's you). */
@Composable
fun DutyButtons(model: AppModel) {
    val revision by model.revision.collectAsState()
    val duty = remember(revision) { model.derived(null).duty }
    val onDuty = duty?.caregiver
    val mine = onDuty != null && onDuty == model.me
    var editingNote by remember { mutableStateOf(false) }
    IconButton(onClick = { editingNote = true }) {
        Icon(Icons.Default.EditNote, contentDescription = "Leave a note for the next shift", tint = TileColors.Accent)
    }
    IconButton(onClick = { model.toggleDuty(if (mine) null else model.me) }) {
        Icon(
            when { mine -> Icons.Default.HowToReg; onDuty == null -> Icons.Default.PersonAddAlt1; else -> Icons.Default.Groups },
            contentDescription = when {
                mine -> "You're on duty. Hand off"
                onDuty == null -> "Nobody on duty. I've got it"
                else -> "${model.household.caregiverName(onDuty)} is on duty. I've got it"
            },
            tint = if (mine) TileColors.Accent else MaterialTheme.colorScheme.onSurface
        )
    }
    if (editingNote) ShiftNoteDialog(model) { editingNote = false }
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
    /** Finishing something under way that started then: a tap asks when it ended (now, a few
     *  minutes ago or a picked time, never before this). */
    val since: Date? = null,
    /** With [since], the picked time also asks how much of the bottle went: a fraction, or exact ml. */
    val amount: ((Date, Double, Double?) -> Unit)? = null,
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
    var pickEnd by remember { mutableStateOf<TileSpec?>(null) }

    val tiles = buildList {
        if ("bottle" in h.enabled) {
            if (bottles.isNotEmpty()) {
                fun finish(f: Double?) = { bottles.forEach { model.finishBottle(fraction = f, babyId = it) } }
                val since = logs[bottles[0]]?.openFeedSession()?.start?.let { SimpleDateFormat("h:mm a", Locale.getDefault()).format(it) } ?: ""
                val started = bottles.mapNotNull { logs[it]?.openFeedSession()?.start }.maxOrNull()
                var endAt: (() -> Unit)? = null
                add(TileSpec("bottle-finish", if (bottles.size > 1) "Finish bottles" else "Finish bottle",
                             if (many) names(bottles) else "since $since", Icons.Default.LocalDrink, TileColors.Feed,
                             menu = listOf("A quarter" to finish(0.25), "Half" to finish(0.5), "Three quarters" to finish(0.75),
                                           "All of it" to finish(1.0), "Not sure" to finish(null),
                                           "Exact amount (ml)…" to { endAt?.invoke(); Unit },
                                           "Ended at a time…" to { endAt?.invoke(); Unit }),
                             since = started,
                             amount = { at, f, ml ->
                                 val fields = if (ml != null) mapOf("consumed_ml" to FieldValue.Num(ml)) else mapOf("consumed_fraction" to FieldValue.Num(f))
                                 model.logEach("feed.bottle.finish", bottles, fields, at = at)
                             }
                ).also { spec -> endAt = { pickEnd = spec } })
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
                             since = nursing.mapNotNull { logs[it]?.openFeedSession()?.start }.maxOrNull(),
                             action = { model.logEach("feed.breast.finish", nursing) }))
                add(TileSpec("switch", "Switch side", if (many) names(nursing) else "to ${if (side == "left") "right" else "left"}",
                             Icons.Default.SwapHoriz, TileColors.Feed, action = { model.switchSideEach(nursing) }))
            }
            if (idle.isNotEmpty()) {
                val sides = idle.map { model.status(it, now).nextSide ?: "left" }
                // Asks which side, the suggested one first: parents couldn't start on the other side.
                val order = if (idle.size == 1 && sides[0] == "right") listOf("right", "left") else listOf("left", "right")
                fun cap(s: String) = s.replaceFirstChar { it.uppercase() }
                val choices = buildList<Pair<String, () -> Unit>> {
                    if (idle.size > 1) add("Each on their next side" to { model.startNursingEach(idle) })
                    order.forEach { s ->
                        add((if (idle.size > 1) "All on $s" else if (s == sides[0]) "${cap(s)} side · next" else "${cap(s)} side")
                            to { model.startNursingEach(idle, side = s) })
                    }
                }
                add(TileSpec("nursing", "Start nursing",
                             if (idle.size == 1) "${sides[0]} side" else idle.zip(sides).joinToString(" · ") { (id, s) -> "${h.babyName(id)} $s" },
                             Icons.Default.Favorite, TileColors.Feed,
                             menu = choices,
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
                val teeth = if (type.id == "teething") Teeth.states(logs[primary]?.effective.orEmpty()).values.count { it is Teeth.State.Erupted } else 0
                val sub = when {
                    running != null -> "running · ${max(0L, (now.time - running.occurredAt.time) / 60_000L)}m"
                    teeth > 0 -> "$teeth ${if (teeth == 1) "tooth" else "teeth"}" + (last?.let { " · " + StatusSnapshot.ago((now.time - it.time) / 1000.0) } ?: "")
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
                pair.forEach { t -> TileWithMenus(t, Modifier.weight(1f), onPickEnd = { pickEnd = t }) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }

    if (feedSheet) FeedSheet(model = model, onDismiss = { feedSheet = false })
    if (diaperSheet) DiaperSheet(model = model, onDismiss = { diaperSheet = false })
    if (pumpSheet) PumpSheet(model = model, onDismiss = { pumpSheet = false })
    if (solidsSheet) SolidsSheet(model = model, onDismiss = { solidsSheet = false })
    if (growthSheet) GrowthSheet(model = model, onDismiss = { growthSheet = false })
    pickEnd?.let { t ->
        EndTimeDialog(t.title, t.since ?: Date(0), withAmount = t.amount != null, onDismiss = { pickEnd = null }) { at, f, ml ->
            pickEnd = null
            if (t.amount != null) t.amount.invoke(at, f ?: 1.0, ml) else t.backdate?.invoke(at)
        }
    }
}

/** When something under way ended: a clock for today (yesterday if that time is still to come,
 *  for a feed across midnight), never before it started; for a bottle, how much went too. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EndTimeDialog(title: String, since: Date, withAmount: Boolean, onDismiss: () -> Unit, onDone: (Date, Double?, Double?) -> Unit) {
    val now = remember { Calendar.getInstance() }
    val state = rememberTimePickerState(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))
    var fraction by remember { mutableStateOf(1.0) }
    var mlText by remember { mutableStateOf("") }
    val ml = mlText.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    fun picked(): Date {
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, state.hour); set(Calendar.MINUTE, state.minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis > System.currentTimeMillis() + 60_000) c.add(Calendar.DAY_OF_YEAR, -1)
        return Date(minOf(System.currentTimeMillis(), maxOf(c.timeInMillis, since.time + 60_000)))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Ended at", style = MaterialTheme.typography.labelLarge, modifier = Modifier.align(Alignment.Start))
                Spacer(Modifier.height(8.dp))
                TimeInput(state = state)
                if (since.time > 0) Text("Started ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(since)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.Start))
                if (withAmount) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0.25 to "¼", 0.5 to "½", 0.75 to "¾", 1.0 to "All").forEach { (f, label) ->
                            FilterChip(selected = ml == null && fraction == f, onClick = { fraction = f; mlText = "" }, label = { Text(label) })
                        }
                    }
                    OutlinedTextField(
                        value = mlText, onValueChange = { v -> mlText = v.filter { it.isDigit() || it == '.' || it == ',' } },
                        label = { Text("Or exactly (ml)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(picked(), if (withAmount) fraction else null, if (withAmount) ml else null) }) { Text("Log") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun TileWithMenus(t: TileSpec, modifier: Modifier, onPickEnd: () -> Unit = {}) {
    var menu by remember { mutableStateOf(false) }
    var earlier by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    Box(modifier) {
        NowTile(
            title = t.title, subtitle = t.subtitle, icon = t.icon, color = t.color,
            modifier = Modifier.fillMaxWidth(),
            onLongClick = t.backdate?.let { { earlier = true } },
            onClick = { if (t.menu != null) menu = true else if (t.since != null && t.backdate != null) ended = true else t.action() }
        )
        // Finishing: when did it end?
        DropdownMenu(expanded = ended, onDismissRequest = { ended = false }) {
            Text("${t.title} · ended", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Now") }, onClick = { ended = false; t.action() })
            listOf(5, 10, 15, 30).filter { m -> System.currentTimeMillis() - m * 60_000L > (t.since?.time ?: 0L) + 60_000L }.forEach { m ->
                DropdownMenuItem(text = { Text("$m min ago") }, onClick = {
                    ended = false
                    t.backdate?.invoke(Date(System.currentTimeMillis() - m * 60_000L))
                })
            }
            DropdownMenuItem(text = { Text("Pick a time…") }, onClick = { ended = false; onPickEnd() })
        }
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
