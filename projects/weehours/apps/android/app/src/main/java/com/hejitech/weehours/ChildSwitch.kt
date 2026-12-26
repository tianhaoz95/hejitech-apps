package com.hejitech.weehours

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * The child switcher that sits on a title row (Now, Timeline), as in the web app's header: one
 * pill per child, plus Both/All when [allowAll]. Shown only with more than one child.
 */
@Composable
fun ChildSwitch(model: AppModel, allowAll: Boolean = true, modifier: Modifier = Modifier) {
    val revision by model.revision.collectAsState()
    val selected by model.selectedBabyIds.collectAsState()
    val babies = remember(revision) { model.activeBabies }
    if (babies.size < 2) return
    // What's shown, not the raw selection: before any pick the selection is empty and the first
    // child is shown, so that one is lit.
    val shownIds = remember(revision, selected) { model.shownBabies.map { it.id }.toSet() }
    val all = babies.all { it.id in shownIds }
    val shownId = model.primaryBaby.id
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        babies.forEach { b ->
            val on = if (allowAll) !all && b.id in shownIds else b.id == shownId
            SwitchPill(b.name, on, WeeColors.childColor(b.color), dot = true) { model.selectOnlyBaby(b.id) }
        }
        if (allowAll) {
            SwitchPill(if (babies.size == 2) "Both" else "All", all, TileColors.Accent, dot = false) { model.selectAllBabies() }
        }
    }
}

@Composable
private fun SwitchPill(label: String, on: Boolean, color: Color, dot: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) color else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (dot) Box(Modifier.size(7.dp).clip(CircleShape).background(if (on) Color.White else color))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (on) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

/** A small "label ▾" button that opens a menu of choices: for rows that used to be chips. */
@Composable
fun <T> CompactDropdown(
    label: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            onClick = { open = true },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 8.dp)
        ) {
            Text(label, maxLines = 1)
            Spacer(Modifier.width(2.dp))
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onSelect(value) })
            }
        }
    }
}

/** One choice in a [PillSwitch]. */
data class PillChoice(val label: String, val color: Color, val dot: Boolean, val on: Boolean, val pick: () -> Unit)

/** The switcher's look for any set of choices (Timeline's children plus Both). */
@Composable
fun PillSwitch(choices: List<PillChoice>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        choices.forEach { c -> SwitchPill(c.label, c.on, c.color, c.dot, c.pick) }
    }
}
