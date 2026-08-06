package com.popo.chat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.popo.chat.data.Contact
import com.popo.chat.ui.AppDialog
import com.popo.chat.ui.AppViewModel
import com.popo.chat.ui.components.Avatar
import com.popo.chat.ui.components.SectionLabel
import com.popo.chat.ui.components.UnreadBadge
import com.popo.chat.ui.theme.PopoBg
import com.popo.chat.ui.theme.PopoCard
import com.popo.chat.ui.theme.PopoPrimary
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText

@Composable
fun ContactsScreen(vm: AppViewModel, state: com.popo.chat.ui.UiState) {
    var query by remember { mutableStateOf("") }
    val filtered = state.contacts.filter { it.inboxUuid.isNotBlank() }.filter { c ->
        query.isBlank() || c.displayName.contains(query, ignoreCase = true) ||
            c.tag.contains(query, ignoreCase = true) || c.cardUuid.contains(query, ignoreCase = true)
    }

    Column(modifier = Modifier.fillMaxSize().background(PopoBg)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(PopoCard)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Contacts", color = PopoText, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { vm.showDialog(AppDialog.ImportContacts) }) {
                Icon(Icons.Default.Add, contentDescription = "Import Contacts", tint = PopoSubText)
            }
            IconButton(onClick = { vm.showDialog(AppDialog.Identity) }) {
                Icon(Icons.Default.Key, contentDescription = "Identity", tint = PopoSubText)
            }
        }

        TextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            placeholder = { Text("Search contacts...", color = PopoSubText) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = PopoSubText) },
            singleLine = true,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = PopoCard,
                unfocusedContainerColor = PopoCard,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                cursorColor = PopoPrimary,
                focusedTextColor = PopoText,
                unfocusedTextColor = PopoText
            )
        )

        LazyColumn(modifier = Modifier.weight(1f)) {
            if (state.incomingRequests.isNotEmpty()) {
                item {
                    SectionLabel("CARD REQUESTS")
                }
                items(state.incomingRequests.size) { i ->
                    val r = state.incomingRequests[i]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.showDialog(AppDialog.CardRequest(r)) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Avatar(r.fromName, r.fromName.hashCode().toLong(), size = 36)
                        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                            Text("${r.fromName} [#${r.fromTag}]", color = PopoText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("wants to connect", color = PopoSubText, fontSize = 12.sp)
                        }
                        Text("View", color = PopoPrimary, fontSize = 13.sp)
                    }
                }
            }

            item {
                SectionLabel("STRANGERS", action = {
                    Text(
                        text = "See all",
                        color = PopoPrimary,
                        fontSize = 12.sp,
                        modifier = Modifier.clickable { vm.showStrangers() }
                    )
                })
            }
            item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.showStrangers() }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Person, contentDescription = null, tint = PopoSubText, modifier = Modifier.size(22.dp))
                    Text("Strangers", color = PopoText, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(start = 12.dp))
                    UnreadBadge(state.strangers.size)
                }
            }

            item {
                SectionLabel("PEOPLE (${state.contacts.size})")
            }
            items(filtered, key = { it.inboxUuid }) { c ->
                ContactRow(vm, c)
            }
            if (filtered.isEmpty() && state.contacts.isEmpty()) {
                item {
                    Text(
                        "No contacts yet. Find a card in a public room and tap \"+ Add Contact\".",
                        color = PopoSubText,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ContactRow(vm: AppViewModel, c: Contact) {
    var menuOpen by remember { mutableStateOf(false) }
    val unread = vm.unreadFor(c.inboxUuid)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { vm.openChat(c.inboxUuid) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            Avatar(c.displayName, c.cardUuid.hashCode().toLong(), size = 42)
            if (vm.isOnline(c.inboxUuid)) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF22C55E))
                        .align(Alignment.BottomEnd)
                )
            }
        }
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    c.displayName,
                    color = PopoText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (c.isBlocked) {
                    Text("BLOCKED", color = Color(0xFFEF4444), fontSize = 10.sp, modifier = Modifier.padding(start = 6.dp))
                }
            }
            val last = c.lastMessage?.take(40) ?: c.tag
            Text(last, color = PopoSubText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        UnreadBadge(unread)
        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Default.MoreVert, contentDescription = "Options", tint = PopoSubText, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(text = { Text("Remark") }, onClick = { menuOpen = false; vm.showDialog(AppDialog.Remark(c)) })
            DropdownMenuItem(
                text = { Text(if (c.isBlocked) "Unblock" else "Block") },
                onClick = { menuOpen = false; vm.toggleBlock(c.inboxUuid) }
            )
            DropdownMenuItem(text = { Text("Delete Contact") }, onClick = { menuOpen = false; vm.showDialog(AppDialog.DeleteContact(c)) })
        }
    }
}
