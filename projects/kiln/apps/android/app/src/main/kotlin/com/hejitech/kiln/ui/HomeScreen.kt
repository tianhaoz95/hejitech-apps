@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.hejitech.kiln.ui

import androidx.compose.material.icons.outlined.Add
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.WbCloudy
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.core.plugins.Glance
import com.hejitech.kiln.core.plugins.Glances
import com.hejitech.kiln.core.plugins.PluginState
import com.hejitech.kiln.home.Fact
import com.hejitech.kiln.home.Fixed
import com.hejitech.kiln.runtime.RuntimeStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.horizontalScroll
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility

/** Home's architectural canvas: studio alabaster by day, matte obsidian carbon by night. */
val homeBrush: Brush
    get() = if (K.palette.dark) {
        Brush.verticalGradient(listOf(K.bg, K.recessed, K.bg))
    } else {
        Brush.verticalGradient(listOf(K.bg, K.recessed.copy(alpha = 0.7f), K.bg))
    }

/** A crisp architectural paper sheet: what widgets, cards and buttons are cut from. */
val glass: Color get() = K.panel

/** The subtle directional shade beneath a lifted paper sheet. */
val fold: Color get() = K.foldShade

/**
 * A contemporary Origami paper surface: subtle layered contact shadow beneath,
 * crisp surface fill, and a whisper-thin 1 dp hairline crease border.
 */
fun Modifier.paper(corner: Dp, color: Color? = null): Modifier {
    val shape = if (corner == Dp.Infinity) CircleShape else RoundedCornerShape(corner)
    return drawBehind {
        val r = if (corner == Dp.Infinity) size.minDimension / 2 else corner.toPx()
        val shadowColor = if (K.palette.dark) Color.Black.copy(alpha = 0.42f) else Color(0x1209090B)
        val contactColor = if (K.palette.dark) Color.Black.copy(alpha = 0.28f) else Color(0x0A09090B)
        drawRoundRect(
            color = shadowColor,
            topLeft = Offset(0f, 3.dp.toPx()),
            size = size,
            cornerRadius = CornerRadius(r),
        )
        drawRoundRect(
            color = contactColor,
            topLeft = Offset(0f, 1.dp.toPx()),
            size = size,
            cornerRadius = CornerRadius(r),
        )
    }.clip(shape).background(color ?: glass).border(1.dp, K.line, shape)
}

/** Stable contemporary pigment accents per plugin id. */
fun pluginTint(id: String): Color {
    val set = listOf(0xFFFF4526, 0xFF2563EB, 0xFF0F766E, 0xFFD97706, 0xFF7C3AED, 0xFFDB2777, 0xFF0284C7)
    return Color(set[Math.floorMod(id.hashCode(), set.size)])
}

/** A plugin on Home: its state, its glance, and when it was last opened or installed. */
data class HomePlugin(val state: PluginState, val glance: Glance?, val recent: Long) {
    val id get() = state.id
    val manifest get() = state.currentVersion!!.manifest
}

fun homePlugins(kiln: Kiln, opened: Map<String, Long>): List<HomePlugin> = kiln.store.list()
    .filter { it.currentVersion != null }
    .map { HomePlugin(it, kiln.store.glance(it.id), maxOf(opened[it.id] ?: 0, it.currentVersion!!.createdAt)) }
    .sortedByDescending { it.recent }

/**
 * Kiln's first screen. The phone's own widgets (drawn by Kiln: next event, weather, messages,
 * battery), then "Made by Kiln": the plugin used last running live, the others as glance cards you
 * swipe through, a dock, and the ask bar that opens the conversation.
 */
