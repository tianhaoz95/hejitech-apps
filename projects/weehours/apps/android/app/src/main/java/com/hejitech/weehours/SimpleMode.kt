@file:OptIn(ExperimentalFoundationApi::class)

package com.hejitech.weehours

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.weehours.core.Session
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/**
 * Simple mode: a few huge buttons for a grandparent or anyone who just wants to log, and nothing
 * else to wander into. A bottle is one tap (an estimated feed, [AppModel.logEstimatedBottle]), a
 * diaper is one tap. Only someone with the parent PIN can leave it. This phone only.
 */
@Composable
fun SimpleModeScreen(model: AppModel) {
    val revision by model.revision.collectAsState()
    val toast by model.toastMessage.collectAsState()
    val lastEvent by model.lastLoggedEvent.collectAsState()
    var askingPin by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    LaunchedEffect(toast) { if (toast != null) { delay(10_000); model.clearToast() } }
    BackHandler(enabled = true) { }   // Back doesn't lead anywhere from here

    val babies = model.activeBabies.filter { !it.isExpected }
    val picked = model.primaryBaby
    val last = remember(revision, now, picked.id) { lastLine(model, picked.id, now) }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (babies.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    babies.forEach { b ->
                        val on = b.id == picked.id
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.weight(1f).heightIn(min = 76.dp)
                                .background(if (on) WeeColors.Amber else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(18.dp))
                                .combinedClickable(onClick = { model.selectOnlyBaby(b.id) })
                                .testTag("simpleChild-${b.name}")
                        ) {
                            Text(b.name, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                 color = if (on) Color.White else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            } else {
                Text(picked.name, fontSize = 44.sp, fontWeight = FontWeight.Bold)
            }
            if (last.isNotEmpty()) {
                Text(last, fontSize = 23.sp, lineHeight = 30.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("simpleLast"))
            }
            BigButton("Bottle", listOf(Icons.Default.LocalDrink to WeeColors.FeedOrange), WeeColors.FeedOrange, 58, Modifier.weight(2f).testTag("simpleBottle")) {
                model.logEstimatedBottle(listOf(picked.id))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f)) {
                BigButton("Wet", listOf(WET), WeeColors.DiaperGreen, 40, Modifier.weight(1f).testTag("simpleDiaper-wet")) {
                    model.logDiaper(kind = "wet", babyId = picked.id)
                }
                BigButton("Dirty", listOf(DIRTY), WeeColors.DiaperGreen, 40, Modifier.weight(1f).testTag("simpleDiaper-dirty")) {
                    model.logDiaper(kind = "dirty", babyId = picked.id)
                }
            }
            BigButton("Wet + dirty", listOf(WET, DIRTY), WeeColors.DiaperGreen, 40, Modifier.weight(1f).testTag("simpleDiaper-both")) {
                model.logDiaper(kind = "both", babyId = picked.id)
            }
            toast?.let { text ->
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().testTag("simpleDone")) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF34A853), modifier = Modifier.size(44.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(text, fontSize = 25.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        lastEvent?.let { e ->
                            Button(onClick = {
                                if (e.fields["group"] != null) model.undoGroup(e.id) else model.undoEvent(e.id)
                                model.clearToast()
                            }, modifier = Modifier.heightIn(min = 60.dp).testTag("simpleUndo")) { Text("Undo", fontSize = 25.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ParentHold { askingPin = true }
            }
        }
    }

    if (askingPin) {
        PinDialog(
            title = "Parent PIN",
            message = "Enter the PIN to go back to the full app.",
            onDismiss = { askingPin = false },
            check = { model.leaveSimpleMode(it) }
        )
    }
}

/** "Parent", held for 2 seconds: the way out, which a stray tap can't find. */
@Composable
private fun ParentHold(onHeld: () -> Unit) {
    Text(
        "Parent",
        fontSize = 15.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier
            .padding(4.dp)
            .semantics { contentDescription = "Parent: hold to leave simple mode"; onLongClick { onHeld(); true } }
            .testTag("simpleParent")
            .pointerHold(2_000) { onHeld() }
            .padding(horizontal = 14.dp, vertical = 10.dp)
    )
}

/** Wet is a blue drop, dirty a brown blob: told apart by colour as well as by word. */
private val WET = Icons.Default.WaterDrop to Color(0xFF3D8FD1)
private val DIRTY = Icons.Default.Circle to Color(0xFF8C5C33)

/** A large icon over a large word. */
@Composable
private fun BigButton(title: String, icons: List<Pair<ImageVector, Color>>, color: Color, size: Int, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.fillMaxWidth().fillMaxHeight().heightIn(min = (size * 2.6).dp)
            .background(color.copy(alpha = 0.14f), shape)
            .border(BorderStroke(2.dp, color.copy(alpha = 0.35f)), shape)
            .combinedClickable(onClick = onClick)
            .semantics { contentDescription = title }
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((size * 0.15).dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy((size * 0.3).dp)) {
                icons.forEach { (icon, tint) -> Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size((size * 1.15).dp)) }
            }
            Text(title, fontSize = size.sp, fontWeight = FontWeight.ExtraBold, color = color, maxLines = 1)
        }
    }
}

