package com.hejitech.kiln.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.Locale

/** Emoji that draw a calendar page with a fixed date ("July 17") whatever the day. */
private val CALENDAR_EMOJI = setOf("📅", "📆", "🗓️", "🗓")

/**
 * A plugin's icon (its kiln.json emoji) at [size]. A calendar emoji is drawn as a page showing
 * today's month and day instead, like a calendar app's icon, so a calendar on Home never says July 17.
 */
@Composable
fun PluginGlyph(icon: String, size: TextUnit, modifier: Modifier = Modifier) {
    if (icon !in CALENDAR_EMOJI) {
        Text(icon, fontSize = size, modifier = modifier)
        return
    }
    val today by produceState(Calendar.getInstance()) {
        while (true) {
            val now = Calendar.getInstance()
            value = now
            val midnight = (now.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 1)
            }
            delay(midnight.timeInMillis - now.timeInMillis)
        }
    }
    val side = with(LocalDensity.current) { (size * 1.15f).toDp() }
    val tight = TextStyle(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both))
    Column(
        modifier.size(side).clip(RoundedCornerShape(side * 0.22f)).background(Color.White)
            .border(0.75.dp, Color(0x1F000000), RoundedCornerShape(side * 0.22f)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().weight(0.36f).background(Color(0xFFE5483B)), contentAlignment = Alignment.Center) {
            Text(
                today.getDisplayName(Calendar.MONTH, Calendar.SHORT, Locale.getDefault())?.uppercase() ?: "",
                color = Color.White, fontSize = (size.value * 0.26f).sp, fontWeight = FontWeight.Bold,
                lineHeight = 1.em, style = tight, maxLines = 1, textAlign = TextAlign.Center,
            )
        }
        Box(Modifier.fillMaxWidth().weight(0.64f), contentAlignment = Alignment.Center) {
            Text(
                today.get(Calendar.DAY_OF_MONTH).toString(),
                color = Color(0xFF1F2430), fontSize = (size.value * 0.56f).sp, fontWeight = FontWeight.SemiBold,
                lineHeight = 1.em, style = tight, maxLines = 1, textAlign = TextAlign.Center,
            )
        }
    }
}
