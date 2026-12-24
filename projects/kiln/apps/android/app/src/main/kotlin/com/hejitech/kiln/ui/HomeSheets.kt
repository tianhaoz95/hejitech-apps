package com.hejitech.kiln.ui

import androidx.compose.material.icons.outlined.History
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
@Composable
fun ConversationSheet(kiln: Kiln, open: Boolean, from: Rect?, onOpenPlugin: (String) -> Unit, onSettings: () -> Unit, onClose: () -> Unit) {
    // The spring overshoots a little past 1: positions may, corners and colours may not.
    val p by animateFloatAsState(if (open) 1f else 0f, spring(dampingRatio = 0.86f, stiffness = 360f), label = "sheet")
    val pc = p.coerceIn(0f, 1f)
    var full by rememberSaveable { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    LaunchedEffect(open) { if (open) { full = false; history = false } }
    val fullness by animateFloatAsState(if (full) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 420f), label = "full")
    if (!open && p == 0f) return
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
        Modifier.fillMaxSize().background(K.scrim.copy(alpha = 0.35f * pc))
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
                .clip(shape).background(color)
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
                    AgentScreen(kiln, onOpenPlugin = onOpenPlugin, onSettings = onSettings)
                }
            }
            if (history) GlassSheet(onClose = { history = false }) { HistorySheet(kiln) { history = false } }
        }
    }
}

private fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f

/** Which phone widgets Home shows, and which plugins. */
@Composable
fun EditHomeScreen(kiln: Kiln) {
    val choices by kiln.home.choices.collectAsState()
    val changes by kiln.store.changes.collectAsState()
    val plugins = remember(changes, choices.opened) { homePlugins(kiln, choices.opened) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Header(Icons.Outlined.Shield, "Your phone", "Drawn by Origami from what's on the phone")
        Fixed.entries.forEach { w ->
            ToggleRow(w.label, w.note, w in choices.fixed) { kiln.home.setFixed(w, it); kiln.facts.refresh() }
        }
        Header(Icons.Outlined.AutoAwesome, "Made by Origami", "Most recently used first; the first one runs live")
        if (plugins.isEmpty()) Text("Nothing built yet.", color = K.dim, fontSize = 14.sp, modifier = Modifier.padding(vertical = 10.dp))
        plugins.forEach { p ->
            val g = p.glance?.let { listOf(it.value, it.text).filter(String::isNotEmpty).joinToString(" · ") } ?: p.manifest.description
            ToggleRow("${p.manifest.icon}  ${p.manifest.name}", g, p.id !in choices.hidden) { kiln.home.setShown(p.id, it) }
        }
        Text(
            "A plugin's card shows what it publishes about itself (plain text, under its own name). Weather sends your rough location to open-meteo.com at most once an hour; it's in Activity as \"kiln\".",
            color = K.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 18.dp, bottom = 40.dp),
        )
    }
}

@Composable
private fun Header(icon: ImageVector, title: String, note: String) {
    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = K.ember, modifier = Modifier.size(15.dp))
        Text(" $title", color = K.ember, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text("  $note", color = K.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ToggleRow(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onChange(!on) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = K.text, fontSize = 15.sp)
            if (sub.isNotEmpty()) Text(sub, color = K.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
        Switch(on)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(K.line.copy(alpha = 0.6f)))
}