/** "Last feed 2:10 PM (1h 20m ago)" and the same for diapers, for the picked child. */
private fun lastLine(model: AppModel, baby: java.util.UUID, now: Long): String {
    val d = model.service.derived(baby = baby)
    val fmt = DateFormat.getTimeInstance(DateFormat.SHORT)
    fun ago(t: Date): String {
        val m = ((now - t.time) / 60_000).coerceAtLeast(0)
        val rel = when { m < 1 -> "just now"; m < 60 -> "${m}m ago"; m < 48 * 60 -> "${m / 60}h ${m % 60}m ago"; else -> "${m / 1440} days ago" }
        return "${fmt.format(t)} ($rel)"
    }
    val feed = d.sessions.filter { it.kind == Session.Kind.BOTTLE || it.kind == Session.Kind.BREAST }.mapNotNull { it.end ?: it.start }.maxOrNull()
    val diaper = d.effective.filter { it.type == "diaper" }.maxOfOrNull { it.occurredAt }
    return listOfNotNull(feed?.let { "Last feed ${ago(it)}" }, diaper?.let { "Last diaper ${ago(it)}" }).joinToString("\n")
}

/** Four digits, checked as soon as the fourth is in. [check] returns whether to close. */
@Composable
fun PinDialog(title: String, message: String, onDismiss: () -> Unit, check: (String) -> Boolean) {
    var entry by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(message)
                PinField(entry, Modifier.testTag("pinField")) { v ->
                    entry = v
                    if (v.length == 4) { if (check(v)) onDismiss() else { wrong = true; entry = "" } }
                }
                if (wrong) Text("That's not the PIN.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun PinField(value: String, modifier: Modifier = Modifier, label: String = "PIN", onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit).take(4)) },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        textStyle = MaterialTheme.typography.headlineSmall,
        modifier = modifier.fillMaxWidth()
    )
}

/** Settings → Simple mode: what it is, and a PIN (twice) to start it. */
@Composable
fun SimpleModeRow(model: AppModel) {
    var open by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = { open = true }).testTag("settings-simpleMode"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Simple mode", fontWeight = FontWeight.Medium)
            Text("A few huge buttons and nothing else, for a grandparent or sitter. Leaving it takes a PIN you choose.",
                 style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(onClick = { open = true }) { Text("Set up") }
    }
    if (open) SimpleModeSetupDialog(onDismiss = { open = false }) { pin -> open = false; model.startSimpleMode(pin) }
}

@Composable
private fun SimpleModeSetupDialog(onDismiss: () -> Unit, onStart: (String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var mismatch by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Simple mode") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("• Only big buttons: Bottle, Wet, Dirty, Wet + dirty")
                Text("• A bottle is one tap: a finished feed ending now, its length guessed from recent bottles. It shows under Needs details on Now, on any phone in the full app, so you can say how much went down or fix the times.")
                Text("• No other screens, so nothing can be changed by mistake")
                Text("• To leave: hold \"Parent\" at the bottom for 2 seconds and enter the PIN")
                Spacer(Modifier.height(4.dp))
                PinField(first, Modifier.testTag("pinFirst"), "Choose a 4-digit PIN") { first = it; mismatch = false }
                PinField(second, Modifier.testTag("pinSecond"), "The same PIN again") { second = it; mismatch = false }
                if (mismatch) Text("The two PINs don't match.", color = MaterialTheme.colorScheme.error)
                Text("If it's forgotten, the only way out is reinstalling the app, and a household that isn't signed in loses its entries. This phone only.",
                     style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(
                enabled = first.length == 4 && second.length == 4,
                onClick = { if (first == second) onStart(first) else { mismatch = true; second = "" } },
                modifier = Modifier.testTag("simpleStart")
            ) { Text("Start", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** Calls [action] once a finger has stayed down for [millis] (a plain long press is ~0.5 s). */
private fun Modifier.pointerHold(millis: Long, action: () -> Unit): Modifier = pointerInput(millis) {
    awaitEachGesture {
        awaitFirstDown()
        val lifted = withTimeoutOrNull(millis) { waitForUpOrCancellation() }
        if (lifted == null) action()
    }
}
