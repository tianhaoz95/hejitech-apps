package com.hejitech.kiln.ui

import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.animation.core.animateFloat
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.asImageBitmap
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
    val active = LocalSheetActive.current
    LaunchedEffect(active) { if (active) kiln.readAloud.prepare() else kiln.readAloud.stop() }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { kiln.readAloud.stop() } }
    val live by kiln.runtime.live.collectAsState()
    val showLive = live != null && status == RuntimeStatus.Working
    LaunchedEffect(timeline.items.size, (timeline.items.lastOrNull() as? Item.Agent)?.text?.length, showLive, live?.text?.length, live?.tool) {
        if (timeline.items.isNotEmpty()) list.animateScrollToItem(timeline.items.lastIndex + if (showLive) 1 else 0)
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                status is RuntimeStatus.NeedsModel -> NeedsModel(onSettings)
                status is RuntimeStatus.Failed -> Failed(status as RuntimeStatus.Failed) { kiln.runtime.restart() }
                timeline.items.isEmpty() -> Welcome(status) { kiln.runtime.prompt(it) }
                else -> LazyColumn(
                    // Soft edges rather than cut lines (#135): the bottom always, the top once scrolled.
                    state = list, modifier = Modifier.fillMaxSize().fadeBottom(fade = 24.dp, top = if (list.canScrollBackward) 18.dp else 0.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = Pad, end = Pad, top = 8.dp, bottom = 26.dp),
                ) {
                    val lastKey = timeline.items.lastOrNull()?.key
                    val working = status == RuntimeStatus.Working
                    val items = timeline.items
                    itemsIndexed(items, key = { _, it -> it.key }) { i, item ->
                        Box(Modifier.fillMaxWidth().padding(top = if (i == 0) 0.dp else gap(items[i - 1], item))) {
                            TimelineItem(kiln, item, onOpenPlugin, done = !(working && item.key == lastKey))
                        }
                    }
                    if (showLive) item(key = "live") {
                        live?.let { Box(Modifier.padding(top = if ((items.lastOrNull() is Item.Tool) && it.text.isBlank()) 4.dp else 12.dp)) { LiveRow(it) } }
                    }
                }
            }
        }
        val phone by kiln.phoneModel.status.collectAsState()
        val model by kiln.runtime.model.collectAsState()
        val dl by kiln.phoneModel.download.state.collectAsState()
        StatusLine(status, timeline.usedTokens, timeline.contextSize, phoneLabel(phone, model, dl))
        Composer(
            kiln,
            busy = status == RuntimeStatus.Working,
            enabled = status == RuntimeStatus.Ready || status == RuntimeStatus.Working,
            onSend = { text, attached ->
                kiln.runtime.prompt(text, attached.filterIsInstance<com.hejitech.kiln.runtime.Attachment.Photo>().map { it.file }, attached)
            },
            onStop = { kiln.runtime.cancel() },
            onSettings = onSettings,
        )
    }
}

/** The conversation's side margin; the status line and the composer line up with it. */
private val Pad = 16.dp

/**
 * Space above an item, by what came before: a run of tool calls reads as one block, a new turn of
 * the person's gets air above it, everything else the usual gap.
 */
private fun gap(prev: Item, item: Item) = when {
    item is Item.User -> 20.dp
    prev is Item.Tool && item is Item.Tool -> 4.dp
    prev is Item.Thought && item is Item.Tool || prev is Item.Tool && item is Item.Thought -> 6.dp
    else -> 12.dp
}

@Composable
private fun TimelineItem(kiln: Kiln, item: Item, onOpenPlugin: (String) -> Unit, done: Boolean = true) {
    when (item) {
        // The person's turn: a bubble on the right, held to a reading width; the agent's text runs
        // full width on the left, like the Claude app.
        is Item.User -> BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            val max = minOf(maxWidth * 0.82f, 560.dp)
            Column(Modifier.widthIn(max = max), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (item.images.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item.images.forEach { PhotoThumb(java.io.File(it), 96.dp) }
                }
                if (item.text.isNotEmpty()) Text(
                    item.text, color = K.text, fontSize = 15.sp, lineHeight = 21.sp,
                    modifier = Modifier.clip(RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp)).background(K.panel2)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                )
                item.attachments.forEach {
                    Text(it, color = K.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, K.line, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
                }
            }
        }
        is Item.Agent -> Column(Modifier.fillMaxWidth().padding(end = 8.dp)) {
            AgentMarkdown(item.text)
            if (done && item.text.isNotBlank()) ReadAloudButton(kiln, item.key, item.text)
        }
        is Item.Thought -> Thought(item.text)
        is Item.Tool -> ToolRow(item, kiln.broker.describeTool(item.title, item.input))
        is Item.Surface -> SurfaceCard(kiln, item, onOpenPlugin)
        is Item.Plan -> PlanCard(item)
        is Item.Notice -> NoticeRow(item)
    }
}