@Composable
fun HomeScreen(
    kiln: Kiln,
    onAsk: () -> Unit,
    onSend: (String) -> Unit,
    onOpenPlugin: (String) -> Unit,
    onAll: () -> Unit,
    onActivity: () -> Unit,
    onCalendar: () -> Unit = {},
    onAlarms: () -> Unit = {},
    onSettings: () -> Unit,
    onEdit: () -> Unit,
    /** Where the ask bar is (root coordinates): the conversation sheet grows out of it. */
    onAskBounds: (androidx.compose.ui.geometry.Rect) -> Unit = {},
    /** Long press on a plugin: its sheet (open, versions, remove). */
    onPluginMenu: (String) -> Unit = {},
) {
    val facts by kiln.facts.facts.collectAsState()
    val choices by kiln.home.choices.collectAsState()
    val changes by kiln.store.changes.collectAsState()
    val status by kiln.runtime.status.collectAsState()
    // The clock changes once a minute, and only while Home is in front (#145): ticking every second
    // recomposed all of Home, plugin cards included. A card counting down ticks on its own.
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) { val t = System.currentTimeMillis(); now.longValue = t; delay(60_000 - t % 60_000 + 20) }
        }
    }
    LaunchedEffect(choices.fixed) { while (true) { kiln.facts.refresh(); delay(60_000) } }
    // Plugins' states and glances are files: read them off the UI thread (#145).
    val plugins = rememberRead(changes, choices) { homePlugins(kiln, choices.opened) }
    val shown = plugins.filter { it.id !in choices.hidden }

    BoxWithConstraints(Modifier.fillMaxSize().background(homeBrush)) {
    // Tablets and unfolded phones: one row of widgets, a grid of plugins instead of the carousel,
    // and everything held to a readable width.
    val wide = maxWidth >= 600.dp
    // A tablet in landscape: two panes, the phone's own things on the left and what Origami made
    // on the right, filling the screen's width instead of one tall column with nothing below it.
    val twoPane = maxWidth >= 900.dp && maxWidth > maxHeight * 1.25f
    if (twoPane) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.weight(1f).widthIn(max = 1400.dp).fillMaxWidth().padding(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                // Left: the time, the phone's widgets (scrolling if they must) and the dock held at
                // the pane's foot, so the column ends where the board does instead of trailing off.
                Column(Modifier.width(360.dp).fillMaxHeight()) {
                    // Both panes fade at the top as well as the foot: what scrolls up melts away instead of being cut
                    // off at a line. The fade sits in the pane's top padding, so nothing is faded at rest.
                    Column(Modifier.weight(1f).fadeBottom(fade = 40.dp, top = 16.dp).verticalScroll(rememberScrollState())) {
                        Row(Modifier.fillMaxWidth().padding(top = 18.dp, start = 4.dp), verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f).clickable(onClickLabel = "Alarms", onClick = onAlarms)) {
                                Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(now.longValue)).substringBefore(' '), color = K.text, fontSize = 80.sp, fontWeight = FontWeight.Light, letterSpacing = (-3).sp, lineHeight = 80.sp)
                                DateAndAlarm(java.text.SimpleDateFormat("EEEE, MMMM d", java.util.Locale.getDefault()).format(Date(now.longValue)), facts.alarm, 16.sp, FontWeight.Medium, gap = 10.dp)
                            }
                            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                StatusDot(status)
                                RoundIcon(Icons.Outlined.ShowChart, "Activity", onActivity)
                                RoundIcon(Icons.Outlined.Settings, "Settings", onSettings)
                            }
                        }
                        LiveUse(kiln, Modifier.padding(start = 4.dp, top = 8.dp))
                        Spacer(Modifier.height(20.dp))
                        FixedWidgets(kiln, facts, choices.fixed, stacked = true, onCalendar = onCalendar)
                        Spacer(Modifier.height(16.dp))
                    }
                }
                // Right: "Made by Origami" stays pinned; only the board under it scrolls, fading out
                // beneath the row (the fade sits in the board's own top gap, so nothing fades at rest).
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    SectionHeader(onEdit, onAll.takeIf { plugins.isNotEmpty() }, Modifier.padding(top = 30.dp), bottom = 2.dp)
                    Column(Modifier.weight(1f).fadeBottom(fade = 40.dp, top = 12.dp).verticalScroll(rememberScrollState())) {
                        Spacer(Modifier.height(12.dp))
                        if (shown.isEmpty()) NothingMade(status, onAsk)
                        else PluginBoard(kiln, shown, now.longValue, (this@BoxWithConstraints.maxHeight - 150.dp).coerceIn(260.dp, 600.dp), onOpenPlugin, onPluginMenu)
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }
            Box(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(bottom = 12.dp)) {
                AskBar(kiln, status, onAsk, onSend, onAskBounds, onSettings)
            }
        }
        return@BoxWithConstraints
    }
    val scroll = rememberScrollState()
    // The clock and widgets' height: once they've scrolled out, a compact copy sticks to the top.
    var topHeight by remember { mutableIntStateOf(0) }
    val compactAt = with(LocalDensity.current) { 64.dp.roundToPx() }
    val compact = !wide && topHeight > 0 && scroll.value > topHeight - compactAt
    val scope = rememberCoroutineScope()
    // The ask bar floats over Home's foot and what scrolls under it fades out above it, rather than
    // being cut off at a hard line (#135).
    var askHeight by remember { mutableIntStateOf(0) }
    val askDp = with(LocalDensity.current) { askHeight.toDp() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
      // Wide screens have no compact top, so their top edge fades too; a phone's compact top covers it.
      Box(Modifier.fillMaxSize().widthIn(max = 1040.dp).fadeBottom(under = askDp, fade = 56.dp, top = if (wide) 10.dp else 0.dp)) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = if (wide) 28.dp else 16.dp)) {
          Column(Modifier.onSizeChanged { topHeight = it.height }) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).clickable(onClickLabel = "Alarms", onClick = onAlarms)) {
                    Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(now.longValue)).substringBefore(' '), color = K.text, fontSize = 60.sp, fontWeight = FontWeight.Light, letterSpacing = (-2).sp, lineHeight = 62.sp)
                    DateAndAlarm(java.text.SimpleDateFormat("EEEE, MMMM d", java.util.Locale.getDefault()).format(Date(now.longValue)), facts.alarm, 15.sp, gap = 8.dp)
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(status)
                    RoundIcon(Icons.Outlined.ShowChart, "Activity", onActivity)
                    RoundIcon(Icons.Outlined.Settings, "Settings", onSettings)
                }
            }
            LiveUse(kiln, Modifier.padding(start = 4.dp, top = 6.dp))
            Spacer(Modifier.height(14.dp))
            FixedWidgets(kiln, facts, choices.fixed, wide, onCalendar = onCalendar)
          }

            SectionHeader(onEdit, onAll.takeIf { plugins.isNotEmpty() }, Modifier.padding(top = 16.dp))
            if (shown.isEmpty()) NothingMade(status, onAsk)
            else if (wide) PluginGrid(kiln, shown, now.longValue, onOpenPlugin, onPluginMenu)
            else Carousel(kiln, shown, now.longValue, onOpenPlugin, onPluginMenu)
            Spacer(Modifier.height(16.dp + askDp))
        }
        androidx.compose.animation.AnimatedVisibility(compact, Modifier.align(Alignment.TopCenter), enter = fadeIn() + slideInVertically { -it / 3 }, exit = fadeOut() + slideOutVertically { -it / 3 }) {
            CompactTop(now.longValue, facts, choices.fixed) { scope.launch { scroll.animateScrollTo(0) } }
        }
      }
        Box(Modifier.align(Alignment.BottomCenter).widthIn(max = 760.dp).fillMaxWidth().onSizeChanged { askHeight = it.height }.padding(bottom = if (wide) 12.dp else 0.dp)) {
            AskBar(kiln, status, onAsk, onSend, onAskBounds, onSettings)
        }
    }
    }
}

