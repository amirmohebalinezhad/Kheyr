package com.kheyr.sms.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.kheyr.sms.KheyrApplication
import com.kheyr.sms.R
import com.kheyr.sms.conversation.ConversationDraftStore
import com.kheyr.sms.contacts.pickContactPhoneIntent
import com.kheyr.sms.contacts.readPickedContactPhone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ComposerToolsButton(threadId: Long, enabled: Boolean, onInsert: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentThread by rememberUpdatedState(threadId)
    val canInsert by rememberUpdatedState(enabled)
    val insert by rememberUpdatedState(onInsert)
    var pickerThreadId by rememberSaveable { mutableStateOf<Long?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val target = pickerThreadId
        pickerThreadId = null
        if (result.resultCode == Activity.RESULT_OK && target == currentThread) {
            scope.launch {
                val phone = withContext(Dispatchers.IO) { readPickedContactPhone(context.contentResolver, result.data?.data) }
                if (target == currentThread && canInsert) {
                    if (phone != null) insert(phone)
                    else Toast.makeText(context, R.string.contact_phone_unavailable, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    IconButton(onClick = { open = true }, enabled = enabled) {
        Icon(KheyrIcons.Chat, contentDescription = stringResource(R.string.composer_tools))
    }
    if (!open) return
    var store by remember { mutableStateOf<ConversationDraftStore?>(null) }
    var snippets by remember { mutableStateOf(emptyList<String>()) }
    var input by remember { mutableStateOf("") }
    var unavailable by remember { mutableStateOf(false) }
    LaunchedEffect(context) {
        try {
            val (storage, saved) = withContext(Dispatchers.IO) {
                val storage = (context.applicationContext as KheyrApplication).conversationDrafts
                storage to storage.quickReplies()
            }
            store = storage
            snippets = saved
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            unavailable = true
        }
    }
    fun save(text: String, keep: Boolean) {
        val storage = store ?: return
        try {
            snippets = storage.setQuickReply(text, keep)
            if (keep) input = ""
        } catch (_: Exception) {
            unavailable = true
        }
    }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.composer_tools)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(onClick = {
                    pickerThreadId = threadId
                    try {
                        picker.launch(pickContactPhoneIntent())
                        open = false
                    } catch (_: ActivityNotFoundException) {
                        pickerThreadId = null
                        Toast.makeText(context, R.string.contact_picker_unavailable, Toast.LENGTH_SHORT).show()
                    } catch (_: SecurityException) {
                        pickerThreadId = null
                        Toast.makeText(context, R.string.contact_picker_unavailable, Toast.LENGTH_SHORT).show()
                    }
                }) { Text(stringResource(R.string.insert_contact_number)) }
                Text(stringResource(R.string.quick_replies), style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                if (unavailable) Text(stringResource(R.string.quick_replies_unavailable))
                snippets.forEach { snippet ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            modifier = Modifier.weight(1f),
                            onClick = { onInsert(snippet); open = false },
                        ) { Text(snippet) }
                        IconButton(onClick = { save(snippet, false) }, enabled = !unavailable) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete_quick_reply, snippet))
                        }
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(R.string.new_quick_reply)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = store != null && !unavailable,
                    maxLines = 4,
                )
                TextButton(onClick = { save(input, true) }, enabled = !unavailable && input.isNotBlank() && input !in snippets) {
                    Text(stringResource(R.string.save_quick_reply))
                }
                QuickReplyFileActions(store, snippets) { snippets = it }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}
