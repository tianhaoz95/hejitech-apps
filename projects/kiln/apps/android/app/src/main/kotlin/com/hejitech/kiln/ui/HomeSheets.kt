package com.hejitech.kiln.ui

import androidx.compose.material.icons.outlined.History
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.WbCloudy
import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.home.Fixed
import kotlin.math.roundToInt

/**
 * The conversation, grown out of the ask bar over Home (decision #39). It opens as a sheet below
 * the status line; drag the handle up for full screen, down to go back to the sheet or close.
 * Kept composed while it animates closed, back into the bar it came from.
 */
/** Whether the conversation sheet is open; false while it is kept built behind Home. */
internal val LocalSheetActive = androidx.compose.runtime.compositionLocalOf { true }

@Composable
fun ConversationSheet(kiln: Kiln, open: Boolean, from: Rect?, onOpenPlugin: (String) -> Unit, onSettings: () -> Unit, onClose: () -> Unit) {
    // The spring overshoots a little past 1: positions may, corners and colours may not.
    val p by animateFloatAsState(if (open) 1f else 0f, spring(dampingRatio = 0.86f, stiffness = 360f), label = "sheet")
    val pc = p.coerceIn(0f, 1f)
    var full by rememberSaveable { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (open) { full = false; history = false }
        // Closed: a recording in the conversation's text box stops, as it did when the sheet went away.
        else if ((kiln.dictation.state.value as? com.hejitech.kiln.voice.DictationState.Recording)?.owner == "conversation") kiln.dictation.cancel()
    }
    val fullness by animateFloatAsState(if (full) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 420f), label = "full")
    // Kept composed once built (#146): building the conversation took ~40 ms in the first frame of
    // every open. It's built once, a moment after Home appears, and closed it's laid out but not
    // placed: not drawn, not touchable.
    var warm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(1500); warm = true }
    val hidden = !open && p == 0f
    if (hidden && !warm) return
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val statusTop = WindowInsets.statusBars.getTop(density).toFloat()
    val gap = with(density) { 64.dp.toPx() }
    val closeAt = with(density) { 140.dp.toPx() }
    val fullAt = with(density) { 72.dp.toPx() }
    // Where the ask bar's own corners are, and the sheet's.
    val barCorner = with(density) { 18.dp.toPx() }
    val sheetCorner = with(density) { 28.dp.toPx() }

    BoxWithConstraints(
        Modifier.then(if (hidden) Modifier.layout { m, c -> m.measure(c); layout(0, 0) {} } else Modifier)
            .fillMaxSize().background(K.scrim.copy(alpha = 0.35f * pc))
            .then(if (open) Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose) else Modifier),
    ) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val rest = (statusTop + gap) * (1f - fullness)
        val top = (rest + drag.value).coerceAtLeast(0f)
        val start = from ?: Rect(0f, h, w, h + h * 0.4f)
        // Wide screens: a centred sheet, at most 1000 dp, that widens to the screen when full.
        val maxSheet = with(density) { 1000.dp.toPx() }
        val sw = if (w > maxSheet * 1.15f) lerp(maxSheet, w, fullness.coerceIn(0f, 1f)) else w
        val sl = (w - sw) / 2f
        val l = lerp(start.left, sl, p); val t = lerp(start.top, top, p)
        val r = lerp(start.right, sl + sw, p); val b = lerp(start.bottom, h, p)
        val corner = lerp(barCorner, sheetCorner * (1f - fullness.coerceIn(0f, 1f)), pc).coerceAtLeast(0f)
        val shape = RoundedCornerShape(with(density) { corner.toDp() }, with(density) { corner.toDp() },
            with(density) { (barCorner * (1f - pc)).toDp() }, with(density) { (barCorner * (1f - pc)).toDp() })
        // The bar's paper turns into the conversation's page as it grows.
        val color = androidx.compose.ui.graphics.lerp(glass, K.bg, (pc * 1.4f).coerceAtMost(1f))
        Box(
            Modifier
                .layout { m, _ ->
                    val cw = (r - l).roundToInt().coerceAtLeast(1); val ch = (b - t).roundToInt().coerceAtLeast(1)
                    val pl = m.measure(Constraints.fixed(cw, ch))
                    layout(constraints.maxWidth, constraints.maxHeight) { pl.place(l.roundToInt(), t.roundToInt()) }
                }
                .testTag("conversation-sheet")
                .graphicsLayer {
                    rotationX = 10f * (1f - pc)
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                    cameraDistance = 18f * this.density
                }
                .clip(shape).background(color)
                .border(1.dp, K.line.copy(alpha = pc), shape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            // Laid out at its final size and revealed, not squashed, while the sheet grows.
            Column(
                Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                    .layout { m, _ ->
                        val pl = m.measure(Constraints.fixed(sw.roundToInt(), (h - top).roundToInt().coerceAtLeast(1)))
                        layout(pl.width, pl.height) { pl.place(0, 0) }
                    }
                    .graphicsLayer { alpha = ((pc - 0.35f) / 0.65f).coerceIn(0f, 1f) }
                    .padding(top = with(density) { (statusTop * fullness.coerceIn(0f, 1f)).toDp() })
                    .navigationBarsPadding().imePadding(),
            ) {
                Column(
                    Modifier.fillMaxWidth().testTag("sheet-handle").pointerInput(full) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                val d = drag.value
                                when {
                                    !full && d < -fullAt -> full = true
                                    full && d > fullAt -> full = false
                                    !full && d > closeAt -> onClose()
                                }
                                scope.launch { drag.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 420f)) }
                            },
                            onDragCancel = { scope.launch { drag.animateTo(0f) } },
                        ) { _, dy ->
                            val min = -rest
                            scope.launch { drag.snapTo((drag.value + dy).coerceAtLeast(min)) }
                        }
                    },
                ) {
                    Box(Modifier.padding(top = 10.dp).align(Alignment.CenterHorizontally).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(K.dim.copy(alpha = 0.4f)))
                    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Conversation", color = K.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Icon(Icons.Outlined.History, "Conversations", tint = K.dim, modifier = Modifier.clip(CircleShape).clickable { kiln.runtime.refreshConversations(); history = true }.padding(10.dp).size(19.dp))
                        Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable { kiln.runtime.newConversation() }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Add, null, tint = K.ember, modifier = Modifier.size(16.dp))
                            Text("New", color = K.ember, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Icon(
                            if (full) Icons.Outlined.CloseFullscreen else Icons.Outlined.OpenInFull, if (full) "Exit full screen" else "Full screen", tint = K.dim,
                            modifier = Modifier.clip(CircleShape).clickable { full = !full }.padding(10.dp).size(18.dp),
                        )
                        Icon(Icons.Outlined.KeyboardArrowDown, "Close", tint = K.dim, modifier = Modifier.clip(CircleShape).clickable(onClick = onClose).padding(8.dp).size(22.dp))
                    }
                    LiveUse(kiln, Modifier.padding(start = 18.dp, bottom = 4.dp))
                }
                Box(Modifier.readable(880.dp).weight(1f)) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalSheetActive provides open) { AgentScreen(kiln, onOpenPlugin = onOpenPlugin, onSettings = onSettings) }
                }
            }
            if (history) GlassSheet(onClose = { history = false }) { HistorySheet(kiln) { history = false } }
        }
    }
}

private fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f

/**
 * Which phone widgets Home shows, and which plugins. Two paper panels at a readable width (like
 * Settings), each row with its icon in a small tile and its switch close by. Plugins are listed in
 * Home's order (most recently used first); the first one shown is tagged "live". On a wide screen a
 * small sketch of Home sits beside the list and follows the switches.
 */
@Composable
fun EditHomeScreen(kiln: Kiln) {
    val choices by kiln.home.choices.collectAsState()
    val changes by kiln.store.changes.collectAsState()
    val plugins = remember(changes, choices.opened) { homePlugins(kiln, choices.opened) }
    // Home runs the first plugin that isn't hidden live (HomeScreen's `shown.first()`).
    val liveId = plugins.firstOrNull { it.id !in choices.hidden }?.id
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = maxWidth >= 840.dp
        val list: @Composable (Modifier) -> Unit = { m ->
            Column(m.verticalScroll(rememberScrollState())) {
                Header(Icons.Outlined.Shield, "Your phone", "Drawn by Origami from what's on the phone")
                EditPanel {
                    Fixed.entries.forEachIndexed { i, w ->
                        if (i > 0) RowDivider()
                        ToggleRow(
                            title = w.label, sub = w.note, on = w in choices.fixed,
                            tile = { Icon(fixedIcon(w), null, tint = K.ember, modifier = Modifier.size(18.dp)) },
                        ) { kiln.home.setFixed(w, it); kiln.facts.refresh() }
                    }
                }
                Header(Icons.Outlined.AutoAwesome, "Made by Origami", "Most recently used first; the first one runs live")
                EditPanel {
                    if (plugins.isEmpty()) Text("Nothing built yet.", color = K.dim, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 16.dp))
                    plugins.forEachIndexed { i, p ->
                        if (i > 0) RowDivider()
                        val g = p.glance?.let { listOf(it.value, it.text).filter(String::isNotEmpty).joinToString(" · ") } ?: p.manifest.description
                        ToggleRow(
                            title = p.manifest.name, sub = g, on = p.id !in choices.hidden, live = p.id == liveId,
                            tile = { PluginGlyph(p.manifest.icon, 17.sp) }, tileTint = pluginTint(p.id),
                        ) { kiln.home.setShown(p.id, it) }
                    }
                }
                Text(
                    "A plugin's card shows what it publishes about itself (plain text, under its own name). Weather sends your rough location to open-meteo.com at most once an hour; it's in Activity under Origami.",
                    color = K.faint, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 40.dp),
                )
            }
        }
        if (side) {
            Row(Modifier.readable(760.dp).fillMaxHeight().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                list(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(232.dp).padding(top = 20.dp)) {
                    Text("Home, roughly", color = K.dim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
                    HomeSketch(choices.fixed, plugins.filter { it.id !in choices.hidden })
                    val nFixed = Fixed.entries.count { it in choices.fixed }
                    val nShown = plugins.count { it.id !in choices.hidden }
                    Text(
                        "$nFixed phone ${if (nFixed == 1) "widget" else "widgets"} · $nShown ${if (nShown == 1) "plugin" else "plugins"}",
                        color = K.faint, fontSize = 11.sp, modifier = Modifier.padding(start = 2.dp, top = 10.dp),
                    )
                }
            }
        } else {
            list(Modifier.readable(760.dp).fillMaxHeight().padding(horizontal = 16.dp))
        }
    }
}