/**
 * The phone's Home scrolled past its clock and widgets: a small clock and the widgets as mini chips,
 * stuck to the top. Its ground is Home's own sky and fades out at the foot, so cards scrolling under
 * it dissolve instead of meeting a hard edge. A tap goes back to the top.
 */
@Composable
private fun CompactTop(now: Long, facts: com.hejitech.kiln.home.Facts, on: Set<Fixed>, onTap: () -> Unit) {
    val sky = if (K.palette.dark) Color(0xFF1D2D50) else Color(0xFFD6E7F6)
    val chips = listOfNotNull(
        facts.event?.takeIf { Fixed.Event in on }?.let { it to Icons.Outlined.Event },
        facts.weather?.takeIf { Fixed.Weather in on }?.let { it to Icons.Outlined.WbCloudy },
        facts.messages?.takeIf { Fixed.Messages in on }?.let { it to Icons.Outlined.ChatBubbleOutline },
        facts.battery?.takeIf { Fixed.Battery in on }?.let { it to Icons.Outlined.BatteryStd },
    ).mapNotNull { (f, icon) -> (f as? Fact.Shown)?.let { it.value to icon } }
    Box(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(0f to sky, 0.66f to sky, 0.8f to sky.copy(alpha = 0.85f), 1f to sky.copy(alpha = 0f)))
            .clickable(onClickLabel = "Back to the top", onClick = onTap)
            .padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(now)).substringBefore(' '), color = K.text, fontSize = 24.sp, fontWeight = FontWeight.Light, lineHeight = 26.sp)
                Text(java.text.SimpleDateFormat("EEE, MMM d", java.util.Locale.getDefault()).format(Date(now)), color = K.dim, fontSize = 11.sp, lineHeight = 13.sp)
            }
            Spacer(Modifier.width(14.dp))
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                chips.forEach { (value, icon) ->
                    Row(Modifier.paper(Dp.Infinity).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, null, tint = K.dim, modifier = Modifier.size(13.dp))
                        Text(" $value", color = K.text, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 130.dp))
                    }
                }
            }
            facts.alarm?.let {
                Icon(Icons.Outlined.Alarm, null, tint = K.dim, modifier = Modifier.padding(start = 8.dp).size(13.dp))
                Text(" $it", color = K.dim, fontSize = 11.sp)
            }
        }
    }
}

