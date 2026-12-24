package com.hejitech.kiln.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln
import com.hejitech.kiln.core.caps.PermissionMode

internal fun PermissionMode.icon(): ImageVector = when (this) {
    PermissionMode.ASK -> Icons.Outlined.Shield
    PermissionMode.AUTO -> Icons.Outlined.AutoAwesome
    PermissionMode.FULL -> Icons.Outlined.Bolt
}

@Composable
internal fun PermissionMode.tint(): Color = when (this) {
    PermissionMode.ASK -> K.faint
    PermissionMode.AUTO -> K.dim
    PermissionMode.FULL -> K.warn
}

/**
 * The conversation's permission mode in the agent's input (decision #94), next to the model: a
 * quiet shield for Ask, the name for Auto review and Full access so neither is ever out of sight.
 * It opens a sheet that sets this conversation's mode; Settings → Agent sets the default.
 */
@Composable
fun PermissionButton(kiln: Kiln, enabled: Boolean, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    val default by kiln.permissionModes.default.collectAsState()
    val overrides by kiln.permissionModes.overrides.collectAsState()
    val timeline by kiln.runtime.timeline.collectAsState() // a new conversation has a new id
    val sid = remember(timeline, overrides, default) { kiln.runtime.currentSessionId() }
    val mode = overrides[sid] ?: default
    var open by remember { mutableStateOf(false) }
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled) { open = true }
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag("permission-picker").semantics { contentDescription = "Permissions: ${mode.label}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(mode.icon(), null, tint = mode.tint(), modifier = Modifier.size(17.dp))
        if (mode != PermissionMode.ASK) {
            Text(mode.label, color = mode.tint(), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
        }
    }
    if (open) PermissionSheet(
        current = mode, default = default, onDismiss = { open = false },
        onPick = { kiln.permissionModes.setFor(sid, it); open = false },
        onSettings = { open = false; onSettings() },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PermissionSheet(current: PermissionMode, default: PermissionMode, onDismiss: () -> Unit, onPick: (PermissionMode) -> Unit, onSettings: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state,
        containerColor = K.panel, contentColor = K.text, scrimColor = K.scrim.copy(alpha = 0.35f),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).clip(CircleShape).background(K.line)) },
    ) {
        Column(Modifier.fillMaxWidth().widthIn(max = 720.dp).align(Alignment.CenterHorizontally).navigationBarsPadding().padding(bottom = 10.dp)) {
            Text("Permissions for this conversation", color = K.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            PermissionChoices(current, default, onPick)
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).size(width = 0.dp, height = 1.dp).background(K.line.copy(alpha = 0.7f)))
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onSettings).padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Settings, null, tint = K.dim, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(14.dp))
                Text("Default for new conversations: ${default.label}", color = K.text, fontSize = 15.sp)
            }
        }
    }
}

/** The three modes with what each means; plugins keep their own approvals whatever is picked. */
@Composable
internal fun PermissionChoices(current: PermissionMode, default: PermissionMode?, onPick: (PermissionMode) -> Unit) {
    PermissionMode.entries.forEach { m ->
        Row(
            Modifier.fillMaxWidth().clickable { onPick(m) }.padding(horizontal = 20.dp, vertical = 11.dp).testTag("permission-${m.id}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(m.icon(), null, tint = if (m == PermissionMode.FULL) K.warn else K.dim, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 10.dp)) {
                Text(
                    m.label + if (default == m) " · default" else "", color = K.text, fontSize = 16.sp,
                    fontWeight = if (m == current) FontWeight.SemiBold else FontWeight.Normal,
                )
                Text(m.note + ".", color = K.dim, fontSize = 13.sp, lineHeight = 17.sp)
            }
            if (m == current) Icon(Icons.Outlined.Check, "Selected", tint = K.ember, modifier = Modifier.size(20.dp))
        }
    }
    Text(
        "Plugins only ever get what you approved when you installed them.",
        color = K.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    )
}
