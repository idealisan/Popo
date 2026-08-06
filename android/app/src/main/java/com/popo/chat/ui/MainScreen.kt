package com.popo.chat.ui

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.popo.chat.ui.dialogs.DialogHost
import com.popo.chat.ui.screens.ChatListScreen
import com.popo.chat.ui.screens.ChatScreen
import com.popo.chat.ui.screens.ContactsScreen
import com.popo.chat.ui.screens.SettingsScreen
import com.popo.chat.ui.screens.StrangersScreen
import com.popo.chat.ui.theme.PopoBg
import com.popo.chat.ui.theme.PopoCard
import com.popo.chat.ui.theme.PopoPrimary
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText

@Composable
fun PopoApp() {
    val vm: AppViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val state by vm.state.collectAsState()
    val messages by vm.messages.collectAsState()
    val toasts by vm.toasts.collectAsState()
    val dialog by vm.dialog.collectAsState()

    Box(modifier = Modifier.fillMaxSize().background(PopoBg)) {
        MainScreen(vm, state, messages)

        // Toast overlay
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
        ) {
            toasts.forEach { t ->
                ToastPill(t, onDismiss = { vm.dismissToast(t.id) })
            }
        }

        DialogHost(vm, dialog)
    }
}

/**
 * Root scaffold: bottom tab bar (Chat / Contacts / Settings) with the active
 * tab's screen above it. Uses the platform Material NavigationBar component.
 */
@Composable
private fun MainScreen(vm: AppViewModel, state: UiState, messages: List<com.popo.chat.data.MessageEntity>) {
    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f)) {
            when (state.view) {
                View.CHAT -> when (state.chatView) {
                    ChatView.CHATS -> ChatListScreen(vm, state)
                    ChatView.PUBLIC, ChatView.PRIVATE -> ChatScreen(vm, state, messages)
                }
                View.CONTACTS -> if (state.showStrangers) StrangersScreen(vm, state) else ContactsScreen(vm, state)
                View.SETTINGS -> SettingsScreen(vm, state)
            }
        }

        // Platform bottom tab navigation (Material3 NavigationBar).
        // NavigationBarItem is a RowScope extension, so items are declared inline.
        val navColors = androidx.compose.material3.NavigationBarItemDefaults.colors(
            selectedIconColor = PopoPrimary,
            selectedTextColor = PopoPrimary,
            indicatorColor = PopoPrimary.copy(alpha = 0.12f),
            unselectedIconColor = PopoSubText,
            unselectedTextColor = PopoSubText
        )
        NavigationBar(containerColor = PopoCard) {
            NavigationBarItem(
                selected = state.view == View.CHAT,
                onClick = { vm.onTabSelected(View.CHAT) },
                icon = {
                    Icon(Icons.Filled.Chat, contentDescription = "Chat", tint = if (state.view == View.CHAT) PopoPrimary else PopoSubText)
                },
                label = {
                    Text("Chat", color = if (state.view == View.CHAT) PopoPrimary else PopoSubText, fontSize = 11.sp)
                },
                colors = navColors
            )
            NavigationBarItem(
                selected = state.view == View.CONTACTS,
                onClick = { vm.onTabSelected(View.CONTACTS) },
                icon = {
                    Icon(Icons.Filled.People, contentDescription = "Contacts", tint = if (state.view == View.CONTACTS) PopoPrimary else PopoSubText)
                },
                label = {
                    Text("Contacts", color = if (state.view == View.CONTACTS) PopoPrimary else PopoSubText, fontSize = 11.sp)
                },
                colors = navColors
            )
            NavigationBarItem(
                selected = state.view == View.SETTINGS,
                onClick = { vm.onTabSelected(View.SETTINGS) },
                icon = {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = if (state.view == View.SETTINGS) PopoPrimary else PopoSubText)
                },
                label = {
                    Text("Settings", color = if (state.view == View.SETTINGS) PopoPrimary else PopoSubText, fontSize = 11.sp)
                },
                colors = navColors
            )
        }
    }
}

@Composable
private fun ToastPill(t: com.popo.chat.data.ToastMsg, onDismiss: () -> Unit) {
    val color = when (t.type) {
        "error" -> Color(0xFFEF4444)
        "success" -> Color(0xFF22C55E)
        "warning" -> Color(0xFFF59E0B)
        else -> PopoPrimary
    }
    Row(
        modifier = Modifier
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(PopoCard.copy(alpha = 0.97f))
            .clickable { onDismiss() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(modifier = Modifier.width(8.dp))
        Text(t.message, color = PopoText, fontSize = 13.sp)
    }
}
