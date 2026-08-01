package com.popo.chat.ui.dialogs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import com.popo.chat.ui.AppDialog
import com.popo.chat.ui.AppViewModel
import com.popo.chat.ui.theme.PopoText

@Composable
fun DialogHost(vm: AppViewModel, dialog: AppDialog) {
    when (dialog) {
        is AppDialog.None -> Unit
        is AppDialog.CardRequest -> CardRequestDialog(vm, dialog.request.fromName, dialog.request.fromTag)
        is AppDialog.CreateRoom -> CreateRoomDialog(vm)
        is AppDialog.Remark -> RemarkDialog(vm, dialog.contact.inboxUuid, dialog.contact.displayName)
        is AppDialog.DeleteContact -> DeleteContactDialog(vm, dialog.contact.inboxUuid, dialog.contact.displayName)
        is AppDialog.ExportFormat -> ExportFormatDialog(vm)
        is AppDialog.AddServer -> AddServerDialog(vm)
        is AppDialog.ImportIdentity -> ImportIdentityDialog(vm)
        is AppDialog.ImportContacts -> ImportContactsDialog(vm)
        is AppDialog.ResetIdentity -> ResetIdentityDialog(vm)
        is AppDialog.SearchResults -> SearchResultsDialog(vm)
        is AppDialog.Identity -> IdentityDialog(vm)
    }
}

@Composable
private fun DialogShell(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String,
    onConfirm: () -> Unit,
    content: @Composable () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = PopoText) },
        text = { content() },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmText, color = Color(0xFF3B82F6)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = Color(0xFF94A3B8)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}