/** The agent's plan: a small checklist with how far along it is. */
@Composable
private fun PlanCard(p: Item.Plan) {
    val done = p.entries.count { it.status == "completed" }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(K.panel).border(1.dp, K.line, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Plan", color = K.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text("$done of ${p.entries.size}", style = K.monoSmall)
        }
        p.entries.forEach { e ->
            Row {
                val (mark, color) = when (e.status) { "completed" -> "✓" to K.ok; "in_progress" -> "◐" to K.ember; else -> "○" to K.faint }
                Text(mark, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(20.dp))
                Text(
                    e.content, fontSize = 14.sp, lineHeight = 19.sp,
                    color = when (e.status) { "completed" -> K.dim; else -> K.text },
                    fontWeight = if (e.status == "in_progress") FontWeight.Medium else FontWeight.Normal,
                )
            }
        }
    }
}

/** A line from Origami itself: quiet when it's information, a tinted row with a mark when it's an error. */
@Composable
private fun NoticeRow(n: Item.Notice) {
    if (n.error) Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(K.bad.copy(alpha = 0.08f))
            .border(1.dp, K.bad.copy(alpha = 0.3f), RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Icon(Icons.Outlined.ErrorOutline, null, tint = K.bad, modifier = Modifier.padding(top = 1.dp).size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(n.text, color = K.bad, fontSize = 13.sp, lineHeight = 18.sp)
    } else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 2.dp)) {
        Box(Modifier.size(4.dp).clip(androidx.compose.foundation.shape.CircleShape).background(K.faint))
        Spacer(Modifier.width(8.dp))
        Text(n.text, color = K.dim, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Agent Markdown with code that stays readable: prose and headings through [MarkdownText], fenced
 * code as a block of its own that scrolls sideways instead of wrapping, held to a height, with its
 * language and a copy button. A fence still being written (an odd count) shows as code too.
 */
@Composable
private fun AgentMarkdown(text: String) {
    val parts = text.split("```")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        parts.forEachIndexed { i, part ->
            if (i % 2 == 1) CodeBlock(part.substringBefore('\n', "").trim(), part.substringAfter('\n', part).trimEnd())
            else if (part.isNotBlank()) Prose(part.trim('\n'))
        }
    }
}

/** Prose with `#` headings drawn as headings (MarkdownText leaves the hashes in). */
@Composable
private fun Prose(text: String) {
    val heading = Regex("^#{1,4} +(.*)$")
    val chunks = mutableListOf<Pair<Boolean, String>>()
    text.lines().forEach { line ->
        val h = heading.find(line.trim())
        if (h != null) chunks += true to h.groupValues[1].replace("**", "")
        else if (chunks.isNotEmpty() && !chunks.last().first) chunks[chunks.lastIndex] = false to chunks.last().second + "\n" + line
        else chunks += false to line
    }
    chunks.forEachIndexed { i, (isHeading, s) ->
        if (isHeading) Text(s, color = K.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = if (i == 0) 0.dp else 6.dp))
        else if (s.isNotBlank()) MarkdownText(s.trim('\n'))
    }
}

