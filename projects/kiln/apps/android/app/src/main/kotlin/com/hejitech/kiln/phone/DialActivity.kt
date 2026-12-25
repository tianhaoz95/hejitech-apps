package com.hejitech.kiln.phone

import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.ui.K
import com.hejitech.kiln.ui.KilnTheme
import com.hejitech.kiln.ui.ThemeMode

/**
 * The dial pad (decision #98): what Android opens for any app's "call this number" (tel: links,
 * ACTION_DIAL) while Origami is the default phone app. Most calls start from the agent ("call mom"),
 * so this is just the keypad and the call button.
 */
class DialActivity : ComponentActivity() {
    private val number = mutableStateOf("")
    private val askCall = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) place() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        number.value = intent.data?.schemeSpecificPart.orEmpty()
        val kiln = Kiln.get(this)
        setContent {
            val mode by kiln.settings.theme.collectAsState()
            KilnTheme(ThemeMode.entries.firstOrNull { it.name == mode } ?: ThemeMode.System) {
                com.hejitech.kiln.ui.ClearSystemBars(this@DialActivity)
                Column(Modifier.fillMaxSize().background(K.bg).safeDrawingPadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    // Back and a title like Origami's other screens (#117).
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.offset(x = (-14).dp).size(44.dp).clip(CircleShape).clickable(onClickLabel = "Back") { finish() }, contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = K.text, modifier = Modifier.size(22.dp))
                        }
                        Text("Phone", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.offset(x = (-10).dp))
                    }
                    // The last calls fill the space above the keypad while nothing is typed (#138).
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (number.value.isEmpty()) Recents { number.value = it }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (number.value.isEmpty()) Text("Enter a number", color = K.faint, fontSize = 22.sp, modifier = Modifier.padding(vertical = 8.dp))
                        else Text(com.hejitech.kiln.messages.Sms.pretty(this@DialActivity, number.value), color = K.text, fontSize = 34.sp, fontWeight = FontWeight.Light, maxLines = 1)
                        if (number.value.isNotEmpty()) Box(Modifier.padding(start = 10.dp).size(40.dp).clip(CircleShape).clickable { number.value = number.value.dropLast(1) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Outlined.Backspace, "Delete", tint = K.dim)
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Keypad { number.value += it }
                    Spacer(Modifier.height(24.dp))
                    Box(Modifier.size(72.dp).clip(CircleShape).background(K.ok).clickable(enabled = number.value.isNotBlank()) { call() }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Call, "Call", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.height(36.dp))
                }
            }
        }
    }

    private fun call() {
        if (checkSelfPermission(android.Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) place()
        else askCall.launch(android.Manifest.permission.CALL_PHONE)
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun place() {
        runCatching { getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", number.value, null), null) }
        finish()
    }
}

private data class RecentCall(val number: String, val name: String?, val at: Long, val type: Int)

/** The last calls, newest first, one row per number: who, when, and whether it was missed. */
@androidx.compose.runtime.Composable
private fun Recents(onPick: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val calls by androidx.compose.runtime.produceState(emptyList<RecentCall>()) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (ctx.checkSelfPermission(android.Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return@withContext emptyList()
            runCatching {
                ctx.contentResolver.query(
                    android.provider.CallLog.Calls.CONTENT_URI,
                    arrayOf(android.provider.CallLog.Calls.NUMBER, android.provider.CallLog.Calls.CACHED_NAME, android.provider.CallLog.Calls.DATE, android.provider.CallLog.Calls.TYPE),
                    null, null, android.provider.CallLog.Calls.DATE + " DESC",
                )?.use { c ->
                    val out = LinkedHashMap<String, RecentCall>()
                    while (c.moveToNext() && out.size < 8) {
                        val n = c.getString(0).orEmpty(); if (n.isBlank()) continue
                        out.getOrPut(n.filter { it.isDigit() || it == '+' }) { RecentCall(n, c.getString(1)?.takeIf { it.isNotBlank() } ?: com.hejitech.kiln.messages.Sms.name(ctx, n), c.getLong(2), c.getInt(3)) }
                    }
                    out.values.toList()
                }.orEmpty()
            }.getOrDefault(emptyList())
        }
    }
    if (calls.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).verticalScroll(rememberScrollState())) {
        Text("Recent", color = K.dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp))
        calls.forEach { r ->
            val missed = r.type == android.provider.CallLog.Calls.MISSED_TYPE || r.type == android.provider.CallLog.Calls.REJECTED_TYPE
            val dir = when (r.type) { android.provider.CallLog.Calls.OUTGOING_TYPE -> "Outgoing"; android.provider.CallLog.Calls.INCOMING_TYPE -> "Incoming"; else -> if (missed) "Missed" else "Call" }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(r.number) }.padding(vertical = 9.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.name ?: com.hejitech.kiln.messages.Sms.pretty(ctx, r.number), color = if (missed) K.bad else K.text, fontSize = 16.sp, maxLines = 1)
                    Text(dir + " · " + android.text.format.DateUtils.getRelativeTimeSpanString(r.at, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS), color = K.faint, fontSize = 12.sp)
                }
                Icon(Icons.Outlined.Call, null, tint = K.dim, modifier = Modifier.size(18.dp))
            }
        }
    }
}
