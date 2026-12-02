package com.kheyr.sms.ui

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.kheyr.sms.R
import com.kheyr.sms.KheyrApplication
import com.kheyr.sms.conversation.ConversationDraftStore
import com.kheyr.sms.conversation.QuickReplyFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun QuickReplyFileActions(
    store: ConversationDraftStore?,
    snippets: List<String>,
    onImport: (List<String>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<List<String>?>(null) }
    var status by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun perform(failure: Int, operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = null
        scope.launch {
            try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status = failure
            } finally {
                busy = false
            }
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform(R.string.quick_reply_import_failed) {
            val entries = withContext(Dispatchers.IO) {
                require(uri.scheme == ContentResolver.SCHEME_CONTENT)
                requireNotNull(context.contentResolver.openInputStream(uri)).use(QuickReplyFile::decode)
            }
            if (entries.isEmpty() || entries.all { it in snippets }) status = R.string.quick_reply_nothing_new
            else pending = entries
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) perform(R.string.quick_reply_export_failed) {
            withContext(Dispatchers.IO) {
                require(uri.scheme == ContentResolver.SCHEME_CONTENT)
                val source = (context.applicationContext as KheyrApplication).conversationDrafts
                val data = QuickReplyFile.encode(source.quickReplies())
                requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(data) }
            }
            status = R.string.quick_reply_exported
        }
    }
    fun pick(launch: () -> Unit) {
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            status = R.string.export_picker_missing
        } catch (_: SecurityException) {
            status = R.string.export_picker_missing
        }
    }
    Text(stringResource(R.string.quick_reply_file_scope), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
    TextButton(onClick = { pick { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) } },
        enabled = store != null && !busy) { Text(stringResource(R.string.quick_reply_import)) }
    TextButton(onClick = { pick { exporter.launch("Kheyr-quick-replies.json") } },
        enabled = store != null && snippets.isNotEmpty() && !busy) { Text(stringResource(R.string.quick_reply_export)) }
    status?.let { Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }

    pending?.let { entries ->
        val newCount = entries.count { it !in snippets }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.quick_reply_import)) },
            text = { Text(stringResource(R.string.quick_reply_import_count, newCount, entries.size - newCount)) },
            confirmButton = { TextButton(onClick = {
                val destination = store ?: return@TextButton
                pending = null
                perform(R.string.quick_reply_import_failed) {
                    val merged = withContext(Dispatchers.IO) { destination.importQuickReplies(entries) }
                    onImport(merged)
                    status = R.string.quick_reply_imported
                }
            }, enabled = store != null && !busy) { Text(stringResource(R.string.quick_reply_import_confirm)) } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}
