package lan.fmnode.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import lan.fmnode.android.R
import java.util.Locale

@Composable
fun EchoNotificationDialog(
    rule: EchoNotificationUi,
    contacts: List<ContactUi>,
    onEnabled: (Boolean) -> Unit,
    onAny: (Boolean) -> Unit,
    onToMe: (Boolean) -> Unit,
    onMyThreads: (Boolean) -> Unit,
    onAddUser: (ContactUi) -> Unit,
    onRemoveUser: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val suggestions = remember(query, contacts) {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) emptyList()
        else contacts.filter {
            it.address.lowercase(Locale.ROOT).contains(q) || it.name.lowercase(Locale.ROOT).contains(q)
        }.take(6)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.notification_title, rule.echoName))
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CheckRow(stringResource(R.string.notification_enabled), rule.enabled, onEnabled)
                CheckRow(stringResource(R.string.notification_any), rule.anyMessage, onAny)
                CheckRow(stringResource(R.string.notification_to_me), rule.toMe, onToMe)
                CheckRow(stringResource(R.string.notification_my_threads), rule.myThreads, onMyThreads)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.notification_from_users), style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.notification_address_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (suggestions.isNotEmpty()) {
                    for (item in suggestions) {
                        TextButton(onClick = {
                            onAddUser(item)
                            query = ""
                        }) {
                            Text("${item.name.ifBlank { item.address }}  ${item.address}")
                        }
                    }
                } else if (query.isNotBlank()) {
                    TextButton(onClick = {
                        onAddUser(ContactUi(query.trim().removePrefix("@"), ""))
                        query = ""
                    }) {
                        Text(stringResource(R.string.notification_add_address, query.trim()))
                    }
                }
                for (user in rule.fromUsers) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${user.name.ifBlank { user.address }}  ${user.address}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onRemoveUser(user.address) }) { Text("✕") }
                    }
                }
                if (rule.fromUsers.isEmpty()) {
                    Text(
                        stringResource(R.string.notification_no_users),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onSave) { Text(stringResource(R.string.fm_editor_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 4.dp))
    }
}
