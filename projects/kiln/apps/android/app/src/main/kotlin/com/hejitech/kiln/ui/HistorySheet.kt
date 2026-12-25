package com.hejitech.kiln.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln

/** "Today", "Yesterday", else the weekday and date. */
private fun dayHeading(ctx: android.content.Context, t: Long, now: Long): String = when {
    DateUtils.isToday(t) -> "Today"
    DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
    else -> DateUtils.formatDateTime(ctx, t, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_WEEKDAY or
        (if (now - t > 300L * DateUtils.DAY_IN_MILLIS) DateUtils.FORMAT_SHOW_YEAR else DateUtils.FORMAT_NO_YEAR))
}

/** Earlier conversations (decision #51): tap to pick one up again; the agent resumes its dsh session. */
@Composable
fun HistorySheet(kiln: Kiln, onClose: () -> Unit) {
    val list by kiln.runtime.conversations.collectAsState()
    val current = kiln.runtime.currentSessionId()
    Text("Conversations", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    Text("Pick one up where you left off. They stay on this device.", color = K.dim, fontSize = 13.5.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
    if (list.isEmpty()) Text("Nothing yet.", color = K.dim, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
    // Grouped by day, each with how it ended under its first request (#130). Delete asks twice:
    // nothing brings a conversation back.
    var confirm by remember { mutableStateOf<String?>(null) }
    val now = System.currentTimeMillis()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
        list.groupBy { dayHeading(ctx, it.updated, now) }.forEach { (day, convs) ->
            Text(day, color = K.dim, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp))
            convs.forEach { c ->
                val here = c.id == current
                Row(
                    Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (here) K.ember.copy(alpha = 0.10f) else K.panel)
                        .clickable { kiln.runtime.openConversation(c.id); onClose() }.padding(start = 14.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (c.onPhoneOnly) Icons.Outlined.PhoneAndroid else Icons.Outlined.ChatBubbleOutline, null, tint = if (here) K.ember else K.dim, modifier = Modifier.size(17.dp))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(c.title, color = K.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        c.preview?.let { Text(it, color = K.dim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp)) }
                        Text(
                            (if (here) "Open now · " else "") + DateUtils.formatDateTime(ctx, c.updated, DateUtils.FORMAT_SHOW_TIME) +
                                if (c.onPhoneOnly) " · on-phone model" else "",
                            color = K.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    if (!here) {
                        val asking = confirm == c.id
                        Box(
                            Modifier.padding(start = 4.dp).clip(RoundedCornerShape(10.dp)).background(if (asking) K.bad.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable { if (asking) { kiln.runtime.deleteConversation(c.id); confirm = null } else confirm = c.id }
                                .padding(horizontal = if (asking) 10.dp else 8.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (asking) Text("Delete", color = K.bad, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            else Icon(Icons.Outlined.DeleteOutline, "Delete", tint = K.faint, modifier = Modifier.size(19.dp))
                        }
                    }
                }
            }
        }
    }
    Text(
        "New conversation", color = K.onEmber, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 14.dp).fillMaxWidth().clip(CircleShape).background(K.ember)
            .clickable { kiln.runtime.newConversation(); onClose() }.padding(vertical = 13.dp),
    )
}
