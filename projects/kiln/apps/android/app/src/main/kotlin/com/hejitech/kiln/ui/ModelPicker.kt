package com.hejitech.kiln.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.core.acp.ConfigOption
import com.hejitech.kiln.runtime.PhoneModelStatus

/**
 * The model picker in the agent's input (decision #56), like the Claude app's: the model's name
 * next to the mic, in Home's ask bar and in the conversation's text box, opening a sheet of the
 * models dsh offers (grouped by provider) and, for models that have it, reasoning effort. A pick
 * goes through `session/set_config_option` (decision #35) and applies from the next step. With no
 * main model there is one choice, the on-phone model, and a way to add one in Settings.
 */
@Composable
fun ModelButton(kiln: Kiln, enabled: Boolean, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    val options by kiln.runtime.options.collectAsState()
    val phone by kiln.phoneModel.status.collectAsState()
    var open by remember { mutableStateOf(false) }
    val model = options.firstOrNull { it.id == "model" }
    val label = model?.let { shortName(it.currentName ?: it.current) } ?: if (phone != PhoneModelStatus.Off) "On-phone" else "No model"
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled) { open = true }
            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)
            .testTag("model-picker").semantics { contentDescription = "Model: $label" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = if (enabled) K.dim else K.faint, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
        Icon(Icons.Outlined.KeyboardArrowDown, null, tint = K.faint, modifier = Modifier.size(18.dp))
    }
    if (open) ModelSheet(kiln, options, phone, onDismiss = { open = false }, onSettings = { open = false; onSettings() })
}

/** "deepseek-chat" stays; "qwen3:14b" stays; a long "provider/org/model" keeps its last part. */
private fun shortName(name: String) = name.substringAfterLast('/').ifEmpty { name }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSheet(kiln: Kiln, options: List<ConfigOption>, phone: PhoneModelStatus, onDismiss: () -> Unit, onSettings: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state,
        containerColor = K.panel, contentColor = K.text, scrimColor = K.scrim.copy(alpha = 0.35f),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).clip(CircleShape).background(K.line)) },
    ) {
        Column(
            Modifier.fillMaxWidth().widthIn(max = 720.dp).align(Alignment.CenterHorizontally).navigationBarsPadding()
                .heightIn(max = 620.dp).verticalScroll(rememberScrollState()).padding(bottom = 10.dp),
        ) {
            Text("Model", color = K.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            val model = options.firstOrNull { it.id == "model" }
            if (model == null || model.choices.isEmpty()) {
                Choice("On-phone model", "Runs on this device, offline. Quick things only.", selected = true) { onDismiss() }
            } else {
                val grouped = model.choices.groupBy { it.group }
                grouped.forEach { (group, choices) ->
                    if (group != null) Header(group)
                    choices.forEach { c ->
                        Choice(c.name, null, selected = c.value == model.current) {
                            onDismiss(); if (c.value != model.current) kiln.runtime.setOption("model", c.value)
                        }
                    }
                }
            }
            options.firstOrNull { it.id == "reasoning_effort" }?.takeIf { it.choices.size > 1 }?.let { effort ->
                Header("Thinking")
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    effort.choices.forEach { c ->
                        val on = c.value == effort.current
                        Text(
                            c.name, color = if (on) K.onEmber else K.text, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (on) K.ember else K.panel2)
                                .clickable { if (!on) kiln.runtime.setOption("reasoning_effort", c.value) }
                                .padding(horizontal = 14.dp, vertical = 8.dp).testTag("effort-${c.value}"),
                        )
                    }
                }
            }
            if (model != null && phone == PhoneModelStatus.Ready) {
                Text(
                    "Quick things (the battery, the flashlight) still run on the on-phone model.",
                    color = K.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).size(width = 0.dp, height = 1.dp).background(K.line.copy(alpha = 0.7f)))
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onSettings).padding(horizontal = 20.dp, vertical = 12.dp).testTag("model-settings"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Settings, null, tint = K.dim, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(14.dp))
                Text(if (model == null) "Add a main model" else "Models and keys", color = K.text, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun Header(text: String) =
    Text(text, color = K.faint, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 2.dp))

@Composable
private fun Choice(name: String, sub: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, color = K.text, fontSize = 16.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            sub?.let { Text(it, color = K.dim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        if (selected) Icon(Icons.Outlined.Check, "Selected", tint = K.ember, modifier = Modifier.size(20.dp))
    }
}
