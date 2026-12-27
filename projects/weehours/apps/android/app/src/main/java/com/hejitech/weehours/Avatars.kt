package com.hejitech.weehours

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.weehours.core.Caregiver
import com.hejitech.weehours.core.Permission
import com.hejitech.weehours.core.member
import java.util.UUID

/** Premade avatars, the same keys and colors on every platform (iOS HouseholdViews.swift, web logavatars.ts). */
object Avatars {
    data class Avatar(val key: String, val emoji: String, val bg: Color)

    val all = listOf(
        Avatar("bear", "🐻", Color(0xFFF3DCC4)),
        Avatar("fox", "🦊", Color(0xFFFBD9C0)),
        Avatar("bunny", "🐰", Color(0xFFF6DBE6)),
        Avatar("panda", "🐼", Color(0xFFE3E6EA)),
        Avatar("koala", "🐨", Color(0xFFDFE3EC)),
        Avatar("lion", "🦁", Color(0xFFFBE8B5)),
        Avatar("tiger", "🐯", Color(0xFFFDE2B8)),
        Avatar("frog", "🐸", Color(0xFFD8EFCF)),
        Avatar("penguin", "🐧", Color(0xFFD6E7F5)),
        Avatar("owl", "🦉", Color(0xFFEADFD2)),
        Avatar("whale", "🐳", Color(0xFFCFE8F3)),
        Avatar("chick", "🐥", Color(0xFFFBF0B8)),
    )

    fun of(key: String?): Avatar? = all.firstOrNull { it.key == key }
}

fun accessTitle(access: String?): String = when (access) {
    "owner" -> "Owner"
    "caregiver" -> "Caregiver"
    else -> "Parent"
}

/** A member's avatar, or their initial on a soft amber circle. */
@Composable
fun AvatarCircle(name: String, key: String?, size: Dp = 40.dp) {
    val a = Avatars.of(key)
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(a?.bg ?: WeeColors.Amber.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        if (a != null) Text(a.emoji, fontSize = (size.value * 0.55f).sp)
        else Text(name.trim().take(1).uppercase().ifEmpty { "?" }, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.SemiBold, color = WeeColors.Amber)
    }
}

/** Dims a section and swallows its taps when this person may not change it. */
fun Modifier.locked(on: Boolean): Modifier = if (!on) this else this
    .alpha(0.45f)
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AvatarPicker(name: String, selected: String?, onPick: (String?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        (listOf<String?>(null) + Avatars.all.map { it.key }).forEach { key ->
            val on = key == selected
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .border(if (on) 3.dp else 0.dp, if (on) WeeColors.Amber else Color.Transparent, CircleShape)
                    .clickable { onPick(key) }
                    .padding(3.dp)
            ) { AvatarCircle(name, key, 44.dp) }
        }
    }
}

/** One person in Settings → Household. */
@Composable
fun MemberRow(c: Caregiver, me: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AvatarCircle(c.name, c.avatar, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(c.name, fontWeight = FontWeight.SemiBold)
            c.role?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            if (me) "You" else accessTitle(c.access),
            color = if (c.access == "owner" && !me) WeeColors.Amber else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

/**
 * A person's page: their avatar for anyone allowed to pick it (themselves or the owner), and for the owner
 * their access (parent or caregiver), a caregiver's switches, making them the owner and removing them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemberSheet(model: AppModel, id: UUID, onDismiss: () -> Unit) {
    val revision by model.revision.collectAsState()   // a save reloads the household: read it again
    val c = remember(revision, id) { model.household.member(id) } ?: run { onDismiss(); return }
    val me = id == model.me
    val owner = model.myAccess == "owner"
    var confirm by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AvatarCircle(c.name, c.avatar, 56.dp)
                Column {
                    Text(c.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(if (me) "You · ${accessTitle(c.access)}" else accessTitle(c.access), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (me || owner) {
                Text("Avatar", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                AvatarPicker(c.name, c.avatar) { model.setAvatar(id, it) }
            }

            if (owner && !me && c.access != "owner") {
                Text("Access", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                val levels = listOf("parent", "caregiver")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    levels.forEachIndexed { i, level ->
                        SegmentedButton(
                            selected = c.level == level,
                            onClick = { if (c.level != level) model.setMember(id, level, c.perms ?: emptyMap()) },
                            shape = SegmentedButtonDefaults.itemShape(i, levels.size)
                        ) { Text(accessTitle(level)) }
                    }
                }
                Text(
                    if (c.level == "caregiver") "A caregiver can always log, finish what someone else started and fill in missing details. Choose what else they may do."
                    else "A parent can do everything except change people's access, remove people or delete the household.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (c.level == "caregiver") {
                    Text("They may also", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Permission.entries.forEach { p ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.title)
                                Text(p.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = c.can(p),
                                onCheckedChange = { on ->
                                    val next = (c.perms ?: emptyMap<String, Boolean>()).toMutableMap().apply { put(p.key, on) }
                                    model.setMember(id, "caregiver", next)
                                },
                                colors = SwitchDefaults.colors(checkedTrackColor = WeeColors.Amber)
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { confirm = "owner" }) { Text("Make owner", color = WeeColors.Amber) }
                    TextButton(onClick = { confirm = "remove" }) { Text("Remove from household", color = MaterialTheme.colorScheme.error) }
                }
            } else if (!me) {
                Text(
                    if (c.access == "owner") "${c.name} created this household and decides what everyone may do."
                    else "Only the household's owner can change what ${c.name} may do.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    confirm?.let { what ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (what == "owner") "Make ${c.name} the owner?" else "Remove ${c.name}?") },
            text = {
                Text(
                    if (what == "owner") "${c.name} will decide what everyone may do, and you'll become a parent."
                    else "${c.name} will lose access to this household on every device. What they logged stays."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (what == "owner") model.transferOwnership(id) else model.removeMember(id)
                    confirm = null
                    onDismiss()
                }) { Text(if (what == "owner") "Make owner" else "Remove", color = if (what == "owner") WeeColors.Amber else MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } }
        )
    }
}
