package com.popo.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.popo.chat.mqtt.MqttManager
import com.popo.chat.ui.components.Avatar
import com.popo.chat.ui.components.SectionLabel
import com.popo.chat.ui.components.UnreadBadge
import com.popo.chat.ui.components.formatTime
import com.popo.chat.ui.dialogs.DialogHost
import com.popo.chat.ui.screens.ChatScreen
import com.popo.chat.ui.screens.ContactsScreen
import com.popo.chat.ui.screens.SettingsScreen
import com.popo.chat.ui.screens.StrangersScreen
import com.popo.chat.ui.theme.PopoBg
import com.popo.chat.ui.theme.PopoBorder
import com.popo.chat.ui.theme.PopoCard
import com.popo.chat.ui.theme.PopoPrimary
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText
import kotlinx.coroutines.launch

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

@Composable
private fun MainScreen(vm: AppViewModel, state: UiState, messages: List<com.popo.chat.data.MessageEntity>) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            Sidebar(
                vm = vm,
                state = state,
                onClose = { scope.launch { drawerState.close() } }
            )
        }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // iOS-style Settings sub-pages render their own full nav bar, so the
            // global top bar is hidden while one is pushed.
            val hideTopBar = state.view == View.SETTINGS && state.settingsPage != null
            if (!hideTopBar) {
                // Top bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PopoCard)
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { scope.launch { drawerState.open() } }) {
                        Icon(Icons.Default.Menu, contentDescription = "Menu", tint = PopoText)
                    }
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (state.connected) Color(0xFF22C55E) else if (state.connecting) Color(0xFFF59E0B) else Color(0xFFEF4444))
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text("Popo", color = PopoText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(
                            state.connectionText,
                            color = PopoSubText,
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                    }
                }
            }

            // Content
            when (state.view) {
                View.PUBLIC -> ChatScreen(vm, state, messages)
                View.PRIVATE -> ChatScreen(vm, state, messages)
                View.CONTACTS -> ContactsScreen(vm, state)
                View.SETTINGS -> SettingsScreen(vm, state)
                View.STRANGERS -> StrangersScreen(vm, state)
            }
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

@Composable
private fun Sidebar(vm: AppViewModel, state: UiState, onClose: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(300.dp)
            .background(PopoBg)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 16.dp)
    ) {
        // Identity
        state.profile?.let { p ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { vm.showSettings(); onClose() }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Avatar(p.nickname, p.cardUuid.hashCode().toLong(), size = 44)
                Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("${p.nickname} [#${p.tag}]", color = PopoText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("Your public identity", color = PopoSubText, fontSize = 11.sp)
                }
            }
        }

        // Connection status
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (state.connected) Color(0xFF22C55E) else if (state.connecting) Color(0xFFF59E0B) else Color(0xFFEF4444))
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                if (state.connected) "Connected" else if (state.connecting) "Connecting..." else "Disconnected",
                color = PopoSubText,
                fontSize = 12.sp
            )
        }

        SectionLabel("ROOMS")
        state.rooms.forEach { room ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { vm.switchRoom(room); onClose() }
                    .background(if (state.view == View.PUBLIC && state.currentRoom == room) PopoCard else Color.Transparent)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Tag, contentDescription = null, tint = if (state.view == View.PUBLIC && state.currentRoom == room) PopoPrimary else PopoSubText, modifier = Modifier.size(18.dp))
                Text(
                    "# $room",
                    color = if (state.view == View.PUBLIC && state.currentRoom == room) PopoText else PopoSubText,
                    fontSize = 14.sp,
                    fontWeight = if (state.view == View.PUBLIC && state.currentRoom == room) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.weight(1f).padding(start = 12.dp)
                )
                if (room != MqttManager.DEFAULT_ROOM) UnreadBadge(vm.getUnread(vm.conversationKey("public", room)))
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { vm.showDialog(AppDialog.CreateRoom); onClose() }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Add, contentDescription = null, tint = PopoPrimary, modifier = Modifier.size(18.dp))
            Text("New room", color = PopoPrimary, fontSize = 14.sp, modifier = Modifier.padding(start = 12.dp))
        }

        SectionLabel("CHAT")
        SidebarItem("Contacts", Icons.Default.People, View.CONTACTS, state, vm, onClose)
        SidebarItem("Strangers", Icons.Default.People, View.STRANGERS, state, vm, onClose, badge = state.strangers.size)
        SidebarItem("Settings", Icons.Default.Settings, View.SETTINGS, state, vm, onClose)

        Spacer(modifier = Modifier.height(20.dp))
        Text(
            "Popo v1.0 · decentralized MQTT chat",
            color = PopoSubText,
            fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
}

@Composable
private fun SidebarItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    view: View,
    state: UiState,
    vm: AppViewModel,
    onClose: () -> Unit,
    badge: Int = 0
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { vm.switchView(view); onClose() }
            .background(if (state.view == view) PopoCard else Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (state.view == view) PopoPrimary else PopoSubText, modifier = Modifier.size(18.dp))
        Text(
            label,
            color = if (state.view == view) PopoText else PopoSubText,
            fontSize = 14.sp,
            fontWeight = if (state.view == view) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f).padding(start = 12.dp)
        )
        UnreadBadge(badge)
    }
}
