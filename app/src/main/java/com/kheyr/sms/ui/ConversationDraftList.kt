package com.kheyr.sms.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kheyr.sms.KheyrApplication
import com.kheyr.sms.R
import com.kheyr.sms.conversation.ConversationDraft
import com.kheyr.sms.data.SmsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ConversationDraftList(
    app: KheyrApplication, repository: SmsRepository, hidePreviews: Boolean,
    onDismiss: () -> Unit, onOpen: (ConversationDraft) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<ConversationDraft>?>(null) }
    var discard by remember { mutableStateOf<ConversationDraft?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(app, attempt) {
        unavailable = false
        try {
            val store = withContext(Dispatchers.IO) { app.conversationDrafts }
            store.drafts.map { drafts ->
                val oldRecipients = repository.draftRecipients(drafts.filter { it.address.isEmpty() }.map { it.threadId })
                drafts.map { draft ->
                    val thread = oldRecipients[draft.threadId]
                    if (thread == null) draft else draft.copy(address = thread.address, displayName = thread.displayName)
                }
            }.flowOn(Dispatchers.IO).collect { rows = it }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { unavailable = true }
    }

    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.conversation_drafts)) },
        text = {
            val entries = rows
            when {
                unavailable -> Column {
                    Text(stringResource(R.string.draft_storage_unavailable))
                    TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.drafts_retry)) }
                }
                entries == null -> CircularProgressIndicator()
                entries.isEmpty() -> Text(stringResource(R.string.drafts_empty))
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                    items(entries, key = { it.threadId }) { draft ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { onOpen(draft) }.padding(vertical = 12.dp)) {
                                Text(draft.displayName.ifBlank { draft.address }.ifBlank { stringResource(R.string.draft_choose_recipient) },
                                    style = MaterialTheme.typography.titleSmall)
                                if (!hidePreviews) Text(draft.body, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                            IconButton(onClick = { discard = draft }) {
                                Icon(Icons.Default.Delete, stringResource(R.string.draft_discard))
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } })

    discard?.let { draft ->
        AlertDialog(onDismissRequest = { discard = null }, title = { Text(stringResource(R.string.draft_discard_confirm)) },
            confirmButton = { TextButton(onClick = {
                discard = null
                scope.launch {
                    try { withContext(Dispatchers.IO) { app.conversationDrafts.clearSubmitted(draft.threadId, draft.body) } }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { unavailable = true }
                }
            }) { Text(stringResource(R.string.draft_discard)) } },
            dismissButton = { TextButton(onClick = { discard = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
}