@Composable
private fun CardRequestDialog(vm: AppViewModel, name: String, tag: String) {
    AlertDialog(
        onDismissRequest = { vm.dismissDialog() },
        title = { Text("New connection request", color = PopoText) },
        text = { Text("${name} [#$tag] wants to connect with you.", color = PopoText) },
        confirmButton = {
            TextButton(onClick = { vm.acceptCurrentRequest() }) { Text("Accept", color = Color(0xFF3B82F6)) }
        },
        dismissButton = {
            TextButton(onClick = { vm.rejectCurrentRequest() }) { Text("Reject", color = Color(0xFFEF4444)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}

@Composable
private fun CreateRoomDialog(vm: AppViewModel) {
    var name by remember { mutableStateOf("") }
    DialogShell(
        title = "Create public room",
        onDismiss = { vm.dismissDialog() },
        confirmText = "Create",
        onConfirm = { vm.createRoom(name) }
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Room name (a-z, 0-9, _ -)", color = Color(0xFF94A3B8)) },
            singleLine = true
        )
    }
}

@Composable
private fun RemarkDialog(vm: AppViewModel, inboxUuid: String, current: String) {
    var remark by remember { mutableStateOf(current) }
    DialogShell(
        title = "Edit remark",
        onDismiss = { vm.dismissDialog() },
        confirmText = "Save",
        onConfirm = { vm.setRemark(inboxUuid, remark) }
    ) {
        OutlinedTextField(
            value = remark,
            onValueChange = { remark = it },
            label = { Text("Remark", color = Color(0xFF94A3B8)) },
            singleLine = true
        )
    }
}

@Composable
private fun DeleteContactDialog(vm: AppViewModel, inboxUuid: String, displayName: String) {
    AlertDialog(
        onDismissRequest = { vm.dismissDialog() },
        title = { Text("Delete contact?", color = PopoText) },
        text = { Text("This removes $displayName from your contacts and unsubscribes from their pair topic.", color = PopoText) },
        confirmButton = {
            TextButton(onClick = { vm.deleteContact(inboxUuid) }) { Text("Delete", color = Color(0xFFEF4444)) }
        },
        dismissButton = {
            TextButton(onClick = { vm.dismissDialog() }) { Text("Cancel", color = Color(0xFF94A3B8)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}

@Composable
private fun ExportFormatDialog(vm: AppViewModel) {
    AlertDialog(
        onDismissRequest = { vm.dismissDialog() },
        title = { Text("Export conversation", color = PopoText) },
        text = {
            Column {
                listOf("json" to "JSON", "html" to "HTML", "md" to "Markdown").forEach { (fmt, label) ->
                    TextButton(
                        onClick = { vm.exportChat(fmt) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(label, color = Color(0xFF3B82F6), modifier = Modifier.fillMaxWidth()) }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { vm.dismissDialog() }) { Text("Cancel", color = Color(0xFF94A3B8)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}

@Composable
private fun AddServerDialog(vm: AppViewModel) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    DialogShell(
        title = "Add MQTT server",
        onDismiss = { vm.dismissDialog() },
        confirmText = "Add",
        onConfirm = { vm.addServer(name, url) }
    ) {
        Column {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name", color = Color(0xFF94A3B8)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("URL (wss://...)", color = Color(0xFF94A3B8)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ImportIdentityDialog(vm: AppViewModel) {
    var json by remember { mutableStateOf("") }
    DialogShell(
        title = "Import identity",
        onDismiss = { vm.dismissDialog() },
        confirmText = "Import",
        onConfirm = { vm.importIdentity(json) }
    ) {
        OutlinedTextField(
            value = json,
            onValueChange = { json = it },
            label = { Text("Paste identity JSON", color = Color(0xFF94A3B8)) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp)
                .verticalScroll(rememberScrollState()),
            textStyle = TextStyle(fontFamily = FontFamily.Monospace)
        )
    }
}

@Composable
private fun ImportContactsDialog(vm: AppViewModel) {
    var json by remember { mutableStateOf("") }
    DialogShell(
        title = "Import contacts",
        onDismiss = { vm.dismissDialog() },
        confirmText = "Import",
        onConfirm = { vm.importContacts(json) }
    ) {
        OutlinedTextField(
            value = json,
            onValueChange = { json = it },
            label = { Text("Paste contacts JSON", color = Color(0xFF94A3B8)) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp)
                .verticalScroll(rememberScrollState()),
            textStyle = TextStyle(fontFamily = FontFamily.Monospace)
        )
    }
}

@Composable
private fun ResetIdentityDialog(vm: AppViewModel) {
    AlertDialog(
        onDismissRequest = { vm.dismissDialog() },
        title = { Text("Reset identity?", color = PopoText) },
        text = { Text("Your keys, contacts and history will be wiped and a fresh identity generated. This cannot be undone.", color = PopoText) },
        confirmButton = {
            TextButton(onClick = { vm.resetIdentity() }) { Text("Reset", color = Color(0xFFEF4444)) }
        },
        dismissButton = {
            TextButton(onClick = { vm.dismissDialog() }) { Text("Cancel", color = Color(0xFF94A3B8)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}

@Composable
private fun SearchResultsDialog(vm: AppViewModel) {
    val results by vm.searchResults.collectAsState()
    AlertDialog(
        onDismissRequest = { vm.dismissDialog() },
        title = { Text("Search results (${results.size})", color = PopoText) },
        text = {
            if (results.isEmpty()) {
                Text("No results.", color = PopoText)
            } else {
                Column(modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    results.forEach { m ->
                        Text(
                            "${m.conversation} · ${m.content.take(80)}",
                            color = PopoText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = TextUnit(12f, TextUnitType.Sp),
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.dismissDialog() }) { Text("Close", color = Color(0xFF3B82F6)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}

@Composable
private fun IdentityDialog(vm: AppViewModel) {
    val state by vm.state.collectAsState()
    val p = state.profile
    AlertDialog(
        onDismissRequest = { vm.dismissDialog() },
        title = { Text("Identity", color = PopoText) },
        text = {
            Column {
                if (p != null) {
                    Text("${p.nickname} [#${p.tag}]", color = PopoText)
                    Text("card: ${p.cardUuid}", color = PopoText, fontFamily = FontFamily.Monospace, fontSize = TextUnit(11f, TextUnitType.Sp))
                    Text("inbox: ${p.inboxUuid}", color = PopoText, fontFamily = FontFamily.Monospace, fontSize = TextUnit(11f, TextUnitType.Sp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.exportIdentity() }) { Text("Export", color = Color(0xFF3B82F6)) }
        },
        dismissButton = {
            TextButton(onClick = { vm.dismissDialog() }) { Text("Close", color = Color(0xFF94A3B8)) }
        },
        containerColor = Color(0xFF1E293B)
    )
}