/** The icons Home's own widget cards use. */
private fun fixedIcon(w: Fixed): ImageVector = when (w) {
    Fixed.Event -> Icons.Outlined.Event
    Fixed.Weather -> Icons.Outlined.WbCloudy
    Fixed.Messages -> Icons.Outlined.ChatBubbleOutline
    Fixed.Battery -> Icons.Outlined.BatteryStd
}

@Composable
private fun EditPanel(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().paper(16.dp)) { content() }
}

@Composable
private fun RowDivider() {
    Box(Modifier.fillMaxWidth().padding(start = 62.dp).height(1.dp).background(K.line.copy(alpha = 0.6f)))
}

@Composable
private fun Header(icon: ImageVector, title: String, note: String) {
    // The note on its own line: beside the title it was cut off on a phone.
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, top = 20.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = K.ember, modifier = Modifier.size(15.dp))
            Text(" $title", color = K.ember, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(note, color = K.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun ToggleRow(
    title: String, sub: String, on: Boolean, live: Boolean = false,
    tile: @Composable () -> Unit, tileTint: androidx.compose.ui.graphics.Color = K.ember,
    onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(tileTint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { tile() }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = if (on) K.text else K.dim, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (live) {
                    Text(
                        "live", color = K.ember, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 8.dp).clip(CircleShape).background(K.emberDim).padding(horizontal = 7.dp, vertical = 1.dp),
                    )
                }
            }
            if (sub.isNotEmpty()) Text(sub, color = K.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
        Switch(on)
    }
}

/**
 * A schematic of the landscape Home: the phone's widgets stacked on the left, the live plugin as a
 * large card and the others as small glance cards on the right. Only what's switched on is drawn.
 */
@Composable
private fun HomeSketch(fixed: Set<Fixed>, shown: List<HomePlugin>) {
    val bar = K.text.copy(alpha = if (K.palette.dark) 0.10f else 0.07f)
    Box(Modifier.fillMaxWidth().height(146.dp).paper(14.dp).background(homeBrush).padding(8.dp)) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(0.36f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.fillMaxWidth(0.62f).height(11.dp).clip(RoundedCornerShape(3.dp)).background(K.text.copy(alpha = 0.22f)))
                Box(Modifier.fillMaxWidth(0.8f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(bar))
                Fixed.entries.filter { it in fixed }.forEach { w ->
                    Row(
                        Modifier.fillMaxWidth().height(17.dp).clip(RoundedCornerShape(4.dp)).background(glass).padding(horizontal = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(fixedIcon(w), null, tint = K.dim, modifier = Modifier.size(9.dp))
                        Box(Modifier.padding(start = 3.dp).weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(bar))
                    }
                }
            }
            Column(Modifier.weight(0.64f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (shown.isEmpty()) {
                    Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(5.dp)).background(bar), contentAlignment = Alignment.Center) {
                        Text("Nothing on Home", color = K.faint, fontSize = 9.sp)
                    }
                } else {
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        SketchCard(shown[0], live = true, modifier = Modifier.weight(1.6f).fillMaxHeight())
                        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            shown.drop(1).take(2).forEach { SketchCard(it, live = false, modifier = Modifier.fillMaxWidth().weight(1f)) }
                            if (shown.size < 3) Box(Modifier.weight((3 - shown.size).toFloat()))
                        }
                    }
                    val more = shown.drop(3).take(3)
                    if (more.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().height(24.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            more.forEach { SketchCard(it, live = false, modifier = Modifier.weight(1f).fillMaxHeight()) }
                            repeat(3 - more.size) { Box(Modifier.weight(1f)) }
                        }
                    }
                }
                // The ask bar.
                Box(Modifier.fillMaxWidth().height(9.dp).clip(CircleShape).background(glass))
            }
        }
    }
}

@Composable
private fun SketchCard(p: HomePlugin, live: Boolean, modifier: Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(5.dp)).background(glass)
            .then(if (live) Modifier.border(1.dp, K.ember.copy(alpha = 0.7f), RoundedCornerShape(5.dp)) else Modifier)
            .padding(3.dp),
    ) {
        PluginGlyph(p.manifest.icon, if (live) 11.sp else 8.sp, Modifier.align(Alignment.TopStart))
        if (live) Text("live", color = K.ember, fontSize = 7.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.BottomEnd))
    }
}
