package com.popo.chat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.popo.chat.data.MessageEntity
import com.popo.chat.ui.AppDialog
import com.popo.chat.ui.AppViewModel
import com.popo.chat.ui.ChatView
import com.popo.chat.ui.components.ChatMessageItem
import com.popo.chat.ui.theme.PopoBg
import com.popo.chat.ui.theme.PopoBorder
import com.popo.chat.ui.theme.PopoCard
import com.popo.chat.ui.theme.PopoPrimary
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText
import kotlinx.coroutines.delay

@Composable
fun ChatScreen(vm: AppViewModel, state: com.popo.chat.ui.UiState, messages: List<MessageEntity>) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val isPublic = state.chatView == ChatView.PUBLIC
    val title = if (isPublic) "# ${state.currentRoom}" else vm.resolveDisplayName(state.currentChatTarget ?: "")

    LaunchedEffect(messages.size, state.currentRoom, state.currentChatTarget) {
        if (messages.isNotEmpty()) {
            delay(50)
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(PopoBg)) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(PopoCard)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { vm.showChats() }) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back to chats",
                    tint = PopoSubText
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = PopoText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = state.connectionText,
                    color = PopoSubText,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
            var menuOpen by remember { mutableStateOf(false) }
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "More", tint = PopoSubText)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Export Chat") },
                    onClick = { menuOpen = false; vm.showDialog(AppDialog.ExportFormat) }
                )
                DropdownMenuItem(
                    text = { Text("Clear History") },
                    onClick = { menuOpen = false; vm.clearConversation() }
                )
                if (isPublic && state.currentRoom != com.popo.chat.mqtt.MqttManager.DEFAULT_ROOM) {
                    DropdownMenuItem(
                        text = { Text("Leave Room") },
                        onClick = { menuOpen = false; vm.leaveRoom(state.currentRoom) }
                    )
                }
            }
        }

        // Messages
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            if (messages.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                        Text("No messages yet", color = PopoSubText)
                    }
                }
            }
            items(messages.size) { i ->
                val msg = messages[i]
                val isSelf = vm.isSelf(msg)
                val colorHash = if (msg.senderCard.isNotBlank()) vm.resolveAvatarColor(msg.senderCard) else 7L
                val known = msg.senderCard.isNotBlank() && vm.isKnownContact(msg.senderCard)
                ChatMessageItem(
                    msg = msg,
                    isSelf = isSelf,
                    displayName = if (isSelf) state.profile?.let { "${it.nickname} [#${it.tag}]" } ?: "You"
                        else vm.resolveMsgDisplayName(msg),
                    colorHash = colorHash,
                    isKnownContact = known,
                    onAddContact = {
                        vm.addFromPublicMsg(msg.senderCard, msg.senderName, msg.senderTag)
                    },
                    onSendPrivate = {
                        // Public messages omit senderInbox, so resolve the contact by card.
                        vm.openChatByCard(msg.senderCard)
                    }
                )
            }
        }

        // Input bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(PopoCard)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Type a message...", color = PopoSubText) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = PopoBg,
                    unfocusedContainerColor = PopoBg,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = PopoPrimary,
                    focusedTextColor = PopoText,
                    unfocusedTextColor = PopoText
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = {
                    if (input.isNotBlank()) {
                        vm.sendMessage(input)
                        input = ""
                    }
                },
                modifier = Modifier
                    .background(PopoPrimary, RoundedCornerShape(10.dp))
                    .size(44.dp)
            ) {
                Text("Send", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
        }
    }
}
