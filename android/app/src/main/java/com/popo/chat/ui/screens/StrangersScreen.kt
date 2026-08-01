package com.popo.chat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.popo.chat.data.MessageEntity
import com.popo.chat.ui.AppViewModel
import com.popo.chat.ui.View
import com.popo.chat.ui.components.ChatMessageItem
import com.popo.chat.ui.components.formatTime
import com.popo.chat.ui.theme.PopoBg
import com.popo.chat.ui.theme.PopoCard
import com.popo.chat.ui.theme.PopoPrimary
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText

@Composable
fun StrangersScreen(vm: AppViewModel, state: com.popo.chat.ui.UiState) {
    Column(modifier = Modifier.fillMaxSize().background(PopoBg)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(PopoCard)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { vm.switchView(View.CONTACTS) }) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = PopoSubText)
            }
            Text("Strangers", color = PopoText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(" (${state.strangers.size})", color = PopoSubText, fontSize = 14.sp)
        }

        if (state.strangers.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No strangers yet.\nMessages from people outside your contacts land here.", color = PopoSubText, fontSize = 13.sp)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(state.strangers, key = { it.msgId }) { m ->
                    StrangerRow(vm, m)
                }
            }
        }
    }
}

@Composable
private fun StrangerRow(vm: AppViewModel, m: MessageEntity) {
    val name = vm.resolveMsgDisplayName(m)
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = PopoText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(formatTime(m.timestamp), color = PopoSubText, fontSize = 11.sp)
        }
        Text(m.content, color = PopoSubText, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ActionChip("Reply", Icons.Default.MarkEmailRead, { vm.replyToStranger(m) })
            ActionChip("+ Add", Icons.Default.PersonAdd, { vm.addStrangerContact(m) })
            ActionChip("Ignore", Icons.Default.Clear, { vm.ignoreStranger(m.msgId) })
        }
    }
}

@Composable
private fun ActionChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .padding(end = 8.dp)
            .background(PopoCard, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = PopoPrimary, modifier = Modifier.padding(end = 4.dp))
        Text(label, color = PopoText, fontSize = 12.sp)
    }
}
