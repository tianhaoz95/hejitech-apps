package com.hejitech.kiln.ui

import androidx.compose.material.icons.automirrored.outlined.VolumeUp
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
    LaunchedEffect(Unit) { kiln.readAloud.prepare() }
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
                    state = list, modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val lastKey = timeline.items.lastOrNull()?.key
                    val working = status == RuntimeStatus.Working
                    items(timeline.items, key = { it.key }) { item -> TimelineItem(kiln, item, onOpenPlugin, done = !(working && item.key == lastKey)) }
                    if (showLive) item(key = "live") { live?.let { LiveRow(it) } }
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
            onSend = { text, attached ->
                kiln.runtime.prompt(text, attached.filterIsInstance<com.hejitech.kiln.runtime.Attachment.Photo>().map { it.file }, attached)
            },
            onStop = { kiln.runtime.cancel() },
            onSettings = onSettings,
        )
    }
}

@Composable
private fun TimelineItem(kiln: Kiln, item: Item, onOpenPlugin: (String) -> Unit, done: Boolean = true) {
    when (item) {
        is Item.User -> Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text("›", color = K.ember, fontFamily = K.mono, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.width(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (item.images.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item.images.forEach { PhotoThumb(java.io.File(it), 96.dp) }
                }
                if (item.text.isNotEmpty()) Text(item.text, color = K.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                item.attachments.forEach {
                    Text(it, color = K.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(K.panel2).padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
        }
        is Item.Agent -> Column {
            MarkdownText(item.text)
            if (done && item.text.isNotBlank()) ReadAloudButton(kiln, item.key, item.text)
        }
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

/**
 * What the model is writing now (decision #60): the reply as it streams, or a line saying what it is
 * doing (thinking, or writing a tool call and how big it is) so a long plugin never looks stuck.
 */
@Composable
private fun LiveRow(l: com.hejitech.kiln.core.acp.LiveReply) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (l.text.isNotBlank()) MarkdownText(l.text)
        val line = when {
            l.tool.isNotBlank() -> "✎ ${prettyTool(l.tool)} ${l.toolTarget.substringAfterLast('/').ifBlank { "…" }} · ${size(l.toolChars)}"
            l.text.isBlank() && l.reasoningChars > 0 -> "∴ thinking · ${size(l.reasoningChars)}  " +
                l.reasoningTail.replace('\n', ' ').trim().takeLast(90)
            else -> null
        }
        if (line != null) Text(
            line, color = if (l.tool.isNotBlank()) K.ember else K.faint, fontFamily = if (l.tool.isNotBlank()) K.mono else null,
            fontStyle = if (l.tool.isNotBlank()) FontStyle.Normal else FontStyle.Italic, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 840 → "840 chars", 12_400 → "12.4 KB" (characters, close enough to bytes for code). */
private fun size(chars: Int) = if (chars < 1000) "$chars chars" else "%.1f KB".format(chars / 1000f)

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
        SurfaceView(kiln, s.url + (if ('?' in s.url) "&" else "?") + "surface=inline", Modifier.fillMaxWidth().height(if (s.pluginId != null) 300.dp else 380.dp))
    }
}

private fun phoneLabel(p: PhoneModelStatus, model: String?) = when (p) {
    PhoneModelStatus.Ready -> if (model?.contains("on this phone") == true) " · on-phone model" else " · ⚡ on-phone"
    PhoneModelStatus.Starting, PhoneModelStatus.Warming -> " · on-phone model loading"
    is PhoneModelStatus.Failed -> " · on-phone model failed"
    else -> ""
}

@Composable
private fun StatusLine(status: RuntimeStatus, used: Int, size: Int, phone: String, chips: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusDot(status)
        Spacer(Modifier.width(6.dp))
        Text(
            statusText(status) + (if (size > 0) " · ${"%.1f".format(used / 1000f)}k/${size / 1000}k" else "") + phone,
            style = K.monoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        chips()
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
    val box = Modifier.fillMaxWidth().padding(10.dp).clip(RoundedCornerShape(16.dp)).background(K.panel)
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
    val asked by AttachRequest.open.collectAsState()
    LaunchedEffect(asked, enabled) { if (asked && enabled) { AttachRequest.open.value = false; sheet = true } }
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
            box.border(1.dp, K.ember.copy(alpha = 0.45f), RoundedCornerShape(16.dp)).padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiveText(if (voice.finishing || rec == null) voice.value.text else joinDraft(voice.value.text, rec.text), "Listening…", 15.sp)
            RecordingRow(rec, voice.finishing, onCancel = voice::cancel, onDone = voice::done, stage = voice.stage)
        }
        return
    }
    Column(box.border(1.dp, K.line, RoundedCornerShape(16.dp))) {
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
        ModelButton(kiln, enabled = enabled && !busy, onSettings = onSettings, modifier = Modifier.padding(end = 2.dp))
        if (!busy && enabled) {
            Box(
                Modifier.padding(end = 6.dp).size(36.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = voice::start),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Mic, "Speak", tint = K.dim, modifier = Modifier.size(20.dp)) }
        }
        val canSend = enabled && !busy && (voice.value.text.isNotBlank() || attached.isNotEmpty())
        Text(
            if (busy) "■" else "↑",
            color = if (busy || canSend) K.onEmber else K.faint, fontWeight = FontWeight.Bold, fontSize = 16.sp,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (busy || canSend) K.ember else K.panel2)
                .clickable(enabled = busy || canSend) { if (busy) onStop() else { onSend(voice.value.text.trim(), attached.toList()); voice.clear(); attached.clear() } }
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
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
