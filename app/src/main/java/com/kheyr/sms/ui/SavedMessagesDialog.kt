package com.kheyr.sms.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.data.AppDatabase
import com.kheyr.sms.data.MessageListEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun MessageBookmarkButton(id: Long, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember(id) { mutableStateOf<Boolean?>(null) }
    var busy by remember(id) { mutableStateOf(false) }
    var failed by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) {
        try { saved = withContext(Dispatchers.IO) { AppDatabase.getInstance(context).bookmarkDao().isSaved(id) } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    if (failed) Text(stringResource(R.string.saved_message_storage_error)) else {
        val marked = saved == true
        TextButton(modifier = Modifier.fillMaxWidth(), enabled = saved != null && !busy, onClick = {
            busy = true
            scope.launch {
                try {
                    val changed = withContext(Dispatchers.IO) {
                        AppDatabase.getInstance(context).bookmarkDao().setSaved(id, if (marked) null else System.currentTimeMillis())
                    }
                    val feedback = when {
                        changed == 0 -> R.string.saved_message_no_longer_exists
                        marked -> R.string.saved_message_removed
                        else -> R.string.saved_message_added
                    }
                    Toast.makeText(context, feedback, Toast.LENGTH_SHORT).show()
                    onDismiss()
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { failed = true }
                finally { busy = false }
            }
        }) { Text(stringResource(if (marked) R.string.saved_message_remove else R.string.saved_message_add)) }
    }
}

internal enum class MessageCollection(val title: Int, val empty: Int, val error: Int) {
    Saved(R.string.saved_messages, R.string.saved_messages_empty, R.string.saved_message_storage_error),
    Failed(R.string.failed_messages, R.string.failed_messages_empty, R.string.failed_messages_error),
}

@Composable
internal fun MessageCollectionDialog(collection: MessageCollection, hidePreviews: Boolean, onDismiss: () -> Unit, onOpen: (MessageListEntry) -> Unit) {
    val context = LocalContext.current
    var rows by remember(collection, hidePreviews) { mutableStateOf<List<MessageListEntry>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(collection, hidePreviews, attempt) {
        failed = false
        try {
            val db = withContext(Dispatchers.IO) { AppDatabase.getInstance(context) }
            val entries = when (collection) {
                MessageCollection.Saved -> db.bookmarkDao().observeSaved(hidePreviews)
                MessageCollection.Failed -> db.smsDao().observeFailedOutgoing(hidePreviews)
            }
            entries.collect { rows = it }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(collection.title)) },
        text = {
            val items = rows
            when {
                failed -> Column {
                    Text(stringResource(collection.error))
                    TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.drafts_retry)) }
                }
                items == null -> CircularProgressIndicator()
                items.isEmpty() -> Text(stringResource(collection.empty))
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                    items(items, key = { it.id }) { message ->
                        Column(Modifier.fillMaxWidth().clickable { onOpen(message) }.padding(vertical = 12.dp)) {
                            Text(message.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(formatMessageTime(message.timestamp), style = MaterialTheme.typography.labelSmall)
                            message.preview?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } })
}
