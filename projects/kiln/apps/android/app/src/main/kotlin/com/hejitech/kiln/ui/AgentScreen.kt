package com.hejitech.kiln.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.core.acp.KilnJson
import com.hejitech.kiln.core.timeline.Item
import com.hejitech.kiln.runtime.RuntimeStatus
import com.hejitech.kiln.runtime.PhoneModelStatus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The conversation with the agent: what the person asked, what the agent did, what it showed. */
@Composable
fun AgentScreen(kiln: Kiln, onOpenPlugin: (String) -> Unit, onSettings: () -> Unit) {
    val timeline by kiln.runtime.timeline.collectAsState()
    val status by kiln.runtime.status.collectAsState()
    val list = rememberLazyListState()
    LaunchedEffect(timeline.items.size, (timeline.items.lastOrNull() as? Item.Agent)?.text?.length) {
        if (timeline.items.isNotEmpty()) list.animateScrollToItem(timeline.items.lastIndex)
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                status is RuntimeStatus.NeedsModel -> NeedsModel(onSettings)
                status is RuntimeStatus.Failed -> Failed(status as RuntimeStatus.Failed) { kiln.runtime.restart() }
                timeline.items.isEmpty() -> Welcome(status) { kiln.runtime.prompt(it) }
                else -> LazyColumn(
                    state = list, modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(timeline.items, key = { it.key }) { item -> TimelineItem(kiln, item, onOpenPlugin) }
                }
            }
        }
        val phone by kiln.phoneModel.status.collectAsState()
        val model by kiln.runtime.model.collectAsState()
        StatusLine(status, timeline.usedTokens, timeline.contextSize, phoneLabel(phone, model))
        Composer(
            kiln,
            busy = status == RuntimeStatus.Working,
            enabled = status == RuntimeStatus.Ready || status == RuntimeStatus.Working,
            onSend = { kiln.runtime.prompt(it) },
            onStop = { kiln.runtime.cancel() },
        )
    }
}

@Composable
private fun TimelineItem(kiln: Kiln, item: Item, onOpenPlugin: (String) -> Unit) {
    when (item) {
        is Item.User -> Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text("›", color = K.ember, fontFamily = K.mono, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.width(8.dp))
            Text(item.text, color = K.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        is Item.Agent -> MarkdownText(item.text)
        is Item.Thought -> Thought(item.text)
        is Item.Tool -> ToolRow(item)
        is Item.Surface -> SurfaceCard(kiln, item, onOpenPlugin)
        is Item.Plan -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(K.panel).padding(10.dp)) {
            item.entries.forEach { e ->
                val mark = when (e.status) { "completed" -> "☑"; "in_progress" -> "◐"; else -> "☐" }
                Text("$mark ${e.content}", color = if (e.status == "completed") K.dim else K.text, fontSize = 14.sp)
            }
        }
        is Item.Notice -> Text(item.text, color = if (item.error) K.bad else K.dim, fontFamily = K.mono, fontSize = 12.sp)
    }
}

@Composable
private fun Thought(text: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.clickable { open = !open }) {
        Text(
            if (open) "∴ thinking" else "∴ " + text.replace('\n', ' ').take(90) + if (text.length > 90) "…" else "",
            color = K.faint, fontStyle = FontStyle.Italic, fontSize = 13.sp, maxLines = if (open) 1 else 2, overflow = TextOverflow.Ellipsis,
        )
        if (open) Text(text, color = K.dim, fontSize = 13.sp, fontStyle = FontStyle.Italic, modifier = Modifier.padding(start = 12.dp, top = 4.dp))
    }
}

