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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.popo.chat.ui.AppDialog
import com.popo.chat.ui.AppViewModel
import com.popo.chat.ui.UiState
import com.popo.chat.ui.components.Avatar
import com.popo.chat.ui.components.SectionLabel
import com.popo.chat.ui.theme.PopoBg
import com.popo.chat.ui.theme.PopoBorder
import com.popo.chat.ui.theme.PopoCard
import com.popo.chat.ui.theme.PopoPrimary
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText

@Composable
fun SettingsScreen(vm: AppViewModel, state: UiState) {
    var nickname by remember { mutableStateOf(state.profile?.nickname ?: "") }
    var searchQuery by remember { mutableStateOf("") }
    var convOnly by remember { mutableStateOf(true) }
    val profile = state.profile

    Column(modifier = Modifier.fillMaxSize().background(PopoBg)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(PopoCard)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Settings", color = PopoText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }

        LazyColumn(modifier = Modifier.weight(1f)) {
            item {
                SectionLabel("PROFILE")
            }
            if (profile != null) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Avatar(profile.nickname, profile.cardUuid.hashCode().toLong(), size = 44)
                        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(
                                text = "${profile.nickname} [#${profile.tag}]",
                                color = PopoText,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text("card: ${profile.cardUuid.take(8)}...", color = PopoSubText, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
            item {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        value = nickname,
                        onValueChange = { nickname = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Nickname", color = PopoSubText) },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = PopoCard,
                            unfocusedContainerColor = PopoCard,
                            focusedIndicatorColor = PopoPrimary,
                            unfocusedIndicatorColor = PopoBorder,
                            cursorColor = PopoPrimary,
                            focusedTextColor = PopoText,
                            unfocusedTextColor = PopoText
                        )
                    )
                    IconButton(onClick = { vm.updateNickname(nickname) }) {
                        Icon(Icons.Default.Edit, contentDescription = "Save", tint = PopoPrimary)
                    }
                }
            }

            item {
                SectionLabel("IDENTITY")
            }
            item {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    SettingsButton("Export", Icons.Default.Share, { vm.exportIdentity() })
                    SettingsButton("Import", Icons.Default.ExitToApp, { vm.showDialog(AppDialog.ImportIdentity) })
                    SettingsButton("Reset", Icons.Default.Delete, { vm.showDialog(AppDialog.ResetIdentity) })
                }
            }

            item {
                SectionLabel("MQTT SERVERS")
            }
            items(state.servers.size) { i ->
                val s = state.servers[i]
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { vm.switchServer(s.id) }.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Switch(
                        checked = s.active,
                        onCheckedChange = { vm.switchServer(s.id) },
                        modifier = Modifier.size(44.dp)
                    )
                    Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(s.name, color = PopoText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(s.url, color = PopoSubText, fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
                    }
                    IconButton(onClick = { vm.removeServer(s.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove", tint = PopoSubText)
                    }
                }
            }
            item {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    SettingsButton("Add Server", Icons.Default.Add, { vm.showDialog(AppDialog.AddServer) })
                }
            }

            item {
                SectionLabel("DATA")
            }
            item {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Search messages...", color = PopoSubText) },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = PopoCard,
                            unfocusedContainerColor = PopoCard,
                            focusedIndicatorColor = PopoPrimary,
                            unfocusedIndicatorColor = PopoBorder,
                            cursorColor = PopoPrimary,
                            focusedTextColor = PopoText,
                            unfocusedTextColor = PopoText
                        )
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = convOnly, onCheckedChange = { convOnly = it }, modifier = Modifier.size(32.dp))
                        Text("This chat", color = PopoSubText, fontSize = 12.sp)
                    }
                    IconButton(onClick = { vm.searchChat(searchQuery, convOnly); vm.showSearchResults() }) {
                        Icon(Icons.Default.Search, contentDescription = "Search", tint = PopoPrimary)
                    }
                }
            }
            item {
                Text(
                    "Search results appear as a modal overlay. Clear the query to dismiss.",
                    color = PopoSubText,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            item {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    SettingsButton("Export Current Chat", Icons.Default.Share, { vm.exportChat("md") })
                }
            }

            item {
                SectionLabel("ABOUT")
            }
            item {
                Text(
                    "Popo - decentralized chat over MQTT. No backend, no accounts.\nVersion 1.0",
                    color = PopoSubText,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingsButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .padding(end = 12.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(PopoCard)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = PopoPrimary, modifier = Modifier.size(16.dp))
        Text(label, color = PopoText, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
    }
}
