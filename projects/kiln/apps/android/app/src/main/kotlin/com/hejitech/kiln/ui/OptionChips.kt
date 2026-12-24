package com.hejitech.kiln.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

/**
 * The conversation's model and reasoning effort as chips on the status line (decision #35): the
 * options dsh offers over ACP, changed with `session/set_config_option`, no runtime restart.
 * Reasoning effort only shows when the chosen model has it (DeepSeek's do).
 */
@Composable
fun OptionChips(kiln: Kiln, enabled: Boolean, modifier: Modifier = Modifier) {
    val options by kiln.runtime.options.collectAsState()
    if (options.isEmpty()) return
    Row(modifier) {
        listOf("model", "reasoning_effort").forEach { id ->
            options.firstOrNull { it.id == id }?.let { OptionChip(it, enabled) { v -> kiln.runtime.setOption(id, v) } }
        }
    }
}

@Composable
private fun OptionChip(option: ConfigOption, enabled: Boolean, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = option.currentName ?: option.current.ifEmpty { "default" }
    Box(Modifier.padding(start = 6.dp)) {
        Text(
            (if (option.id == "reasoning_effort") "∴ " else "") + label + " ▾",
            color = if (enabled) K.text else K.faint, fontFamily = K.mono, fontSize = 11.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 170.dp)
                .clip(RoundedCornerShape(6.dp))
                .border(1.dp, K.line, RoundedCornerShape(6.dp))
                .clickable(enabled = enabled && option.choices.size > 1) { open = true }
                .padding(horizontal = 6.dp, vertical = 2.dp)
                .testTag("option-${option.id}")
                .semantics { contentDescription = "${option.name}: $label" },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = K.panel) {
            var group: String? = null
            option.choices.forEach { c ->
                val g = c.group
                if (g != null && g != group && option.choices.any { it.group != g }) {
                    group = g
                    Text(g, style = K.monoSmall, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            (if (c.value == option.current) "● " else "   ") + c.name,
                            color = K.text, fontSize = 14.sp,
                            fontWeight = if (c.value == option.current) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    onClick = { open = false; if (c.value != option.current) onPick(c.value) },
                )
            }
        }
    }
}
