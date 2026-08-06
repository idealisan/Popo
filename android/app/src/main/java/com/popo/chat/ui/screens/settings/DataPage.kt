package com.popo.chat.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.popo.chat.ui.AppViewModel
import com.popo.chat.ui.UiState
import com.popo.chat.ui.components.SettingsGroup
import com.popo.chat.ui.components.SettingsGroupHeader
import com.popo.chat.ui.components.SettingsNavBar
import com.popo.chat.ui.components.SettingsRow
import com.popo.chat.ui.theme.PopoBg
import com.popo.chat.ui.theme.PopoDanger
import com.popo.chat.ui.theme.PopoSubText
import com.popo.chat.ui.theme.PopoText

/** Data sub-page: export (format chooser), search (with scope), clear (Alert confirm). */
@Composable
fun DataPage(vm: AppViewModel, state: UiState) {
    var showFormat by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showClear by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().background(PopoBg)) {
        SettingsNavBar("Message Data", onBack = { vm.closeSettingsPage() })
        LazyColumn {
            item {
                SettingsGroupHeader("Export")
            }
            item {
                SettingsGroup {
                    SettingsRow(
                        title = "Export Current Chat",
                        subtitle = "JSON / HTML / Markdown",
                        showChevron = true,
                        onClick = { showFormat = true }
                    )
                }
            }
            item {
                SettingsGroupHeader("Search")
            }
            item {
                SettingsGroup {
                    SettingsRow(
                        title = "Search Messages",
                        subtitle = "Search this chat or all messages",
                        showChevron = true,
                        onClick = { showSearch = true }
                    )
                }
            }
            item {
                SettingsGroupHeader("Manage")
            }
            item {
                SettingsGroup {
                    SettingsRow(
                        title = "Clear Current Chat",
                        subtitle = "Delete all messages in this conversation",
                        icon = Icons.Default.Delete,
                        iconTint = PopoDanger,
                        onClick = { showClear = true }
                    )
                }
            }
        }
    }

    if (showFormat) {
        ExportFormatDialog(vm) { showFormat = false }
    }
    if (showSearch) {
        SearchDialog(vm) { showSearch = false }
    }
    if (showClear) {
        ClearChatDialog(vm) { showClear = false }
    }
}

@Composable
private fun ExportFormatDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export conversation", color = PopoText) },
        text = {
            Column {
                listOf("json" to "JSON", "html" to "HTML", "md" to "Markdown").forEach { (fmt, label) ->
                    TextButton(
                        onClick = { vm.exportChat(fmt); onDismiss() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(label, color = Color(0xFF3B82F6), modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = Color(0xFF94A3B8)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}

@Composable
private fun SearchDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var conversationOnly by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search Messages", color = PopoText) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Query", color = PopoSubText) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = conversationOnly,
                        onCheckedChange = { conversationOnly = it }
                    )
                    Text("Current chat only", color = PopoText, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    vm.searchChat(query, conversationOnly)
                    vm.showSearchResults()
                    onDismiss()
                }
            ) { Text("Search", color = Color(0xFF3B82F6)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = Color(0xFF94A3B8)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}

@Composable
private fun ClearChatDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clear current chat?", color = PopoText) },
        text = { Text("All messages in this conversation will be deleted. This cannot be undone.", color = PopoText) },
        confirmButton = {
            TextButton(onClick = { vm.clearConversation(); onDismiss() }) {
                Text("Clear", color = PopoDanger)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = Color(0xFF94A3B8)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}
