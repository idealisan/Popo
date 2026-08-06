package com.popo.chat.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import com.popo.chat.ui.SettingsPage
import com.popo.chat.ui.UiState
import com.popo.chat.ui.components.Avatar
import com.popo.chat.ui.components.SettingsGroup
import com.popo.chat.ui.components.SettingsGroupHeader
import com.popo.chat.ui.components.SettingsRow
import com.popo.chat.ui.screens.settings.AboutPage
import com.popo.chat.ui.screens.settings.DataPage
import com.popo.chat.ui.screens.settings.IdentityPage
import com.popo.chat.ui.screens.settings.ProfilePage
import com.popo.chat.ui.screens.settings.ServersPage
import com.popo.chat.ui.theme.PopoBg
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText

/**
 * iOS-style Settings screen. The main page is a grouped list of entry rows;
 * each group pushes a sub-page (Profile / Identity / Servers / Data / About)
 * via `state.settingsPage`. System back closes a sub-page.
 */
@Composable
fun SettingsScreen(vm: AppViewModel, state: UiState) {
    BackHandler(enabled = state.settingsPage != null) { vm.closeSettingsPage() }
    when (state.settingsPage) {
        null -> SettingsMain(vm, state)
        SettingsPage.PROFILE -> ProfilePage(vm, state)
        SettingsPage.IDENTITY -> IdentityPage(vm, state)
        SettingsPage.SERVERS -> ServersPage(vm, state)
        SettingsPage.DATA -> DataPage(vm, state)
        SettingsPage.ABOUT -> AboutPage(vm, state)
    }
}

@Composable
private fun SettingsMain(vm: AppViewModel, state: UiState) {
    val p = state.profile
    val activeServer = state.servers.firstOrNull { it.active }
    LazyColumn(modifier = Modifier.fillMaxSize().background(PopoBg)) {
        item {
            SettingsGroupHeader("Profile")
        }
        item {
            SettingsGroup {
                if (p != null) {
                    SettingsRow(
                        title = "${p.nickname} [#${p.tag}]",
                        subtitle = "Your public identity",
                        leading = { Avatar(p.nickname, p.cardUuid.hashCode().toLong(), size = 36) },
                        showChevron = true,
                        onClick = { vm.openSettingsPage(SettingsPage.PROFILE) }
                    )
                }
            }
        }

        item {
            SettingsGroupHeader("Identity")
        }
        item {
            SettingsGroup {
                SettingsRow(
                    title = "Identity & Keys",
                    subtitle = "Export, import or reset your keys",
                    value = p?.tag,
                    showChevron = true,
                    onClick = { vm.openSettingsPage(SettingsPage.IDENTITY) }
                )
            }
        }

        item {
            SettingsGroupHeader("Servers")
        }
        item {
            SettingsGroup {
                SettingsRow(
                    title = "MQTT Servers",
                    subtitle = "Broker connection configuration",
                    value = activeServer?.name ?: "None",
                    showChevron = true,
                    onClick = { vm.openSettingsPage(SettingsPage.SERVERS) }
                )
            }
        }

        item {
            SettingsGroupHeader("Data")
        }
        item {
            SettingsGroup {
                SettingsRow(
                    title = "Message Data",
                    subtitle = "Export, search and clear messages",
                    showChevron = true,
                    onClick = { vm.openSettingsPage(SettingsPage.DATA) }
                )
            }
        }

        item {
            SettingsGroupHeader("About")
        }
        item {
            SettingsGroup {
                SettingsRow(
                    title = "About Popo",
                    subtitle = "Version, protocol and privacy",
                    value = "v1.0.0",
                    showChevron = true,
                    onClick = { vm.openSettingsPage(SettingsPage.ABOUT) }
                )
            }
        }

        item {
            Spacer(Modifier.height(24.dp))
        }
    }
}
