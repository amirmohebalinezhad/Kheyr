package com.kheyr.sms.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun SenderLabelsDialog(address: String?, labels: SenderLabels, dao: SenderLabelDao, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<SenderLabel?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val current = address?.let(labels::assignedId)
    fun apply(dismiss: Boolean, change: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                change()
                name = ""
                failed = false
                if (dismiss) close()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }

    AlertDialog(onDismissRequest = close, title = { Text(stringResource(if (address == null) R.string.sender_labels else R.string.sender_label)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (address != null) Text(address, style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(name, { name = it }, singleLine = true,
                    label = { Text(stringResource(R.string.label_new_name)) })
                TextButton(enabled = !busy && displayLabelName(name).length in 1..64, onClick = {
                    val text = name
                    apply(address != null) { dao.create(text, address) }
                }) { Text(stringResource(if (address == null) R.string.label_create else R.string.label_apply_new)) }
                if (address != null && current != null) TextButton(enabled = !busy, onClick = {
                    apply(true) { dao.assign(address, null) }
                }) { Text(stringResource(R.string.label_clear_sender)) }
                if (failed) Text(stringResource(R.string.label_error))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    items(labels.available, key = { it.id }) { label ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (address == null) Text(label.name, Modifier.weight(1f)) else TextButton(
                                enabled = !busy, modifier = Modifier.weight(1f), onClick = { apply(true) { dao.assign(address, label.id) } },
                            ) {
                                if (current == label.id) Icon(Icons.Default.Check, stringResource(R.string.label_selected))
                                Text(label.name)
                            }
                            IconButton(enabled = !busy, onClick = { removing = label }) {
                                Icon(Icons.Default.Delete, stringResource(R.string.label_delete_named, label.name))
                            }
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = close) { Text(stringResource(android.R.string.cancel)) } })
    removing?.let { label ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text(stringResource(R.string.label_delete_named, label.name)) },
            text = { Text(stringResource(R.string.label_delete_detail)) },
            confirmButton = { TextButton(onClick = { removing = null; apply(false) { dao.delete(label.id) } }) { Text(stringResource(R.string.label_delete)) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
}

@Composable
internal fun SenderLabelFilter(labels: List<SenderLabel>, selected: Set<String>, set: (Set<String>) -> Unit, manage: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val caption = if (selected.size == 1) labels.find { it.id in selected }?.name else null
    val text = when {
        caption != null -> stringResource(R.string.label_filter_one, caption)
        selected.isNotEmpty() -> stringResource(R.string.label_filter_multiple, selected.size)
        else -> stringResource(R.string.sender_labels)
    }
    Box {
        KheyrFilterChip(text, selected.isNotEmpty(), { expanded = true })
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.label_all)) }, onClick = { set(emptySet()); expanded = false })
            labels.forEach { label ->
                DropdownMenuItem(text = { Text(label.name) }, trailingIcon = { Checkbox(label.id in selected, onCheckedChange = null) },
                    onClick = { set(if (label.id in selected) selected - label.id else selected + label.id) })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.label_manage)) }, onClick = { expanded = false; manage() })
        }
    }
}
