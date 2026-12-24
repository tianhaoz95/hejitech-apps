package com.hejitech.kiln.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hejitech.kiln.Kiln

/** Earlier conversations (decision #51): tap to pick one up again; the agent resumes its dsh session. */
@Composable
fun HistorySheet(kiln: Kiln, onClose: () -> Unit) {
    val list by kiln.runtime.conversations.collectAsState()
    val current = kiln.runtime.currentSessionId()
    Text("Conversations", color = K.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
    Text("Pick one up where you left off. They stay on this device.", color = K.dim, fontSize = 13.5.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
    if (list.isEmpty()) Text("Nothing yet.", color = K.dim, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
    Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
        list.forEach { c ->
            val here = c.id == current
            Row(
                Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(if (here) K.ember.copy(alpha = 0.10f) else K.panel)
                    .clickable { kiln.runtime.openConversation(c.id); onClose() }.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (c.onPhoneOnly) Icons.Outlined.PhoneAndroid else Icons.Outlined.ChatBubbleOutline, null, tint = if (here) K.ember else K.dim, modifier = Modifier.size(17.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(c.title, color = K.text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        (if (here) "Open now · " else "") + DateUtils.getRelativeTimeSpanString(c.updated, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) +
                            if (c.onPhoneOnly) " · on-phone model" else "",
                        color = K.dim, fontSize = 12.sp,
                    )
                }
                if (!here) Text("Delete", color = K.faint, fontSize = 12.5.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { kiln.runtime.deleteConversation(c.id) }.padding(6.dp))
            }
        }
    }
    Text(
        "New conversation", color = K.onEmber, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 14.dp).fillMaxWidth().clip(CircleShape).background(K.ember)
            .clickable { kiln.runtime.newConversation(); onClose() }.padding(vertical = 13.dp),
    )
}
