package com.hejitech.kiln.phone

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.telecom.Call
import android.telecom.CallAudioState
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.messages.Sms
import com.hejitech.kiln.ui.K
import com.hejitech.kiln.ui.KilnTheme
import com.hejitech.kiln.ui.ThemeMode
import kotlinx.coroutines.delay

/**
 * Origami's call screen (decision #98): incoming (answer / decline), then the call (mute, speaker,
 * keypad, hold, end). Shows over the lock screen and wakes it, like any phone app's.
 */
class InCallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true); setTurnScreenOn(true)
        enableEdgeToEdge()
        answerIfAsked(intent)
        val kiln = Kiln.get(this)
        setContent {
            val mode by kiln.settings.theme.collectAsState()
            KilnTheme(ThemeMode.entries.firstOrNull { it.name == mode } ?: ThemeMode.System) { com.hejitech.kiln.ui.ClearSystemBars(this@InCallActivity); CallScreen { finish() } }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); answerIfAsked(intent) }

    /** The notification's Answer opens this screen and answers here: Android won't let a receiver open it (#141). */
    private fun answerIfAsked(i: Intent?) {
        if (i?.action != OrigamiInCallService.ANSWER) return
        PhoneCalls.current()?.let { if (PhoneCalls.state(it) == android.telecom.Call.STATE_RINGING) PhoneCalls.answer(it) }
        i.action = null
    }

    companion object {
        fun intent(c: Context): Intent = Intent(c, InCallActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}

@Composable
private fun CallScreen(onDone: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    PhoneCalls.changes.collectAsState().value // recompose on every state change
    val audio by PhoneCalls.audio.collectAsState()
    val call = PhoneCalls.current()
    LaunchedEffect(call == null) { if (call == null) { delay(800); onDone() } }
    val number = call?.let { PhoneCalls.number(it) }.orEmpty()
    val name = remember(number) { Sms.name(ctx, number) }
    val state = call?.let { PhoneCalls.state(it) } ?: Call.STATE_DISCONNECTED
    var keypad by remember { mutableStateOf(false) }
    var keys by remember { mutableStateOf("") }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val since = call?.details?.connectTimeMillis ?: 0L
    val status = when (state) {
        Call.STATE_RINGING -> "Incoming call"
        Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_NEW -> "Calling…"
        Call.STATE_ACTIVE -> if (since > 0) clock((now - since) / 1000) else "On the call"
        Call.STATE_HOLDING -> "On hold"
        Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> "Call ended"
        else -> ""
    }

    Column(Modifier.fillMaxSize().background(K.bg).safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(48.dp))
        Box(Modifier.size(96.dp).clip(CircleShape).background(K.panel), contentAlignment = Alignment.Center) {
            Text((name ?: number).take(1).uppercase().ifEmpty { "?" }, color = K.ember, fontSize = 40.sp, fontWeight = FontWeight.Light)
        }
        Text(name ?: Sms.pretty(ctx, number).ifBlank { "Unknown caller" }, color = K.text, fontSize = 30.sp, fontWeight = FontWeight.Light, modifier = Modifier.padding(top = 18.dp))
        if (name != null) Text(Sms.pretty(ctx, number), color = K.dim, fontSize = 15.sp)
        Text(status, color = K.dim, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.weight(1f))
        if (call != null && state == Call.STATE_RINGING) {
            Row(Modifier.widthIn(max = 420.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Round(Icons.Outlined.CallEnd, "Decline", K.bad) { PhoneCalls.decline(call) }
                Round(Icons.Outlined.Call, "Answer", K.ok) { PhoneCalls.answer(call) }
            }
        } else if (call != null) {
            if (keypad) {
                Text(keys, color = K.text, fontSize = 26.sp, modifier = Modifier.padding(bottom = 10.dp))
                Keypad { d -> keys += d; call.playDtmfTone(d); call.stopDtmfTone() }
                Spacer(Modifier.height(16.dp))
            }
            val muted = audio?.isMuted == true
            val speaker = audio?.route == CallAudioState.ROUTE_SPEAKER
            val held = state == Call.STATE_HOLDING
            Row(Modifier.widthIn(max = 460.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Toggle(Icons.Outlined.MicOff, "Mute", muted) { PhoneCalls.mute(!muted) }
                Toggle(Icons.Outlined.VolumeUp, "Speaker", speaker) { PhoneCalls.speaker(!speaker) }
                Toggle(Icons.Outlined.Dialpad, "Keypad", keypad) { keypad = !keypad }
                if (call.details.can(Call.Details.CAPABILITY_HOLD)) Toggle(Icons.Outlined.Pause, "Hold", held) { if (held) call.unhold() else call.hold() }
            }
            Spacer(Modifier.height(28.dp))
            Round(Icons.Outlined.CallEnd, "End", K.bad) { PhoneCalls.end(call) }
        }
        Spacer(Modifier.height(36.dp))
    }
}

@Composable
private fun Round(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(color).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(30.dp))
        }
        Text(label, color = K.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun Toggle(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(58.dp).clip(CircleShape).background(if (on) K.text else K.panel).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = if (on) K.bg else K.text, modifier = Modifier.size(24.dp))
        }
        Text(label, color = K.dim, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
    }
}

/** The phone keypad, shared with the dialer. */
@Composable
internal fun Keypad(onKey: (Char) -> Unit) {
    // Letters under the digits as on any phone, and a long press on 0 for "+" (#138).
    val letters = mapOf('2' to "ABC", '3' to "DEF", '4' to "GHI", '5' to "JKL", '6' to "MNO", '7' to "PQRS", '8' to "TUV", '9' to "WXYZ", '0' to "+")
    val rows = listOf("123", "456", "789", "*0#")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                r.forEach { k ->
                    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
                    Column(
                        Modifier.size(64.dp).clip(CircleShape).background(K.panel)
                            .combinedClickable(onLongClick = if (k == '0') ({ onKey('+') }) else null) { onKey(k) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Text("$k", color = K.text, fontSize = 26.sp, lineHeight = 28.sp)
                        letters[k]?.let { Text(it, color = K.faint, fontSize = 9.sp, lineHeight = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Medium) }
                    }
                }
            }
        }
    }
}

private fun clock(s: Long) = "%d:%02d".format(s / 60, s % 60)