@Composable
private fun CodeBlock(lang: String, code: String) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember(code) { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { kotlinx.coroutines.delay(1500); copied = false } }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(K.panel2)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(lang.ifBlank { "code" }, style = K.monoSmall, color = K.faint, modifier = Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).clickable { clipboard.setText(androidx.compose.ui.text.AnnotatedString(code)); copied = true }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy, null, tint = K.dim, modifier = Modifier.size(13.dp))
                Text(if (copied) "Copied" else "Copy", color = K.dim, fontSize = 11.sp, modifier = Modifier.padding(start = 4.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(K.line.copy(alpha = 0.6f)))
        Text(
            code, fontFamily = K.mono, fontSize = 12.sp, lineHeight = 17.sp, color = K.text, softWrap = false,
            modifier = Modifier.heightIn(max = 320.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())
                .horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

/**
 * What the model is writing now (decision #60): the reply as it streams, or a line saying what it is
 * doing (thinking, or writing a tool call and how big it is) so a long plugin never looks stuck.
 */
@Composable
private fun LiveRow(l: com.hejitech.kiln.core.acp.LiveReply) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (l.text.isNotBlank()) Box(Modifier.padding(end = 8.dp)) { AgentMarkdown(l.text) }
        when {
            // A tool call being written: the same row a finished call gets, still running.
            l.tool.isNotBlank() -> Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(K.panel).border(1.dp, K.ember.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolStatus("in_progress")
                Spacer(Modifier.width(10.dp))
                Text(prettyTool(l.tool), color = K.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                Spacer(Modifier.width(8.dp))
                Text(l.toolTarget.substringAfterLast('/').ifBlank { "writing…" }, style = K.monoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(size(l.toolChars), style = K.monoSmall, color = K.ember, maxLines = 1)
            }
            l.text.isBlank() && l.reasoningChars > 0 -> Row(verticalAlignment = Alignment.CenterVertically) {
                ToolStatus("in_progress")
                Spacer(Modifier.width(10.dp))
                Text("Thinking · ${size(l.reasoningChars)}", color = K.dim, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(8.dp))
                Text(
                    l.reasoningTail.replace('\n', ' ').trim().takeLast(90), color = K.faint, fontStyle = FontStyle.Italic, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 840 → "840 chars", 12_400 → "12.4 KB" (characters, close enough to bytes for code). */
private fun size(chars: Int) = if (chars < 1000) "$chars chars" else "%.1f KB".format(chars / 1000f)

@Composable
private fun Thought(text: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { open = !open }.padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("∴", color = K.faint, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(26.dp).padding(start = 4.dp))
            Text("Thought", color = K.dim, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(8.dp))
            Text(
                if (open) "" else remember(text) { com.hejitech.kiln.core.timeline.ThoughtGist.of(text) },
                color = K.faint, fontStyle = FontStyle.Italic, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Chevron(open)
        }
        OrigamiUnfoldSection(visible = open) {
            Text(
                text.trim(), color = K.dim, fontSize = 13.sp, lineHeight = 19.sp, fontStyle = FontStyle.Italic,
                modifier = Modifier.padding(start = 26.dp, top = 4.dp, end = 8.dp, bottom = 4.dp),
            )
        }
    }
}

/** Smoothly rotating chevron for pleated Origami disclosures. */
@Composable
private fun Chevron(open: Boolean) {
    val deg by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = origamiSpatialSpring(),
        label = "ori-chevron",
    )
    Icon(
        Icons.Outlined.KeyboardArrowDown, if (open) "Hide details" else "Show details", tint = if (open) K.text else K.faint,
        modifier = Modifier.size(18.dp).rotate(deg),
    )
}

/** A tool call's state: a check, a cross, or a pulsing dot while it runs. */
@Composable
private fun ToolStatus(status: String) {
    when (status) {
        "completed" -> Icon(Icons.Outlined.Check, "Done", tint = K.ok, modifier = Modifier.size(16.dp))
        "failed" -> Icon(Icons.Outlined.Close, "Failed", tint = K.bad, modifier = Modifier.size(16.dp))
        else -> Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "tool")
            val a by pulse.animateFloat(
                0.3f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(650), androidx.compose.animation.core.RepeatMode.Reverse), label = "a",
            )
            Box(Modifier.size(8.dp).alpha(a).clip(androidx.compose.foundation.shape.CircleShape).background(K.ember))
        }
    }
}

/**
 * One tool call: its state, the tool, the gist of its input, on one line; tap for the input and
 * output. A failure shows its first line under it without opening.
 */
@Composable
private fun ToolRow(t: Item.Tool, said: String? = null) {
    var open by rememberSaveable(t.key) { mutableStateOf(false) }
    val failed = t.status == "failed"
    val edge = when { failed -> K.bad.copy(alpha = 0.35f); t.status != "completed" -> K.ember.copy(alpha = 0.35f); else -> K.line }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(K.panel).border(1.dp, edge, RoundedCornerShape(10.dp))
            .clickable(enabled = t.input != null || t.output != null) { open = !open }.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ToolStatus(t.status)
            Spacer(Modifier.width(10.dp))
            // In words where Origami knows the tool (#123): "Read device status", not "phone device status".
            Text(said ?: prettyTool(t.title), color = K.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = if (said != null) Modifier.weight(1f) else Modifier)
            if (said == null) {
                Spacer(Modifier.width(8.dp))
                Text(gist(t.input), style = K.monoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            if (t.input != null || t.output != null) Chevron(open)
        }
        if (!open && failed && t.output != null) {
            Text(
                t.output.orEmpty().lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim().take(200), color = K.bad, fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 26.dp, top = 3.dp, end = 4.dp),
            )
        }
        OrigamiUnfoldSection(visible = open) {
            Column {
                t.input?.let { Detail("Input", it) }
                t.output?.let { Detail(if (failed) "Error" else "Output", it, error = failed) }
            }
        }
    }
}

/** A tool call's input or output: a labelled, height-capped block that scrolls inside the row. */
@Composable
private fun Detail(label: String, text: String, error: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(start = 26.dp, top = 8.dp, end = 4.dp)) {
        Text(label.uppercase(), color = K.faint, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp)
        Text(
            text.take(4000).trimEnd() + if (text.length > 4000) "\n… ${size(text.length - 4000)} more" else "",
            color = if (error) K.bad else K.text, fontFamily = K.mono, fontSize = 11.sp, lineHeight = 15.sp,
            modifier = Modifier.padding(top = 4.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(K.panel2)
                .heightIn(max = 240.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

/** `mcp__kiln__phone_location_get` → `phone location get`; dsh's own tools keep their names. */
fun prettyTool(title: String): String {
    val t = title.substringAfterLast("__")
    TOOL_NAMES[t]?.let { return it }
    return t.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/** Origami's own tools that aren't phone actions, in words (#123). */
private val TOOL_NAMES = mapOf(
    "plugin_install" to "Install plugin", "plugin_open" to "Open plugin", "plugin_list" to "List plugins",
    "plugin_rollback" to "Go back a version", "plugin_remove" to "Remove plugin", "plugin_reset" to "Reset plugin",
    "present" to "Show", "terminal_run" to "Run in terminal", "terminal_copy_in" to "Copy into terminal",
    "terminal_copy_out" to "Copy from terminal", "terminal_reset" to "Reset terminal",
    "call_transcript" to "Listen to the call", "call_stop" to "Stop listening", "call_say" to "Say on the call",
    "call_keys" to "Press keys", "call_hang_up" to "Hang up", "call_continue" to "Keep the call going",
    "lock_compose" to "Arrange the lock screen", "hand_off" to "Hand off to the main model",
)

fun gist(input: String?): String = com.hejitech.kiln.core.timeline.ToolGist.of(input)

@Composable
private fun SurfaceCard(kiln: Kiln, s: Item.Surface, onOpenPlugin: (String) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(K.panel).border(1.dp, K.line, shape)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(s.title, color = K.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (s.pluginId != null) Row(
                Modifier.clip(RoundedCornerShape(10.dp)).background(K.emberDim).clickable { s.pluginId?.let(onOpenPlugin) }.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Open", color = K.ember, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, tint = K.ember, modifier = Modifier.padding(start = 4.dp).size(13.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(K.line))
        SurfaceView(kiln, s.url + (if ('?' in s.url) "&" else "?") + "surface=inline", Modifier.fillMaxWidth().height(if (s.pluginId != null) 300.dp else 380.dp))
    }
}

/** The on-phone model's part in the status line: what it says, and whether that's a problem. */
private fun phoneLabel(p: PhoneModelStatus, model: String?, dl: com.hejitech.kiln.runtime.ModelDownloadState = com.hejitech.kiln.runtime.ModelDownloadState.Idle): Pair<String, Boolean>? = when (p) {
    // First use on the image (#150): the model on its way.
    PhoneModelStatus.Missing -> (dl as? com.hejitech.kiln.runtime.ModelDownloadState.Downloading)?.let { "downloading on-phone model ${it.percent}%" to false }
    // The picker already says "On-phone" when it's the main model (#123).
    PhoneModelStatus.Ready -> if (model?.contains("on this phone") == true) null else "⚡ quick actions on-device" to false
    PhoneModelStatus.Starting, PhoneModelStatus.Warming -> "on-phone model loading…" to false
    is PhoneModelStatus.Failed -> "on-phone model failed" to true
    else -> null
}

/**
 * Under the conversation, quiet: the agent's state, how full the context is (a thin bar and the
 * numbers), and on the right what the on-phone model is doing.
 */
@Composable
private fun StatusLine(status: RuntimeStatus, used: Int, size: Int, phone: Pair<String, Boolean>?) {
    Row(Modifier.fillMaxWidth().padding(start = Pad + 4.dp, end = Pad + 4.dp, top = 6.dp, bottom = 0.dp).heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusDot(status)
        Spacer(Modifier.width(7.dp))
        Text(statusText(status), color = K.dim, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        if (size > 0) {
            val f = (used.toFloat() / size).coerceIn(0f, 1f)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.size(width = 36.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(K.line)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(if (f > 0.85f) K.warn else K.dim))
            }
            Spacer(Modifier.width(6.dp))
            Text("${"%.1f".format(used / 1000f)}k / ${size / 1000}k", color = K.faint, fontFamily = K.mono, fontSize = 11.sp, maxLines = 1)
        }
        Spacer(Modifier.weight(1f))
        phone?.let { (label, bad) ->
            Text(label, color = if (bad) K.bad else K.faint, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp))
        }
    }
}

@Composable
private fun Composer(kiln: Kiln, busy: Boolean, enabled: Boolean, onSend: (String, List<com.hejitech.kiln.runtime.Attachment>) -> Unit, onStop: () -> Unit, onSettings: () -> Unit) {
    // The text box doubles as the recorder (decision #27): the mic turns it into ✕ · wave · ✓ with
    // the words typing themselves in; ✓ leaves them here to fix or send.
    val voice = rememberVoiceDraft(kiln, "conversation")
    val rec = voice.recording
    // "Hey Ori" and the assist gesture (decision #44): a pause ends the request and it sends itself.
    val canSend by androidx.compose.runtime.rememberUpdatedState(enabled)
    val send by androidx.compose.runtime.rememberUpdatedState(onSend)
    LaunchedEffect(voice) {
        kiln.dictation.ended.collect { owner ->
            if (owner == voice.owner && voice.listening) voice.done { text ->
                // The agent may still be starting (a wake right after Origami starts): it goes once it's up.
                if (text.isBlank()) return@done
                if (canSend) send(text, emptyList()) else kiln.runtime.whenReady { kiln.runtime.prompt(text) }
                voice.clear()
            }
        }
    }
    val box = Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 10.dp).clip(RoundedCornerShape(18.dp)).background(K.panel)
    // What goes with the next message (decision #48): photos (as images when the main model sees
    // them, else as files), files copied into the workspace, links.
    val seesImages by kiln.runtime.seesImages.collectAsState()
    val attached = remember { androidx.compose.runtime.mutableStateListOf<com.hejitech.kiln.runtime.Attachment>() }
    val photoCount = attached.count { it is com.hejitech.kiln.runtime.Attachment.Photo }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var sheet by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf(false) }
    val workspace = kiln.runtime.workspace
    /** A photo the person picked or took: an image for a model that sees, a file for one that doesn't. */
    fun addPhotos(uris: List<android.net.Uri>, delete: java.io.File? = null) = scope.launch {
        val ready = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            uris.mapNotNull { com.hejitech.kiln.runtime.Photos.prepare(context, it) }.map { f ->
                if (seesImages) com.hejitech.kiln.runtime.Attachment.Photo(f) else com.hejitech.kiln.runtime.Attachments.fromPhoto(f, workspace)
            }.also { delete?.delete() }
        }
        val room = if (seesImages) 4 - photoCount else 10
        attached.addAll(ready.take(room.coerceAtLeast(0)))
    }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(4),
    ) { uris -> addPhotos(uris) }
    val files = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        scope.launch {
            val docs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { uris.take(10).mapNotNull { com.hejitech.kiln.runtime.Attachments.import(context, it, workspace) } }
            attached.addAll(docs)
            if (docs.size < uris.size.coerceAtMost(10)) kiln.runtime.notice("Some files couldn't be attached (at most ${com.hejitech.kiln.runtime.Attachments.MAX_BYTES / 1048576} MB each).")
        }
    }
    // The assistant was invoked over another app (decision #98): what was on screen goes with the next message.
    LaunchedEffect(Unit) {
        kiln.assistHandoff.collect { h ->
            if (h == null) return@collect
            kiln.assistHandoff.value = null
            h.text?.let { t ->
                val f = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    java.io.File(com.hejitech.kiln.runtime.Attachments.dir(workspace), "screen-${System.currentTimeMillis()}.txt").apply {
                        writeText((h.app?.let { "On screen in $it when the person asked:\n\n" } ?: "On screen when the person asked:\n\n") + t)
                    }
                }
                attached.add(com.hejitech.kiln.runtime.Attachment.Doc(f, "attachments/${f.name}", "Screen${h.app?.let { " · $it" } ?: ""}", "text/plain", f.length()))
            }
            h.screenshot?.let { addPhotos(listOf(android.net.Uri.fromFile(it)), delete = it) }
        }
    }
    val asked by AttachRequest.open.collectAsState()
    val active = LocalSheetActive.current
    LaunchedEffect(asked, enabled, active) { if (asked && enabled && active) { AttachRequest.open.value = false; sheet = true } }
    if (sheet) AttachSheet(
        kiln, onDismiss = { sheet = false },
        onCamera = { sheet = false; scope.launch { if (kiln.permissions.ensure(android.Manifest.permission.CAMERA)) camera = true } },
        onPhotos = { sheet = false; pick.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onFiles = { sheet = false; files.launch(arrayOf("*/*")) },
        onLink = { sheet = false; link = true },
        onRecent = { uri -> sheet = false; addPhotos(listOf(uri)) },
    )
    if (camera) CameraCapture(java.io.File(context.cacheDir, "camera"), onShot = { f -> camera = false; addPhotos(listOf(android.net.Uri.fromFile(f)), delete = f) }, onClose = { camera = false })
    if (link) LinkDialog(onDismiss = { link = false }, onAdd = { url -> link = false; attached.add(com.hejitech.kiln.runtime.Attachment.Link(url)) })
    if (rec != null || voice.finishing) {
        Column(
            box.border(1.dp, K.ember.copy(alpha = 0.45f), RoundedCornerShape(18.dp)).padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiveText(if (voice.finishing || rec == null) voice.value.text else joinDraft(voice.value.text, rec.text), "Listening…", 15.sp)
            RecordingRow(rec, voice.finishing, onCancel = voice::cancel, onDone = voice::done, stage = voice.stage)
        }
        return
    }
    Column(box.border(1.dp, K.line, RoundedCornerShape(18.dp))) {
    if (attached.isNotEmpty()) Row(
        Modifier.padding(start = 12.dp, top = 10.dp, end = 12.dp).horizontalScroll(androidx.compose.foundation.rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        attached.toList().forEach { a -> AttachmentChip(a, onRemove = { attached.remove(a) }) { PhotoThumb(it, 64.dp) } }
    }
    // Slash commands (decision #36): typing "/" lists the conversation's commands; a tap fills one in.
    val commands by kiln.runtime.commands.collectAsState()
    val typed = voice.value.text
    if (enabled && typed.startsWith("/") && !typed.contains(' ') && !typed.contains('\n')) {
        val matches = commands.filter { it.name.startsWith(typed.drop(1)) }
        if (matches.isNotEmpty()) Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp).heightIn(max = 220.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            matches.forEach { c ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                        val line = "/${c.name} "
                        voice.value = androidx.compose.ui.text.input.TextFieldValue(line, androidx.compose.ui.text.TextRange(line.length))
                    }.padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("/${c.name}", color = K.ember, fontFamily = K.mono, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    c.hint?.let { Text(" $it", style = K.monoSmall, maxLines = 1) }
                    Spacer(Modifier.width(10.dp))
                    Text(c.description, color = K.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
        }
    }
    // Like the Claude app: the words on top, then "+" on the left and the mic and send on the right.
    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 4.dp)) {
        if (voice.value.text.isEmpty()) Text(if (enabled) "Ask, or describe something to build…" else "The agent isn't running", color = K.faint, fontSize = 15.sp)
        BasicTextField(
            value = voice.value, onValueChange = { voice.value = it }, enabled = enabled,
            textStyle = TextStyle(color = K.text, fontSize = 15.sp), cursorBrush = SolidColor(K.ember),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().heightIn(max = 140.dp),
        )
    }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(36.dp).clip(androidx.compose.foundation.shape.CircleShape).border(1.dp, K.line, androidx.compose.foundation.shape.CircleShape)
                .clickable(enabled = enabled && !busy) { sheet = true }.testTag("attach"),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Add, "Attach", tint = if (enabled && !busy) K.text else K.faint, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.weight(1f))
        PermissionButton(kiln, enabled = enabled, onSettings = onSettings)
        ModelButton(kiln, enabled = enabled && !busy, onSettings = onSettings, modifier = Modifier.padding(end = 2.dp))
        if (!busy && enabled) {
            Box(
                Modifier.padding(end = 6.dp).size(36.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = voice::start),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Mic, "Speak", tint = K.dim, modifier = Modifier.size(20.dp)) }
        }
        val canSend = enabled && !busy && (voice.value.text.isNotBlank() || attached.isNotEmpty())
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(if (busy || canSend) K.ember else K.panel2)
                .clickable(enabled = busy || canSend) { if (busy) onStop() else { onSend(voice.value.text.trim(), attached.toList()); voice.clear(); attached.clear() } }
                .testTag("send"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (busy) Icons.Filled.Stop else Icons.Outlined.ArrowUpward, if (busy) "Stop" else "Send",
                tint = if (busy || canSend) K.onEmber else K.faint, modifier = Modifier.size(if (busy) 18.dp else 20.dp),
            )
        }
    }
    }
}

