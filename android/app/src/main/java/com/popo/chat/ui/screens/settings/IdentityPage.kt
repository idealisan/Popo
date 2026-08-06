package com.popo.chat.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.popo.chat.ui.AppViewModel
import com.popo.chat.ui.UiState
import com.popo.chat.ui.components.SettingsDivider
import com.popo.chat.ui.components.SettingsGroup
import com.popo.chat.ui.components.SettingsGroupHeader
import com.popo.chat.ui.components.SettingsNavBar
import com.popo.chat.ui.components.SettingsRow
import com.popo.chat.ui.theme.PopoBg
import com.popo.chat.ui.theme.PopoDanger
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText

/** Identity sub-page: export / import / reset keys. Reset requires Alert confirmation. */
@Composable
fun IdentityPage(vm: AppViewModel, state: UiState) {
    var showImport by remember { mutableStateOf(false) }
    var showReset by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().background(PopoBg)) {
        SettingsNavBar("Identity", onBack = { vm.closeSettingsPage() })
        LazyColumn {
            item {
                SettingsGroupHeader("Identity & Keys")
            }
            item {
                SettingsGroup {
                    SettingsRow(
                        title = "Export Identity",
                        subtitle = "Share your profile as JSON",
                        onClick = { vm.exportIdentity() }
                    )
                    SettingsDivider()
                    SettingsRow(
                        title = "Import Identity",
                        subtitle = "Restore from a JSON backup",
                        showChevron = true,
                        onClick = { showImport = true }
                    )
                }
            }
            item {
                SettingsGroupHeader("Danger Zone")
            }
            item {
                SettingsGroup {
                    SettingsRow(
                        title = "Reset Identity",
                        subtitle = "Wipe keys, contacts and history",
                        icon = Icons.Default.Delete,
                        iconTint = PopoDanger,
                        onClick = { showReset = true }
                    )
                }
            }
        }
    }

    if (showImport) {
        ImportIdentityDialog(vm) { showImport = false }
    }
    if (showReset) {
        ResetIdentityDialog(vm) { showReset = false }
    }
}

@Composable
private fun ImportIdentityDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    var json by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import Identity", color = PopoText) },
        text = {
            OutlinedTextField(
                value = json,
                onValueChange = { json = it },
                label = { Text("Paste identity JSON", color = PopoSubText) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace)
            )
        },
        confirmButton = {
            TextButton(onClick = { vm.importIdentity(json); onDismiss() }) {
                Text("Import", color = Color(0xFF3B82F6))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = Color(0xFF94A3B8)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}

@Composable
private fun ResetIdentityDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reset Identity?", color = PopoText) },
        text = {
            Text(
                "Your keys, contacts and history will be wiped and a fresh identity generated. This cannot be undone.",
                color = PopoText
            )
        },
        confirmButton = {
            TextButton(onClick = { vm.resetIdentity(); onDismiss() }) {
                Text("Reset", color = PopoDanger)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = Color(0xFF94A3B8)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}
