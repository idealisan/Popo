package com.popo.chat.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.popo.chat.ui.AppViewModel
import com.popo.chat.ui.UiState
import com.popo.chat.ui.components.Avatar
import com.popo.chat.ui.components.SettingsDivider
import com.popo.chat.ui.components.SettingsGroup
import com.popo.chat.ui.components.SettingsGroupHeader
import com.popo.chat.ui.components.SettingsNavBar
import com.popo.chat.ui.components.SettingsRow
import com.popo.chat.ui.theme.PopoBg
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText

/** Profile sub-page: avatar + nickname, edit nickname, read-only identifiers. */
@Composable
fun ProfilePage(vm: AppViewModel, state: UiState) {
    val p = state.profile
    var showNicknameDialog by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().background(PopoBg)) {
        SettingsNavBar("Profile", onBack = { vm.closeSettingsPage() })
        LazyColumn {
            item {
                SettingsGroupHeader("Profile")
            }
            if (p != null) {
                item {
                    SettingsGroup {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Avatar(p.nickname, p.cardUuid.hashCode().toLong(), size = 60)
                            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                                Text(
                                    text = "${p.nickname} [#${p.tag}]",
                                    color = PopoText,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text("Your public identity", color = PopoSubText, fontSize = 12.sp)
                            }
                        }
                    }
                }
                item {
                    SettingsGroupHeader("Edit")
                }
                item {
                    SettingsGroup {
                        SettingsRow(
                            title = "Nickname",
                            value = p.nickname,
                            showChevron = true,
                            onClick = { showNicknameDialog = true }
                        )
                        SettingsDivider()
                        SettingsRow("Fingerprint", value = "#${p.tag}", enabled = false)
                    }
                }
                item {
                    SettingsGroupHeader("Identifiers")
                }
                item {
                    SettingsGroup {
                        SettingsRow("Card ID", subtitle = p.cardUuid, subtitleMonospace = true, enabled = false)
                        SettingsDivider()
                        SettingsRow("Inbox ID", subtitle = p.inboxUuid, subtitleMonospace = true, enabled = false)
                        SettingsDivider()
                        SettingsRow("Client ID", subtitle = p.clientId, subtitleMonospace = true, enabled = false)
                    }
                }
            }
        }
    }

    if (showNicknameDialog && p != null) {
        NicknameDialog(vm, current = p.nickname, onDismiss = { showNicknameDialog = false })
    }
}

@Composable
private fun NicknameDialog(vm: AppViewModel, current: String, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nickname", color = PopoText) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("2-20 characters", color = PopoSubText) }
            )
        },
        confirmButton = {
            TextButton(onClick = { vm.updateNickname(name); onDismiss() }) {
                Text("Save", color = Color(0xFF3B82F6))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = Color(0xFF94A3B8)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}
