package com.kheyr.sms.ui

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.data.AppDatabase
import com.kheyr.sms.data.ConversationStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun MessageStorageSetting(open: (Long) -> Unit) {
    val context = LocalContext.current
    var showing by rememberSaveable { mutableStateOf(false) }
    KheyrNavRow(KheyrIcons.Chat, stringResource(R.string.message_storage_title),
        subtitle = stringResource(R.string.message_storage_summary), onClick = { showing = true })
    if (!showing) return
    var rows by remember { mutableStateOf<List<ConversationStorage>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        failed = false
        try {
            val dao = withContext(Dispatchers.IO) { AppDatabase.getInstance(context).smsDao() }
            dao.observeConversationStorage().collect { rows = it }
        } catch (_: android.database.sqlite.SQLiteException) {
            failed = true
        }
    }
    AlertDialog(
        onDismissRequest = { showing = false },
        title = { Text(stringResource(R.string.message_storage_title)) },
        text = {
            val snapshot = rows
            when {
                failed -> Column {
                    Text(stringResource(R.string.message_storage_error))
                    TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.drafts_retry)) }
                }
                snapshot == null -> CircularProgressIndicator()
                snapshot.isEmpty() -> Text(stringResource(R.string.message_storage_empty))
                else -> LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    item {
                        Text(stringResource(R.string.message_storage_total,
                            snapshot.sumOf { it.messageCount }, Formatter.formatFileSize(context, snapshot.sumOf { it.textBytes })))
                        Text(stringResource(R.string.message_storage_largest), Modifier.padding(top = 12.dp),
                            style = MaterialTheme.typography.titleSmall)
                    }
                    items(snapshot.take(10), key = { it.threadId }) { row ->
                        Column(Modifier.fillMaxWidth().clickable { showing = false; open(row.threadId) }.padding(vertical = 10.dp)) {
                            Text(row.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.message_storage_row, row.messageCount,
                                Formatter.formatFileSize(context, row.textBytes)), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showing = false }) { Text(stringResource(android.R.string.ok)) } },
    )
}
