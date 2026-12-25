package com.hejitech.kiln.messages

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.core.platform.Role
import com.hejitech.kiln.platform.PhonePowers
import com.hejitech.kiln.ui.K
import com.hejitech.kiln.ui.KilnTheme
import com.hejitech.kiln.ui.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import android.text.format.DateUtils
import java.util.Date

/**
 * Origami's messages (decision #98): the conversations in Android's SMS store and a box to write in.
 * A native screen, not a plugin: texts hold sign-in codes (a plugin would have to ask every time), and
 * texting must work even when a plugin is broken. Opened from a text's notification, any app's "send
 * a text" (sms: links), and Settings.
 */
class MessagesActivity : ComponentActivity() {
    private val address = mutableStateOf<String?>(null)
    private val draft = mutableStateOf("")
    private val allowed = mutableStateOf(false)
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { allowed.value = canRead() }
    private val role = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { allowed.value = canRead(); Kiln.get(this).powers.refresh() }

    private fun canRead() = checkSelfPermission(android.Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        take(intent)
        allowed.value = canRead()
        if (!allowed.value) ask.launch(arrayOf(android.Manifest.permission.READ_SMS, android.Manifest.permission.SEND_SMS, android.Manifest.permission.READ_CONTACTS))
        val kiln = Kiln.get(this)
        setContent {
            val mode by kiln.settings.theme.collectAsState()
            KilnTheme(ThemeMode.entries.firstOrNull { it.name == mode } ?: ThemeMode.System) {
                com.hejitech.kiln.ui.ClearSystemBars(this@MessagesActivity)
                Box(Modifier.fillMaxSize().background(K.bg).safeDrawingPadding().imePadding()) {
                    val a = address.value
                    if (a == null) Threads(allowed.value, isDefault = Sms.isDefault(this@MessagesActivity), onMakeDefault = {
                        PhonePowers.request(this@MessagesActivity, Role.SMS)?.let { role.launch(it) }
                    }) { address.value = it }
                    else Conversation(a, draft.value, { draft.value = it }) { address.value = null; draft.value = "" }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }

    /** sms:/smsto: links and notifications name the person; `sms_body` carries a draft. */
    private fun take(i: Intent) {
        val to = i.getStringExtra(Sms.EXTRA_ADDRESS) ?: i.data?.schemeSpecificPart?.substringBefore('?')?.takeIf { it.isNotBlank() }
        if (to != null) address.value = to
        (i.getStringExtra("sms_body") ?: i.getStringExtra(Intent.EXTRA_TEXT))?.let { draft.value = it }
    }
}

@Composable
private fun Header(title: String, sub: String? = null, onBack: (() -> Unit)?, action: (@Composable () -> Unit)? = null) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(CircleShape).clickable { onBack?.invoke() ?: (ctx as? ComponentActivity)?.finish() }, contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = K.text, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.padding(start = 8.dp)) {
            Text(title, color = K.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.let { Text(it, color = K.dim, fontSize = 13.sp) }
        }
        if (action != null) { Spacer(Modifier.weight(1f)); action() }
    }
}

/** Contacts whose name or number matches what's typed in the To field, for a new text. */
private fun contactsMatching(ctx: android.content.Context, q: String): List<Pair<String, String>> {
    if (q.isBlank() || ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return emptyList()
    val uri = android.net.Uri.withAppendedPath(android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, android.net.Uri.encode(q))
    return runCatching {
        ctx.contentResolver.query(uri, arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
            buildList { while (c.moveToNext() && size < 8) add(c.getString(0).orEmpty() to c.getString(1).orEmpty()) }
        }.orEmpty().distinctBy { it.second.filter(Char::isDigit) }
    }.getOrDefault(emptyList())
}

/** The To field of a new text: a contact by name, or any number typed out (#129). */
@Composable
private fun NewText(onOpen: (String) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    var to by remember { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val matches by produceState(emptyList<Pair<String, String>>(), to) {
        value = withContext(Dispatchers.IO) { contactsMatching(ctx, to.trim()) }
    }
    val number = to.filter { it.isDigit() || it == '+' }.takeIf { it.count(Char::isDigit) >= 3 && to.none(Char::isLetter) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(K.panel)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("To", color = K.dim, fontSize = 15.sp, modifier = Modifier.padding(end = 10.dp))
            Box(Modifier.weight(1f)) {
                if (to.isEmpty()) Text("Name or number", color = K.faint, fontSize = 16.sp)
                BasicTextField(to, { to = it }, singleLine = true, textStyle = TextStyle(color = K.text, fontSize = 16.sp), cursorBrush = SolidColor(K.ember),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { (number ?: matches.firstOrNull()?.second)?.let(onOpen) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus))
            }
            Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onCancel), contentAlignment = Alignment.Center) {
                Text("✕", color = K.dim, fontSize = 14.sp)
            }
        }
        val rows = matches.map { it.first to it.second } + listOfNotNull(number?.takeIf { n -> matches.none { it.second.filter(Char::isDigit) == n.filter(Char::isDigit) } }?.let { "Text ${Sms.pretty(ctx, it)}" to it })
        rows.forEach { (label, n) ->
            Row(Modifier.fillMaxWidth().clickable { onOpen(n) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, color = K.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!label.startsWith("Text ")) Text(Sms.pretty(ctx, n), color = K.dim, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun Threads(allowed: Boolean, isDefault: Boolean, onMakeDefault: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val changes by Sms.changes.collectAsState()
    val loaded by produceState<List<Thread>?>(null, allowed, changes) {
        value = if (allowed) withContext(Dispatchers.IO) { runCatching { Sms.threads(ctx) }.getOrDefault(emptyList()) } else emptyList()
    }
    val threads = loaded.orEmpty()
    var composing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Header("Messages", onBack = null, action = if (allowed && !composing) ({
            Row(Modifier.clip(RoundedCornerShape(20.dp)).background(K.panel).clickable { composing = true }.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(androidx.compose.material.icons.Icons.Outlined.Edit, null, tint = K.ember, modifier = Modifier.size(17.dp))
                Text("New", color = K.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
            }
        }) else null)
        if (composing) NewText(onOpen = { composing = false; onOpen(it) }, onCancel = { composing = false })
        if (!isDefault) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(K.panel).clickable(onClick = onMakeDefault).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Make Origami your messages app", color = K.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("To receive texts here and let Origami read them when you ask. Picture messages and chat (RCS) stay with your current app.", color = K.dim, fontSize = 13.sp)
                }
                Text("Turn on", color = K.ember, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp))
            }
        }
        if (!allowed) Text("Origami needs to read your texts to show them here.", color = K.dim, modifier = Modifier.padding(20.dp))
        else if (loaded?.isEmpty() == true) Text("No texts yet.", color = K.dim, modifier = Modifier.padding(20.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            items(threads, key = { it.id }) { t ->
                Row(Modifier.fillMaxWidth().clickable { onOpen(t.address) }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(K.panel), contentAlignment = Alignment.Center) {
                        // A name's first letter; a bare number gets a person, not its first digit (#117).
                        val letter = t.name?.firstOrNull { it.isLetter() }
                        if (letter != null) Text(letter.uppercase(), color = K.ember, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        else androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Outlined.Person, null, tint = K.ember, modifier = Modifier.size(22.dp))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(t.name ?: Sms.pretty(ctx, t.address), color = K.text, fontSize = 16.sp, fontWeight = if (t.unread > 0) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text((if (t.last.mine) "You: " else "") + t.last.preview(), color = if (t.unread > 0) K.text else K.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(short(t.last.at), color = K.faint, fontSize = 12.sp)
                        if (t.unread > 0) Box(Modifier.padding(top = 4.dp).size(20.dp).clip(CircleShape).background(K.ember), contentAlignment = Alignment.Center) {
                            Text("${t.unread}", color = K.bg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Conversation(address: String, draft: String, onDraft: (String) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler(onBack = onBack)
    val changes by Sms.changes.collectAsState()
    val name = remember(address) { Sms.name(ctx, address) }
    // null until read, so an empty note never flashes before a thread's texts arrive.
    val read by produceState<List<Text>?>(null, address, changes) {
        value = withContext(Dispatchers.IO) { runCatching { Sms.thread(ctx, address) }.getOrDefault(emptyList()) }
    }
    val texts = read.orEmpty()
    LaunchedEffect(address, texts.size) { withContext(Dispatchers.IO) { runCatching { Sms.markRead(ctx, address) } } }
    val list = rememberLazyListState()
    LaunchedEffect(texts.size) { if (texts.isNotEmpty()) list.scrollToItem(texts.size - 1) }
    var error by remember { mutableStateOf<String?>(null) }
    // Pictures to send with the text: a picture message (#103).
    val attached = remember(address) { androidx.compose.runtime.mutableStateListOf<android.net.Uri>() }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(5)) { attached.addAll(it.take(5 - attached.size)) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        Header(name ?: Sms.pretty(ctx, address), if (name != null) Sms.pretty(ctx, address) else null, onBack)
        // A thread with nothing in it yet says so, at the foot where the first text will appear (#137).
        if (read?.isEmpty() == true) Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.BottomCenter) {
            Text("No texts with ${name ?: Sms.pretty(ctx, address)} yet.", color = K.faint, fontSize = 14.sp)
        } else
        // Held at the foot like any chat, with a heading where the day changes (#137); bubbles then
        // carry only the time.
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp), state = list, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom)) {
            itemsIndexed(texts, key = { _, it -> it.key }) { i, t ->
                if (i == 0 || dayOf(texts[i - 1].at) != dayOf(t.at)) {
                    Text(dayHeading(ctx, t.at), color = K.faint, fontSize = 12.sp, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = if (i == 0) 4.dp else 14.dp, bottom = 4.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (t.mine) Arrangement.End else Arrangement.Start) {
                    Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(18.dp)).background(if (t.mine) K.ember else K.panel).padding(horizontal = 14.dp, vertical = 9.dp)) {
                        t.images.forEach { Picture(it, Modifier.padding(bottom = 6.dp)) }
                        if (t.body.isNotEmpty()) Text(t.body, color = if (t.mine) K.bg else K.text, fontSize = 15.sp)
                        val state = when { t.failed -> " · Not sent"; t.sending -> " · Sending…"; else -> "" }
                        Text(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(t.at)) + state, color = (if (t.mine) K.bg else K.dim).copy(alpha = 0.7f), fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        error?.let { Text(it, color = K.bad, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp)) }
        if (attached.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            attached.toList().forEach { u ->
                Box {
                    Picture(u, Modifier.size(64.dp), crop = true)
                    Box(Modifier.align(Alignment.TopEnd).padding(2.dp).size(20.dp).clip(CircleShape).background(K.bg.copy(alpha = 0.85f)).clickable { attached.remove(u) },
                        contentAlignment = Alignment.Center) { Text("✕", color = K.text, fontSize = 11.sp) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(10.dp).clip(RoundedCornerShape(24.dp)).background(K.panel).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(end = 8.dp).size(34.dp).clip(CircleShape).clickable(enabled = attached.size < 5) {
                pick.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
            }, contentAlignment = Alignment.Center) {
                Icon(androidx.compose.material.icons.Icons.Outlined.Image, "Add a picture", tint = K.dim, modifier = Modifier.size(21.dp))
            }
            Box(Modifier.weight(1f)) {
                if (draft.isEmpty()) Text("Text message", color = K.faint, fontSize = 16.sp)
                BasicTextField(draft, onDraft, textStyle = TextStyle(color = K.text, fontSize = 16.sp), cursorBrush = SolidColor(K.ember), modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.size(6.dp))
            val canSend = draft.isNotBlank() || attached.isNotEmpty()
            Box(Modifier.size(40.dp).clip(CircleShape).background(if (!canSend) K.panel else K.ember).clickable(enabled = canSend) {
                if (attached.isEmpty()) error = runCatching { Sms.send(ctx, address, draft.trim()); onDraft(""); null }.getOrElse { "Couldn't send: ${it.message}" }
                else {
                    val text = draft.trim(); val pics = attached.toList()
                    onDraft(""); attached.clear(); error = null
                    scope.launch(Dispatchers.IO) {
                        runCatching { Mms.send(ctx, address, text, pics) }.onFailure { error = "Couldn't send: ${it.message}" }
                    }
                }
            }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.Send, "Send", tint = if (!canSend) K.faint else K.bg, modifier = Modifier.size(19.dp))
            }
        }
    }
}

private fun dayOf(at: Long): Int = java.util.Calendar.getInstance().run { timeInMillis = at; get(java.util.Calendar.YEAR) * 1000 + get(java.util.Calendar.DAY_OF_YEAR) }

/** "Today", "Yesterday", else the weekday and date. */
private fun dayHeading(ctx: android.content.Context, at: Long): String {
    return when {
        DateUtils.isToday(at) -> "Today"
        DateUtils.isToday(at + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
        else -> DateUtils.formatDateTime(ctx, at, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or
            (if (System.currentTimeMillis() - at > 300L * DateUtils.DAY_IN_MILLIS) DateUtils.FORMAT_SHOW_YEAR else DateUtils.FORMAT_NO_YEAR))
    }
}

private fun short(at: Long): String {
    val d = Date(at)
    val today = System.currentTimeMillis() - at < 20 * 3600_000L
    return if (today) DateFormat.getTimeInstance(DateFormat.SHORT).format(d) else DateFormat.getDateInstance(DateFormat.MEDIUM).format(d)
}

/** A picture from a message or the picker, decoded small on a background thread. */
@Composable
private fun Picture(uri: android.net.Uri, modifier: Modifier = Modifier, crop: Boolean = false) {
    val ctx = LocalContext.current
    val bm by produceState<android.graphics.Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
                    val long = maxOf(info.size.width, info.size.height)
                    if (long > 900) d.setTargetSampleSize(long / 900)
                }
            }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(12.dp)
    bm?.let {
        androidx.compose.foundation.Image(it.asImageBitmap(), "Picture",
            contentScale = if (crop) androidx.compose.ui.layout.ContentScale.Crop else androidx.compose.ui.layout.ContentScale.Fit,
            // Wide pictures fill the bubble; tall ones stop at 360 dp.
            modifier = (if (crop) modifier else modifier.widthIn(max = 280.dp).heightIn(max = 360.dp)
                .aspectRatio(it.width.toFloat() / it.height, matchHeightConstraintsFirst = it.height > it.width)).clip(shape))
    } ?: Box(modifier.size(if (crop) 64.dp else 160.dp).clip(shape).background(K.panel2))
}

/** One line for the conversation list. */
private fun Text.preview() = body.ifBlank { if (images.size > 1) "📷 ${images.size} pictures" else if (images.isNotEmpty()) "📷 Picture" else "" }
