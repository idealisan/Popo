package com.popo.chat.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.popo.chat.data.MqttServer
import com.popo.chat.ui.AppViewModel
import com.popo.chat.ui.UiState
import com.popo.chat.ui.components.SettingsDivider
import com.popo.chat.ui.components.SettingsGroup
import com.popo.chat.ui.components.SettingsGroupHeader
import com.popo.chat.ui.components.SettingsNavBar
import com.popo.chat.ui.components.SettingsRow
import com.popo.chat.ui.components.SettingsSwitchRow
import com.popo.chat.ui.theme.PopoBg
import com.popo.chat.ui.theme.PopoDanger
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText

/** Servers sub-page: switch the active broker, delete servers, add a new one. */
@Composable
fun ServersPage(vm: AppViewModel, state: UiState) {
    var showAdd by remember { mutableStateOf(false) }
    var serverToDelete by remember { mutableStateOf<MqttServer?>(null) }
    Column(modifier = Modifier.fillMaxSize().background(PopoBg)) {
        SettingsNavBar("MQTT Servers", onBack = { vm.closeSettingsPage() })
        LazyColumn {
            item {
                SettingsGroupHeader("Servers")
            }
            item {
                SettingsGroup {
                    state.servers.forEachIndexed { i, s ->
                        SettingsSwitchRow(
                            title = s.name,
                            subtitle = s.url,
                            checked = s.active,
                            onCheckedChange = { vm.switchServer(s.id) },
                            trailing = {
                                if (state.servers.size > 1) {
                                    Text(
                                        text = "Delete",
                                        color = PopoDanger,
                                        fontSize = 13.sp,
                                        modifier = Modifier.clickable { serverToDelete = s }
                                    )
                                }
                            }
                        )
                        if (i < state.servers.size - 1) SettingsDivider()
                    }
                }
            }
            item {
                SettingsGroupHeader("Add")
            }
            item {
                SettingsGroup {
                    SettingsRow(
                        title = "Add Server",
                        subtitle = "tcp:// ssl:// ws:// wss://",
                        showChevron = true,
                        onClick = { showAdd = true }
                    )
                }
            }
        }
    }

    if (showAdd) {
        AddServerDialog(vm) { showAdd = false }
    }
    serverToDelete?.let { s ->
        AlertDialog(
            onDismissRequest = { serverToDelete = null },
            title = { Text("Delete server?", color = PopoText) },
            text = { Text("Remove ${s.name} from your server list?", color = PopoText) },
            confirmButton = {
                TextButton(onClick = { vm.removeServer(s.id); serverToDelete = null }) {
                    Text("Delete", color = PopoDanger)
                }
            },
            dismissButton = {
                TextButton(onClick = { serverToDelete = null }) { Text("Cancel", color = Color(0xFF94A3B8)) }
            },
            containerColor = Color(0xFF1E293B)
        )
    }
}

@Composable
private fun AddServerDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add MQTT Server", color = PopoText) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name", color = PopoSubText) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL (tcp:// ssl:// ws:// wss://)", color = PopoSubText) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.addServer(name, url); onDismiss() }) {
                Text("Add", color = Color(0xFF3B82F6))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = Color(0xFF94A3B8)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}
