package com.popo.chat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.popo.chat.data.Contact
import com.popo.chat.mqtt.MqttManager
import com.popo.chat.ui.AppDialog
import com.popo.chat.ui.AppViewModel
import com.popo.chat.ui.ChatView
import com.popo.chat.ui.UiState
import com.popo.chat.ui.components.Avatar
import com.popo.chat.ui.components.SectionLabel
import com.popo.chat.ui.components.UnreadBadge
import com.popo.chat.ui.components.formatTime
import com.popo.chat.ui.theme.PopoBg
import com.popo.chat.ui.theme.PopoCard
import com.popo.chat.ui.theme.PopoPrimary
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText

/** Chat tab root: lists public rooms and private conversations. */
@Composable
fun ChatListScreen(vm: AppViewModel, state: UiState) {
    val privateChats = state.contacts
        .filter { it.lastMessage != null && !it.isBlocked && it.inboxUuid.isNotBlank() }
        .sortedByDescending { it.lastMessageTime }
    val statusColor = when {
        state.connected -> Color(0xFF22C55E)
        state.connecting -> Color(0xFFF59E0B)
        else -> Color(0xFFEF4444)
    }

    Column(modifier = Modifier.fillMaxSize().background(PopoBg)) {
        // Header with connection status
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(PopoCard)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Chats", color = PopoText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = if (state.connected) "Connected" else if (state.connecting) "Connecting..." else "Offline",
                    color = PopoSubText,
                    fontSize = 11.sp
                )
            }
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(statusColor)
            )
        }

        LazyColumn(modifier = Modifier.weight(1f)) {
            item { SectionLabel("ROOMS") }
            state.rooms.forEach { room ->
                item(key = "room_$room") {
                    RoomRow(vm, state, room)
                }
            }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vm.showDialog(AppDialog.CreateRoom) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = PopoPrimary, modifier = Modifier.size(18.dp))
                    Text("New room", color = PopoPrimary, fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp))
                }
            }

            if (privateChats.isNotEmpty()) {
                item { SectionLabel("PRIVATE") }
                items(privateChats.size, key = { privateChats[it].inboxUuid }) { i ->
                    PrivateChatRow(vm, privateChats[i])
                }
            }
        }
    }
}

@Composable
private fun RoomRow(vm: AppViewModel, state: UiState, room: String) {
    val selected = state.chatView == ChatView.PUBLIC && state.currentRoom == room
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { vm.switchRoom(room) }
            .background(if (selected) PopoCard else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.Tag,
            contentDescription = null,
            tint = if (selected) PopoPrimary else PopoSubText,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = "# $room",
            color = if (selected) PopoText else PopoSubText,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f).padding(start = 12.dp)
        )
        if (room != MqttManager.DEFAULT_ROOM) UnreadBadge(vm.getUnread(vm.conversationKey("public", room)))
    }
}

@Composable
private fun PrivateChatRow(vm: AppViewModel, c: Contact) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { vm.openChat(c.inboxUuid) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(c.displayName, c.cardUuid.hashCode().toLong(), size = 40)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                text = c.displayName,
                color = PopoText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = c.lastMessage ?: "",
                color = PopoSubText,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        if (c.lastMessageTime > 0) {
            Text(
                text = formatTime(c.lastMessageTime),
                color = PopoSubText,
                fontSize = 11.sp
            )
        }
        UnreadBadge(vm.unreadFor(c.inboxUuid))
    }
}