/** One tool call, Claude Code style: a status glyph, the tool, the gist of its input; tap for details. */
@Composable
private fun ToolRow(t: Item.Tool) {
    var open by rememberSaveable(t.key) { mutableStateOf(false) }
    val (glyph, color) = when (t.status) {
        "completed" -> "✓" to K.ok
        "failed" -> "✗" to K.bad
        else -> "●" to K.ember
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(K.panel).clickable { open = !open }.padding(horizontal = 10.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(glyph, color = color, fontFamily = K.mono, fontSize = 13.sp)
            Spacer(Modifier.width(8.dp))
            Text(prettyTool(t.title), color = K.text, fontFamily = K.mono, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Spacer(Modifier.width(8.dp))
            Text(gist(t.input), style = K.monoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        if (!open && t.status == "failed" && t.output != null) {
            Text(t.output.orEmpty().take(160), color = K.bad, fontFamily = K.mono, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 20.dp, top = 2.dp))
        }
        if (open) {
            t.input?.let { Detail("input", it) }
            t.output?.let { Detail("output", it) }
        }
    }
}

@Composable
private fun Detail(label: String, text: String) {
    Text(label, style = K.monoSmall, modifier = Modifier.padding(top = 8.dp, start = 20.dp))
    Text(text.take(4000), color = K.text, fontFamily = K.mono, fontSize = 11.sp, modifier = Modifier.padding(start = 20.dp, top = 2.dp))
}

/** `mcp__kiln__phone_location_get` → `phone location get`; dsh's own tools keep their names. */
fun prettyTool(title: String): String = title.substringAfterLast("__").replace('_', ' ')

fun gist(input: String?): String {
    if (input == null) return ""
    val o = runCatching { KilnJson.parseToJsonElement(input) as? JsonObject }.getOrNull() ?: return input.take(80)
    val preferred = listOf("file_path", "path", "id", "title", "label", "to", "number", "query", "url", "pattern", "text", "collection")
    val key = preferred.firstOrNull { o.containsKey(it) } ?: o.keys.firstOrNull() ?: return ""
    val v = o[key]
    return (if (v is JsonPrimitive) v.content else v.toString()).replace('\n', ' ').take(100)
}

@Composable
private fun SurfaceCard(kiln: Kiln, s: Item.Surface, onOpenPlugin: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, K.line, RoundedCornerShape(12.dp))) {
        Row(Modifier.fillMaxWidth().background(K.panel).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(s.title, color = K.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (s.pluginId != null) Text("open ↗", color = K.ember, fontFamily = K.mono, fontSize = 12.sp, modifier = Modifier.clickable { s.pluginId?.let(onOpenPlugin) })
        }
        SurfaceView(kiln, s.url, Modifier.fillMaxWidth().height(if (s.pluginId != null) 300.dp else 380.dp))
    }
}

private fun phoneLabel(p: PhoneModelStatus, model: String?) = when (p) {
    PhoneModelStatus.Ready -> if (model?.contains("on this phone") == true) " · on-phone model" else " · ⚡ on-phone"
    PhoneModelStatus.Starting, PhoneModelStatus.Warming -> " · on-phone model loading"
    is PhoneModelStatus.Failed -> " · on-phone model failed"
    else -> ""
}

@Composable
private fun StatusLine(status: RuntimeStatus, used: Int, size: Int, phone: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusDot(status)
        Spacer(Modifier.width(6.dp))
        Text(
            statusText(status) + (if (size > 0) " · ${"%.1f".format(used / 1000f)}k/${size / 1000}k" else "") + phone,
            style = K.monoSmall, modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun Composer(kiln: Kiln, busy: Boolean, enabled: Boolean, onSend: (String) -> Unit, onStop: () -> Unit) {
    // The text box doubles as the recorder (decision #27): the mic turns it into ✕ · wave · ✓ with
    // the words typing themselves in; ✓ leaves them here to fix or send.
    val voice = rememberVoiceDraft(kiln, "conversation")
    val rec = voice.recording
    val box = Modifier.fillMaxWidth().padding(10.dp).clip(RoundedCornerShape(16.dp)).background(K.panel)
    if (rec != null || voice.finishing) {
        Column(
            box.border(1.dp, K.ember.copy(alpha = 0.45f), RoundedCornerShape(16.dp)).padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiveText(if (voice.finishing || rec == null) voice.value.text else joinDraft(voice.value.text, rec.text), "Listening…", 15.sp)
            RecordingRow(rec, voice.finishing, onCancel = voice::cancel, onDone = voice::done)
        }
        return
    }
    Row(
        box.border(1.dp, K.line, RoundedCornerShape(16.dp)).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
            if (voice.value.text.isEmpty()) Text(if (enabled) "Ask, or describe something to build…" else "The agent isn't running", color = K.faint, fontSize = 15.sp)
            BasicTextField(
                value = voice.value, onValueChange = { voice.value = it }, enabled = enabled,
                textStyle = TextStyle(color = K.text, fontSize = 15.sp), cursorBrush = SolidColor(K.ember),
                modifier = Modifier.fillMaxWidth().heightIn(max = 140.dp),
            )
        }
        if (!busy && enabled) {
            Box(
                Modifier.padding(end = 6.dp).size(36.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = voice::start),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Mic, "Speak", tint = K.dim, modifier = Modifier.size(20.dp)) }
        }
        val canSend = enabled && !busy && voice.value.text.isNotBlank()
        Text(
            if (busy) "■" else "↑",
            color = if (busy || canSend) K.onEmber else K.faint, fontWeight = FontWeight.Bold, fontSize = 16.sp,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (busy || canSend) K.ember else K.panel2)
                .clickable(enabled = busy || canSend) { if (busy) onStop() else { onSend(voice.value.text.trim()); voice.clear() } }
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Welcome(status: RuntimeStatus, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("There are no apps.", color = K.text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        Text("Ask for anything. What you'll want again, Origami builds.", color = K.dim, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(20.dp))
        if (status is RuntimeStatus.Installing || status == RuntimeStatus.Starting) {
            Text(statusText(status), style = K.monoSmall)
        } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "Build me a tea timer with a 4 minute preset",
                "How's my battery?",
                "Make a grocery list I can check off",
                "Turn on the flashlight",
            ).forEach { s ->
                Text(
                    s, color = K.text, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, K.line, RoundedCornerShape(12.dp)).clickable { onPick(s) }.padding(horizontal = 12.dp, vertical = 9.dp),
                )
            }
        }
    }
}

@Composable
private fun NeedsModel(onSettings: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("Origami needs a model", color = K.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Turn on the on-phone model, add a DeepSeek API key, or point Origami at an OpenAI-compatible server (Ollama on a computer works over adb reverse).",
            color = K.dim, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            "Open settings", color = K.onEmber, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 18.dp).clip(RoundedCornerShape(12.dp)).background(K.ember).clickable(onClick = onSettings).padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun Failed(f: RuntimeStatus.Failed, onRestart: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text("The agent stopped", color = K.bad, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(f.message, color = K.dim, modifier = Modifier.padding(vertical = 8.dp))
        Text(
            f.log.takeLast(2500), fontFamily = K.mono, fontSize = 10.sp, color = K.dim,
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).clip(RoundedCornerShape(8.dp)).background(K.panel).padding(8.dp),
        )
        Text(
            "Restart", color = K.onEmber, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 14.dp).clip(RoundedCornerShape(12.dp)).background(K.ember).clickable(onClick = onRestart).padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
}
