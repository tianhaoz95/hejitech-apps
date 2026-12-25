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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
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
import kotlinx.coroutines.withContext
import java.text.DateFormat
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
private fun Header(title: String, sub: String? = null, onBack: (() -> Unit)?) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(CircleShape).clickable { onBack?.invoke() ?: (ctx as? ComponentActivity)?.finish() }, contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = K.text, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.padding(start = 8.dp)) {
            Text(title, color = K.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.let { Text(it, color = K.dim, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun Threads(allowed: Boolean, isDefault: Boolean, onMakeDefault: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val changes by Sms.changes.collectAsState()
    val threads by produceState(emptyList<Thread>(), allowed, changes) {
        value = if (allowed) withContext(Dispatchers.IO) { runCatching { Sms.threads(ctx) }.getOrDefault(emptyList()) } else emptyList()
    }
    Column(Modifier.fillMaxSize()) {
        Header("Messages", onBack = null)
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
        else if (threads.isEmpty()) Text("No texts yet.", color = K.dim, modifier = Modifier.padding(20.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            items(threads, key = { it.id }) { t ->
                Row(Modifier.fillMaxWidth().clickable { onOpen(t.address) }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(K.panel), contentAlignment = Alignment.Center) {
                        Text((t.name ?: t.address).take(1).uppercase(), color = K.ember, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(t.name ?: t.address, color = K.text, fontSize = 16.sp, fontWeight = if (t.unread > 0) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text((if (t.last.mine) "You: " else "") + t.last.body, color = if (t.unread > 0) K.text else K.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    val texts by produceState(emptyList<Text>(), address, changes) {
        value = withContext(Dispatchers.IO) { runCatching { Sms.thread(ctx, address) }.getOrDefault(emptyList()) }
    }
    LaunchedEffect(address, texts.size) { withContext(Dispatchers.IO) { runCatching { Sms.markRead(ctx, address) } } }
    val list = rememberLazyListState()
    LaunchedEffect(texts.size) { if (texts.isNotEmpty()) list.scrollToItem(texts.size - 1) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        Header(name ?: address, if (name != null) address else null, onBack)
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(texts, key = { it.id }) { t ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (t.mine) Arrangement.End else Arrangement.Start) {
                    Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(18.dp)).background(if (t.mine) K.ember else K.panel).padding(horizontal = 14.dp, vertical = 9.dp)) {
                        Text(t.body, color = if (t.mine) K.bg else K.text, fontSize = 15.sp)
                        Text(short(t.at), color = (if (t.mine) K.bg else K.dim).copy(alpha = 0.7f), fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        error?.let { Text(it, color = K.bad, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 18.dp)) }
        Row(Modifier.fillMaxWidth().padding(10.dp).clip(RoundedCornerShape(24.dp)).background(K.panel).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (draft.isEmpty()) Text("Text message", color = K.faint, fontSize = 16.sp)
                BasicTextField(draft, onDraft, textStyle = TextStyle(color = K.text, fontSize = 16.sp), cursorBrush = SolidColor(K.ember), modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.size(6.dp))
            Box(Modifier.size(40.dp).clip(CircleShape).background(if (draft.isBlank()) K.panel else K.ember).clickable(enabled = draft.isNotBlank()) {
                error = runCatching { Sms.send(ctx, address, draft.trim()); onDraft(""); null }.getOrElse { "Couldn't send: ${it.message}" }
            }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.Send, "Send", tint = if (draft.isBlank()) K.faint else K.bg, modifier = Modifier.size(19.dp))
            }
        }
    }
}

private fun short(at: Long): String {
    val d = Date(at)
    val today = System.currentTimeMillis() - at < 20 * 3600_000L
    return if (today) DateFormat.getTimeInstance(DateFormat.SHORT).format(d) else DateFormat.getDateInstance(DateFormat.MEDIUM).format(d)
}
