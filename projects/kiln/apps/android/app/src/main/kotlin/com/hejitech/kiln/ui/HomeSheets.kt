package com.hejitech.kiln.ui

import androidx.compose.foundation.background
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

/** The conversation, pulled up over Home from the ask bar. Drag the handle down (or Back) to close. */
@Composable
fun ConversationSheet(kiln: Kiln, onOpenPlugin: (String) -> Unit, onSettings: () -> Unit, onClose: () -> Unit) {
    var drag by remember { mutableFloatStateOf(0f) }
    val closeAt = with(LocalDensity.current) { 140.dp.toPx() }
    Box(Modifier.fillMaxSize().background(K.scrim.copy(alpha = 0.35f)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().padding(top = 64.dp).offset { IntOffset(0, drag.roundToInt()) }
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(K.bg)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .navigationBarsPadding().imePadding(),
        ) {
            Column(
                Modifier.fillMaxWidth().pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { if (drag > closeAt) onClose(); drag = 0f },
                        onDragCancel = { drag = 0f },
                    ) { _, dy -> drag = (drag + dy).coerceAtLeast(0f) }
                },
            ) {
                Box(Modifier.padding(top = 10.dp).align(Alignment.CenterHorizontally).size(width = 36.dp, height = 4.dp).clip(CircleShape).background(K.dim.copy(alpha = 0.4f)))
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Conversation", color = K.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable { kiln.runtime.newConversation() }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Add, null, tint = K.ember, modifier = Modifier.size(16.dp))
                        Text("New", color = K.ember, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Icon(Icons.Outlined.KeyboardArrowDown, "Close", tint = K.dim, modifier = Modifier.clip(CircleShape).clickable(onClick = onClose).padding(8.dp).size(22.dp))
                }
                LiveUse(kiln, Modifier.padding(start = 18.dp, bottom = 4.dp))
            }
            AgentScreen(kiln, onOpenPlugin = onOpenPlugin, onSettings = onSettings)
        }
    }
}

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
