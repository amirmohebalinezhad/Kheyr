package com.kheyr.sms.ui

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kheyr.sms.KheyrApplication
import com.kheyr.sms.R
import com.kheyr.sms.conversation.ConversationDraftStore
import com.kheyr.sms.scheduled.ScheduledMessage
import com.kheyr.sms.scheduled.ScheduledSmsAlarms
import com.kheyr.sms.scheduled.SendPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun UndoSendHost(onRestored: (ScheduledMessage, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var storage by remember { mutableStateOf<ConversationDraftStore?>(null) }
    LaunchedEffect(context) {
        storage = withContext(Dispatchers.IO) {
            runCatching { (context.applicationContext as KheyrApplication).conversationDrafts.also { it.scheduledOutbox } }.getOrNull()
        }
    }
    val store = storage ?: return
    val all by store.scheduledOutbox.messages.collectAsState()
    val entries = all.filter { it.undoSend }
    if (entries.isEmpty()) return
    for (item in entries) key(item.id, item.revision, item.phase) {
        if (item.phase == SendPhase.Pending) LaunchedEffect(Unit) {
            delay((item.at - System.currentTimeMillis()).coerceAtLeast(0))
            // Claiming changes the queue immediately and removes this effect. Once claimed, finish
            // the handoff even if this UI disappears. Alarm wakeups compete for the same claim.
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { ScheduledSmsAlarms.dispatch(context, item.id, item.revision, false) }
            }
        }
    }
    LazyColumn(Modifier.fillMaxWidth().imePadding().padding(horizontal = 12.dp).heightIn(max = 168.dp)) {
        items(entries, key = { it.id }) { item ->
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(when (item.phase) {
                        SendPhase.Pending -> R.string.undo_send_pending
                        SendPhase.Dispatching -> R.string.undo_send_dispatching
                        SendPhase.NeedsAttention -> R.string.undo_send_attention
                        SendPhase.Unconfirmed, SendPhase.FailedInHistory -> R.string.undo_send_unconfirmed
                    }, item.recipient), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                    if (item.phase != SendPhase.Dispatching) TextButton(onClick = {
                        try {
                            if (item.phase == SendPhase.Unconfirmed) {
                                store.scheduledOutbox.cancel(item)
                            } else if (store.undoSend(item)) {
                                // Apply the encrypted draft edit and the visible composer update in
                                // the same UI event, so an intervening keystroke cannot be overwritten.
                                onRestored(item, store.read(item.threadId))
                                scope.launch(Dispatchers.IO) { runCatching { ScheduledSmsAlarms.disarm(context, item) } }
                            } else Toast.makeText(context, R.string.undo_send_too_late, Toast.LENGTH_SHORT).show()
                        } catch (_: Exception) {
                            Toast.makeText(context, R.string.undo_send_error, Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Text(stringResource(when (item.phase) {
                            SendPhase.Pending -> R.string.undo
                            SendPhase.NeedsAttention -> R.string.undo_send_restore
                            else -> android.R.string.ok
                        }), color = MaterialTheme.colorScheme.inversePrimary)
                    }
                }
            }
        }
    }
}
