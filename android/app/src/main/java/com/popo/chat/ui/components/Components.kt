package com.popo.chat.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.popo.chat.data.MessageEntity
import com.popo.chat.ui.theme.PopoBorder
import com.popo.chat.ui.theme.PopoCard
import com.popo.chat.ui.theme.PopoPrimary
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val DEFAULT_AVATAR_COLORS = listOf(
    Color(0xFF3B82F6), Color(0xFF8B5CF6), Color(0xFFEC4899),
    Color(0xFFF59E0B), Color(0xFF10B981), Color(0xFF06B6D4),
    Color(0xFFEF4444), Color(0xFF84CC16)
)

// Math.floorMod guarantees a non-negative result, so avatar colors stay in
// bounds even when the caller passes a raw String.hashCode() (which is signed
// and ~50% negative).
fun avatarColor(hash: Long): Color =
    DEFAULT_AVATAR_COLORS[Math.floorMod(hash, DEFAULT_AVATAR_COLORS.size.toLong()).toInt()]

fun formatTime(timestamp: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))

@Composable
fun Avatar(name: String, colorHash: Long, modifier: Modifier = Modifier, size: Int = 40) {
    Box(
        modifier = modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(avatarColor(colorHash)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name.take(2).uppercase(),
            color = Color.White,
            fontSize = (size * 0.34).sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun UnreadBadge(count: Int) {
    if (count <= 0) return
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(PopoPrimary)
            .padding(horizontal = 6.dp, vertical = 1.dp)
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = text, color = PopoSubText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        action?.invoke()
    }
}

@Composable
fun OverflowMenuButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = PopoSubText)
    }
}

/** Chat bubble - mirrors web appendMessage rendering. */
@Composable
fun ChatMessageItem(
    msg: MessageEntity,
    isSelf: Boolean,
    displayName: String,
    colorHash: Long,
    isKnownContact: Boolean,
    onAddContact: () -> Unit,
    onSendPrivate: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = if (isSelf) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier.widthIn(max = 320.dp),
            horizontalAlignment = if (isSelf) Alignment.End else Alignment.Start
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!isSelf) {
                    Text(text = displayName, color = PopoSubText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!isSelf && msg.senderTag.isNotBlank()) {
                    Text(text = "#${msg.senderTag}", color = PopoPrimary, fontSize = 11.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
                Text(text = formatTime(msg.timestamp), color = PopoSubText, fontSize = 11.sp)
            }
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .clip(
                        RoundedCornerShape(
                            topStart = 12.dp, topEnd = 12.dp,
                            bottomStart = if (isSelf) 12.dp else 2.dp,
                            bottomEnd = if (isSelf) 2.dp else 12.dp
                        )
                    )
                    .background(if (isSelf) PopoPrimary else PopoCard)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(text = msg.content, color = PopoText, fontSize = 14.sp)
            }
            if (!isSelf && msg.senderCard.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
                    if (isKnownContact) {
                        Text(
                            text = "Send Private",
                            color = PopoPrimary,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable { onSendPrivate() }
                        )
                    } else {
                        Text(
                            text = "+ Add Contact",
                            color = PopoPrimary,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable { onAddContact() }
                        )
                    }
                }
            }
        }
    }
}