/** A photo from Kiln's storage, decoded small and cropped square. */
@Composable
private fun PhotoThumb(file: java.io.File, size: androidx.compose.ui.unit.Dp) {
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
    val bmp by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, file, px) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(file.path, o)
                var s = 1; while (minOf(o.outWidth, o.outHeight) / (s * 2) >= px) s *= 2
                android.graphics.BitmapFactory.decodeFile(file.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(K.panel2)) {
        bmp?.let { androidx.compose.foundation.Image(it, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize()) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Welcome(status: RuntimeStatus, onPick: (String) -> Unit) {
    val examples = listOf(
        "🍵" to "Build me a tea timer with a 4 minute preset",
        "🔋" to "How's my battery?",
        "🛒" to "Make a grocery list I can check off",
        "🔦" to "Turn on the flashlight",
    )
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Two columns of examples where there's room (the tablet), one on a phone.
        val two = maxWidth >= 560.dp
        Column(
            Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = Pad + 8.dp, vertical = 24.dp)) {
            Text("There are no apps.", color = K.text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Text("Ask for anything. What you'll want again, Origami builds.", color = K.dim, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(24.dp))
            if (status is RuntimeStatus.Installing || status == RuntimeStatus.Starting) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(status)
                    Spacer(Modifier.width(8.dp))
                    Text(statusText(status), style = K.monoSmall)
                }
            } else {
                Text("TRY", color = K.faint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
                examples.chunked(if (two) 2 else 1).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (icon, s) ->
                            Row(
                                Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).background(K.panel)
                                    .border(1.dp, K.line, RoundedCornerShape(14.dp)).clickable { onPick(s) }.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(icon, fontSize = 16.sp)
                                Spacer(Modifier.width(10.dp))
                                Text(s, color = K.text, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
                            }
                        }
                        if (row.size < (if (two) 2 else 1)) Spacer(Modifier.weight(1f))
                    }
                }
            }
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

/** The speaker under a finished reply (decision #52); shown only where the phone has a speech engine. */
@Composable
private fun ReadAloudButton(kiln: Kiln, key: String, text: String) {
    val available by kiln.readAloud.available.collectAsState()
    val reading by kiln.readAloud.reading.collectAsState()
    if (!available) return
    val on = reading == key
    Row(
        Modifier.padding(top = 2.dp).clip(RoundedCornerShape(8.dp)).clickable { kiln.readAloud.toggle(key, text) }
            .padding(horizontal = 4.dp, vertical = 4.dp).testTag("read-aloud"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (on) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.VolumeUp,
            if (on) "Stop reading" else "Read aloud", tint = if (on) K.ember else K.faint, modifier = Modifier.size(17.dp),
        )
        if (on) Text("Reading…", color = K.ember, fontSize = 12.sp, modifier = Modifier.padding(start = 5.dp))
    }
}