/**
 * "Made by Origami" over the plugins, with All apps and Edit at its end as quiet pills. All apps
 * replaced the row of plugin icons under the cards (#142): the cards already open them.
 */
@Composable
private fun SectionHeader(onEdit: () -> Unit, onAll: (() -> Unit)?, modifier: Modifier = Modifier, bottom: androidx.compose.ui.unit.Dp = 10.dp) {
    Row(modifier.fillMaxWidth().padding(start = 4.dp, bottom = bottom), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.AutoAwesome, null, tint = K.ember, modifier = Modifier.size(15.dp))
        Text(" Made by Origami", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp, modifier = Modifier.weight(1f))
        if (onAll != null) Row(
            Modifier.padding(end = 8.dp).clip(CircleShape).border(1.dp, K.line, CircleShape).clickable(onClickLabel = "All apps", onClick = onAll)
                .padding(start = 10.dp, end = 14.dp, top = 5.dp, bottom = 5.dp).testTag("home-all"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Apps, null, tint = K.dim, modifier = Modifier.size(15.dp))
            Text(" All apps", color = K.dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            "Edit", color = K.dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(CircleShape).border(1.dp, K.line, CircleShape).clickable(onClick = onEdit).padding(horizontal = 14.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.padding(start = 6.dp).size(38.dp).paper(Dp.Infinity).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = K.dim, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun FixedWidgets(kiln: Kiln, facts: com.hejitech.kiln.home.Facts, on: Set<Fixed>, wide: Boolean = false, stacked: Boolean = false, onCalendar: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tap: (Fact) -> Unit = { f ->
        // The day's card opens Origami's calendar (#96): the image has no calendar app.
        if (f === facts.event && f !is Fact.NeedsPermission) onCalendar() else when (f) {
            is Fact.NeedsPermission -> scope.launch { kiln.permissions.ensure(f.permission); kiln.facts.refresh() }
            is Fact.Shown -> f.tap?.let { runCatching { context.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            else -> {}
        }
    }
    val event = facts.event?.takeIf { Fixed.Event in on }
    val small = listOfNotNull(
        facts.weather?.takeIf { Fixed.Weather in on }?.let { it to Icons.Outlined.WbCloudy },
        facts.messages?.takeIf { Fixed.Messages in on }?.let { it to Icons.Outlined.ChatBubbleOutline },
        facts.battery?.takeIf { Fixed.Battery in on }?.let { it to Icons.Outlined.BatteryStd },
    )
    // The landscape tablet's left pane: one under another, each the pane's width, so nothing is cut.
    if (stacked) {
        // What has something to say leads; the quiet one-line empties gather at the end.
        val all = listOfNotNull(event?.let { it to Icons.Outlined.Event }) + small
        val (quiet, full) = all.partition { it.first is Fact.Empty }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            (full + quiet).forEach { (f, icon) -> WidgetCard(f, icon, wide = true, modifier = Modifier.fillMaxWidth()) { tap(f) } }
        }
        return
    }
    // Wide: the calendar and the small widgets share one row, all the same height.
    if (wide) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            event?.let { WidgetCard(it, Icons.Outlined.Event, wide = true, modifier = Modifier.weight(2f).fillMaxHeight()) { tap(it) } }
            small.forEach { (f, icon) -> WidgetCard(f, icon, wide = false, modifier = Modifier.weight(1f).fillMaxHeight()) { tap(f) } }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        event?.let { WidgetCard(it, Icons.Outlined.Event, wide = true, modifier = Modifier.fillMaxWidth()) { tap(it) } }
        // One height for the row: the weather's high and low line made it taller than its neighbours (#134).
        if (small.isNotEmpty()) Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            small.forEach { (f, icon) -> WidgetCard(f, icon, wide = false, modifier = Modifier.weight(1f).fillMaxHeight()) { tap(f) } }
        }
    }
}

@Composable
private fun WidgetCard(f: Fact, icon: ImageVector, wide: Boolean, modifier: Modifier, onTap: () -> Unit) {
    val label = when (f) { is Fact.Shown -> f.label; is Fact.NeedsPermission -> f.label; is Fact.Empty -> f.label }
    // A wide widget with nothing to show ("Nothing on your calendar", "No location yet") is one quiet
    // line, not a card waiting for content: its icon in a small round, the label, then the note.
    if (wide && f is Fact.Empty) {
        Row(modifier.paper(14.dp).clickable(onClick = onTap).padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(K.line.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = K.dim, modifier = Modifier.size(15.dp))
            }
            Text(label, color = K.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(start = 10.dp))
            Text(f.text, color = K.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f).padding(start = 12.dp, end = 4.dp))
        }
        return
    }
    Column(modifier.paper(14.dp).clickable(onClick = onTap).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = K.dim, modifier = Modifier.size(13.dp))
            Text(" $label", color = K.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when (f) {
            is Fact.Shown -> {
                if (wide) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
                    Text(f.value, color = K.text, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text("  ${f.sub}", color = K.dim, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(bottom = 2.dp))
                } else {
                    Text(f.value, color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    Text(f.sub, color = K.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (wide && f.more.isNotEmpty()) Text(f.more, color = K.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!wide && f.more.isNotEmpty()) Text(f.more, color = K.dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // A quiet ask (#111): what it would show, then "Tap to allow" (the card's tap asks Android).
            is Fact.NeedsPermission -> {
                Text(f.ask, color = K.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                Text("Tap to allow", color = K.ember, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
            is Fact.Empty -> Text(f.text, color = K.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The plugin used last runs live; the rest are glance cards. Swipe sideways. */
@Composable
private fun Carousel(kiln: Kiln, shown: List<HomePlugin>, now: Long, onOpenPlugin: (String) -> Unit, onMenu: (String) -> Unit) {
    val pager = rememberPagerState { shown.size }
    LaunchedEffect(shown.first().id) { pager.scrollToPage(0) }
    HorizontalPager(
        state = pager,
        pageSize = PageSize.Fill,
        contentPadding = PaddingValues(end = if (shown.size > 1) 44.dp else 0.dp),
        pageSpacing = 10.dp,
        beyondViewportPageCount = 1,
        modifier = Modifier.fillMaxWidth().height(250.dp),
    ) { i ->
        val p = shown[i]
        if (i == 0) LiveCard(kiln, p, onOpenPlugin, onMenu) else GlanceCard(p, now, Modifier.fillMaxSize(), onLongClick = { onMenu(p.id) }) { onOpenPlugin(p.id) }
    }
    if (shown.size > 1) Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.Center) {
        repeat(shown.size) { i ->
            val on = i == pager.currentPage
            Box(Modifier.padding(horizontal = 2.5.dp).height(6.dp).width(if (on) 16.dp else 6.dp).clip(CircleShape).background(if (on) K.ember else K.dim.copy(alpha = 0.35f)))
        }
    } else Spacer(Modifier.height(12.dp))
}

/** Wide screens: the plugin used last runs live and large, the others' glances three to a row. */
@Composable
private fun PluginGrid(kiln: Kiln, shown: List<HomePlugin>, now: Long, onOpenPlugin: (String) -> Unit, onMenu: (String) -> Unit) {
    Box(Modifier.fillMaxWidth().height(400.dp)) { LiveCard(kiln, shown.first(), onOpenPlugin, onMenu) }
    shown.drop(1).chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(top = 12.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { p -> GlanceCard(p, now, Modifier.weight(1f).fillMaxHeight().heightIn(min = 150.dp), onLongClick = { onMenu(p.id) }) { onOpenPlugin(p.id) } }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    Spacer(Modifier.height(14.dp))
}

/**
 * Landscape tablet: the plugin used last runs live beside a column of the next two glances, sized
 * to the screen's height ([height]), and the rest three to a row below.
 */
@Composable
private fun PluginBoard(kiln: Kiln, shown: List<HomePlugin>, now: Long, height: androidx.compose.ui.unit.Dp, onOpenPlugin: (String) -> Unit, onMenu: (String) -> Unit) {
    // Up to three glances stand beside the live plugin when there's room for them, so the board
    // fills the pane without spilling a lone card below it.
    val sideCount = if (height >= 440.dp) 3 else 2
    val side = shown.drop(1).take(sideCount)
    Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(if (side.isEmpty()) 1f else 1.7f).fillMaxHeight()) { LiveCard(kiln, shown.first(), onOpenPlugin, onMenu) }
        if (side.isNotEmpty()) Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Room enough (#115): the side plugins run live too, so the board shows the next alarms
            // and today's events, not a number at the foot of a tall empty card.
            val slots = maxOf(side.size, 2)
            val live = (height - 12.dp * (slots - 1)) / slots >= 200.dp
            side.forEach { p ->
                if (live) Box(Modifier.weight(1f).fillMaxWidth()) { LiveCard(kiln, p, onOpenPlugin, onMenu) }
                else GlanceCard(p, now, Modifier.weight(1f).fillMaxWidth(), onLongClick = { onMenu(p.id) }) { onOpenPlugin(p.id) }
            }
            if (side.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    shown.drop(1 + sideCount).chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(top = 12.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { p -> GlanceCard(p, now, Modifier.weight(1f).fillMaxHeight().heightIn(min = 140.dp), onLongClick = { onMenu(p.id) }) { onOpenPlugin(p.id) } }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun LiveCard(kiln: Kiln, p: HomePlugin, onOpenPlugin: (String) -> Unit, onMenu: (String) -> Unit) {
    val v = p.state.currentVersion!!
    // The page gets the whole card (no name bar under it); a small corner button opens the plugin
    // full screen, and a long press on it brings up the menu.
    Box(Modifier.fillMaxSize().paper(16.dp, K.panel)) {
        SurfaceView(kiln, "https://${p.id}.p.kiln.local/v${v.version}/${v.manifest.entry}?surface=card", Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(30.dp).clip(CircleShape).background(K.bg.copy(alpha = 0.72f))
            .combinedClickable(onLongClick = { onMenu(p.id) }) { onOpenPlugin(p.id) }, contentAlignment = Alignment.Center) {
            Text("↗", color = K.dim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** A plugin's glance, drawn by Kiln: plain text under the plugin's own icon and name. */
@Composable
fun GlanceCard(p: HomePlugin, minute: Long, modifier: Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val tint = pluginTint(p.id)
    val g = p.glance
    // Only a countdown needs seconds; it ticks here, not across all of Home.
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (g?.until != null) LaunchedEffect(Unit) { while (true) { tick = System.currentTimeMillis(); delay(1000) } }
    val now = if (g?.until != null) tick else minute
    Column(modifier.paper(16.dp).combinedClickable(onLongClick = onLongClick, onClick = onClick).padding(16.dp)) {
        // The plugin's icon on a wash of its colour, then its name: the same at every size.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                PluginGlyph(p.manifest.icon, 17.sp)
            }
            Text(p.manifest.name, color = K.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 10.dp))
            Text("↗", color = K.dim.copy(alpha = 0.7f), fontSize = 13.sp)
        }
        // A tall card holds its glance at the foot, like a widget, rather than leaving the space
        // under it blank (a no-op where the height isn't bounded).
        Spacer(Modifier.heightIn(min = 10.dp).weight(1f))
        if (g == null) {
            Text("Open", color = tint, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, lineHeight = 30.sp)
            Text(p.manifest.description, color = K.dim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        } else {
            Text(Glances.display(g, now), color = tint, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, lineHeight = 32.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (g.text.isNotEmpty()) Text(g.text, color = K.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            if (g.rows.isNotEmpty()) {
                Box(Modifier.padding(vertical = 10.dp).fillMaxWidth().height(1.dp).background(K.line.copy(alpha = 0.6f)))
                g.rows.forEach { Text(it, color = K.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 1.dp)) }
            }
            g.progress?.let {
                Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(K.line)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(it / 100f).clip(CircleShape).background(tint))
                }
            }
        }
    }
}

@Composable
private fun NothingMade(status: RuntimeStatus, onAsk: () -> Unit) {
    Column(Modifier.fillMaxWidth().paper(16.dp).clickable(onClick = onAsk).padding(18.dp)) {
        Text("Nothing made yet", color = K.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text(
            if (status == RuntimeStatus.NeedsModel) "Set up a model in Settings, then ask Origami for something you'll come back to."
            else "Ask Origami for something you'll come back to: a timer, a list, a tracker. It shows up here.",
            color = K.dim, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun AskBar(kiln: Kiln, status: RuntimeStatus, onAsk: () -> Unit, onSend: (String) -> Unit, onBounds: (androidx.compose.ui.geometry.Rect) -> Unit, onSettings: () -> Unit) {
    val voice = rememberVoiceDraft(kiln, "home")
    val rec = voice.recording
    val drafting = voice.value.text.isNotEmpty()
    androidx.activity.compose.BackHandler(enabled = rec != null || drafting) { if (rec != null) voice.cancel() else voice.clear() }
    val bar = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
        .onGloballyPositioned { onBounds(it.boundsInRoot()) }.paper(18.dp)
    when {
        // Listening: the bar is the recorder, the words typing themselves in above the wave.
        rec != null || voice.finishing -> Column(
            bar.border(1.dp, K.ember.copy(alpha = 0.35f), RoundedCornerShape(18.dp)).padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LiveText(if (voice.finishing || rec == null) voice.value.text else joinDraft(voice.value.text, rec.text), "Listening…", 17.sp, Modifier.padding(end = 6.dp))
            RecordingRow(rec, voice.finishing, onCancel = voice::cancel, onDone = voice::done, stage = voice.stage)
        }
        // Heard: the words stay in the bar, editable, until they're sent.
        drafting -> Column(
            bar.border(1.dp, K.ember.copy(alpha = 0.35f), RoundedCornerShape(18.dp)).padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            androidx.compose.foundation.text.BasicTextField(
                value = voice.value, onValueChange = { voice.value = it },
                textStyle = androidx.compose.ui.text.TextStyle(color = K.text, fontSize = 17.sp, lineHeight = 23.sp),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(K.ember),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().padding(end = 6.dp).heightIn(max = 160.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                VoiceButton(Icons.Outlined.Mic, "Keep talking", K.panel2, K.dim, onClick = voice::start)
                Spacer(Modifier.weight(1f))
                PermissionButton(kiln, enabled = true, onSettings = onSettings)
                ModelButton(kiln, enabled = status != RuntimeStatus.Working, onSettings = onSettings, modifier = Modifier.padding(end = 6.dp))
                VoiceButton(Icons.Outlined.ArrowUpward, "Send", K.ember, K.onEmber) {
                    val text = voice.value.text.trim()
                    voice.clear()
                    if (text.isNotEmpty()) onSend(text)
                }
            }
        }
        // A phone: two rows, what to ask above and the controls under it, so neither is squeezed.
        LocalConfiguration.current.screenWidthDp < 600 -> Column(
            bar.clickable(onClick = onAsk).padding(start = 8.dp, end = 7.dp, top = 14.dp, bottom = 7.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(askHint(status), color = K.dim, fontSize = 16.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AttachPlus(onAsk)
                Spacer(Modifier.weight(1f))
                PermissionButton(kiln, enabled = true, onSettings = onSettings)
                ModelButton(kiln, enabled = status != RuntimeStatus.Working, onSettings = onSettings, modifier = Modifier.padding(end = 6.dp))
                VoiceButton(Icons.Outlined.Mic, "Speak", K.ember, Color.White, size = 42, onClick = voice::start)
            }
        }
        else -> Row(
            bar.clickable(onClick = onAsk).padding(start = 8.dp, end = 7.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AttachPlus(onAsk)
            Text("  " + askHint(status), color = K.dim, fontSize = 16.sp, maxLines = 1, modifier = Modifier.weight(1f))
            PermissionButton(kiln, enabled = true, onSettings = onSettings)
            ModelButton(kiln, enabled = status != RuntimeStatus.Working, onSettings = onSettings, modifier = Modifier.padding(end = 6.dp))
            VoiceButton(Icons.Outlined.Mic, "Speak", K.ember, Color.White, size = 42, onClick = voice::start)
        }
    }
}

private fun askHint(status: RuntimeStatus) = when (status) {
    RuntimeStatus.Working -> "Working…"; RuntimeStatus.NeedsModel -> "Set up a model to start"; else -> "Ask or build anything"
}

/** The same "+" as the conversation's composer (decision #48): it opens the conversation with the
 * attach sheet up, since what's attached goes with a message there. */
@Composable
private fun AttachPlus(onAsk: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).border(1.dp, K.line, CircleShape)
            .clickable { AttachRequest.open.value = true; onAsk() },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Outlined.Add, "Attach", tint = K.text, modifier = Modifier.size(20.dp)) }
}

/** What's already in the field, then the words being heard. */
fun joinDraft(a: String, b: String) = listOf(a.trimEnd(), b.trim()).filter { it.isNotEmpty() }.joinToString(" ")

/** The date, then the next alarm beside it, or under it as a whole when the column is narrow (#114). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DateAndAlarm(date: String, alarm: String?, fontSize: androidx.compose.ui.unit.TextUnit, fontWeight: FontWeight? = null, gap: Dp) {
    androidx.compose.foundation.layout.FlowRow {
        Text(date, color = K.dim, fontSize = fontSize, fontWeight = fontWeight, maxLines = 1, modifier = Modifier.align(Alignment.CenterVertically).padding(end = gap))
        alarm?.let {
            Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Alarm, null, tint = K.dim, modifier = Modifier.size(14.dp))
                Text(" $it", color = K.dim, fontSize = 14.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}
