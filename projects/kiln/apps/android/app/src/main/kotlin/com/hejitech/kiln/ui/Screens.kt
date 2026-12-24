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
import java.util.Date

/** The plugins the agent built: Kiln's answer to an app drawer. */
@Composable
fun PluginsScreen(kiln: Kiln, onOpen: (String) -> Unit, onMenu: (String) -> Unit) {
    val changes by kiln.store.changes.collectAsState()
    val plugins = remember(changes) { kiln.store.list().filter { it.currentVersion != null } }
    if (plugins.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("Nothing built yet", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("Ask the agent for something you'll come back to (a timer, a list, a tracker) and it lands here.", color = K.dim, modifier = Modifier.padding(top = 6.dp))
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Adaptive(minSize = 104.dp), contentPadding = PaddingValues(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(plugins, key = { it.id }) { p ->
                val m = p.currentVersion!!.manifest
                Column(
                    Modifier.clip(RoundedCornerShape(14.dp)).combinedClickable(onLongClick = { onMenu(p.id) }) { onOpen(p.id) }.padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp)).background(K.panel).border(1.dp, K.line, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                        Text(m.icon, fontSize = 34.sp)
                    }
                    Text(m.name, color = K.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                    Text("details", style = K.monoSmall.copy(fontSize = 10.sp), modifier = Modifier.clickable { onMenu(p.id) }.padding(2.dp))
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
                Text(cur.manifest.icon, fontSize = 30.sp)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(cur.manifest.name, color = K.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    if (cur.manifest.description.isNotBlank()) Text(cur.manifest.description, color = K.dim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Text("Can", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 2.dp))
            if (cur.approved.isEmpty()) Text("Nothing: no access to your phone or data", color = K.text, fontSize = 14.sp)
            cur.approved.forEach { Text("· " + Capabilities.describe(it), color = K.text, fontSize = 14.sp) }
            Text("Versions", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
            p.versions.sortedByDescending { it.version }.take(5).forEach { v ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "v${v.version}  " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(v.createdAt)),
                        color = if (v.version == p.current) K.text else K.dim, fontFamily = K.mono, fontSize = 13.sp, modifier = Modifier.weight(1f),
                    )
                    when {
                        v.version == p.current -> Text("running", color = K.dim, fontSize = 12.sp)
                        v.approved.isNotEmpty() || v.manifest.capabilities.isEmpty() -> Text("run this", color = K.ember, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { kiln.store.rollback(id, v.version) })
                        else -> Text("not approved", color = K.faint, fontSize = 12.sp)
                    }
                }
            }
            if (!confirm) Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SheetButton("Remove", K.bad.copy(alpha = 0.12f), K.bad, Modifier.weight(1f).testTag("plugin-remove")) { confirm = true }
                SheetButton("Open", K.ember, K.onEmber, Modifier.weight(1f)) { onClose(); onOpen(id) }
            } else Column(Modifier.padding(top = 18.dp)) {
                Text("Remove ${cur.manifest.name} and all its versions? What it saved in your data collections stays.", color = K.text, fontSize = 14.sp)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SheetButton("Keep", K.panel2, K.text, Modifier.weight(1f)) { confirm = false }
                    SheetButton("Remove", K.bad, Color.White, Modifier.weight(1f).testTag("plugin-remove-confirm")) {
                        kiln.store.remove(id); kiln.home.forget(id)
                        kiln.audit.record(com.hejitech.kiln.broker.AuditEntry(System.currentTimeMillis(), "you", "plugin.remove", cur.manifest.name, "allowed", id))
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

/** Everything the broker did, newest first: who, what, and whether it was allowed. */
@Composable
fun ActivityScreen(kiln: Kiln) {
    val entries by kiln.audit.entries.collectAsState()
    if (entries.isEmpty()) {
        Text("Nothing yet. Every use of the phone's hardware and your data shows up here.", color = K.dim, modifier = Modifier.padding(24.dp))
        return
    }
    val fmt = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(entries.take(300)) { e ->
            val color = when {
                e.outcome == "denied" || e.outcome == "asked-denied" -> K.bad
                e.outcome == "failed" -> K.warn
                else -> K.ok
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(K.panel).padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fmt.format(Date(e.at)), style = K.monoSmall)
                    Spacer(Modifier.width(8.dp))
                    Text(e.caller, color = K.text, fontFamily = K.mono, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(e.outcome, color = color, fontFamily = K.mono, fontSize = 11.sp)
                }
                Text(e.summary, color = K.text, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                Text(e.grant, style = K.monoSmall)
            }
        }
    }
}

