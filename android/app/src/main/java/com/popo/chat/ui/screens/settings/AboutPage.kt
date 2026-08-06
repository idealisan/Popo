package com.popo.chat.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.popo.chat.ui.AppViewModel
import com.popo.chat.ui.UiState
import com.popo.chat.ui.components.SettingsDivider
import com.popo.chat.ui.components.SettingsGroup
import com.popo.chat.ui.components.SettingsGroupHeader
import com.popo.chat.ui.components.SettingsNavBar
import com.popo.chat.ui.components.SettingsRow
import com.popo.chat.ui.theme.PopoBg
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText

/** About sub-page: branding, version, protocol and privacy details. */
@Composable
fun AboutPage(vm: AppViewModel, state: UiState) {
    Column(modifier = Modifier.fillMaxSize().background(PopoBg)) {
        SettingsNavBar("About", onBack = { vm.closeSettingsPage() })
        LazyColumn {
            item {
                SettingsGroupHeader("About")
            }
            item {
                SettingsGroup {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Popo", color = PopoText, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                        Text("v1.0.0", color = PopoSubText, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                        Text(
                            "Decentralized chat over MQTT.",
                            color = PopoSubText,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 16.dp)
                        )
                        Text("No backend. No accounts.", color = PopoSubText, fontSize = 13.sp)
                    }
                }
            }
            item {
                SettingsGroupHeader("Details")
            }
            item {
                SettingsGroup {
                    SettingsRow("Version", value = "1.0.0", enabled = false)
                    SettingsDivider()
                    SettingsRow("Protocol", subtitle = "MQTT 5.0 over WebSocket / TCP", enabled = false)
                    SettingsDivider()
                    SettingsRow("Security", subtitle = "RSA-OAEP (SHA-256) card exchange", enabled = false)
                }
            }
            item {
                SettingsGroupHeader("Privacy")
            }
            item {
                SettingsGroup {
                    SettingsRow(
                        title = "Your identity stays on device",
                        subtitle = "Keys never leave this device",
                        enabled = false
                    )
                }
            }
        }
    }
}
