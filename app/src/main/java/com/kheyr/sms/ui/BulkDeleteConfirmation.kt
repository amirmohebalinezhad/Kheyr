package com.kheyr.sms.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.kheyr.sms.R
import kotlinx.coroutines.CancellationException

internal data class BulkDeleteTargets(val threads: Set<Long>, val messages: List<Long>, val drafts: Map<Long, String>)

@Composable
internal fun BulkDeleteConfirmation(
    candidates: Set<Long>,
    visibleSelection: Set<Long>,
    loadTargets: suspend () -> BulkDeleteTargets,
    onDismiss: () -> Unit,
    onConfirm: (BulkDeleteTargets) -> Unit,
) {
    var snapshot by remember(candidates) { mutableStateOf<BulkDeleteTargets?>(null) }
    var failed by remember(candidates) { mutableStateOf(false) }
    LaunchedEffect(candidates) {
        try {
            snapshot = loadTargets()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    val targets = snapshot
    val changed = candidates != visibleSelection || (targets != null && targets.threads != candidates)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.bulk_delete_title, candidates.size, candidates.size)) },
        text = {
            Text(stringResource(when {
                failed -> R.string.bulk_delete_failed
                changed -> R.string.bulk_delete_changed
                targets == null -> R.string.bulk_delete_loading
                else -> R.string.bulk_delete_explanation
            }))
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
        confirmButton = {
            TextButton(
                enabled = targets != null && !failed && !changed,
                onClick = { if (targets != null && !changed && !failed) onConfirm(targets) },
            ) {
                Text(stringResource(R.string.bulk_delete_forever), color = MaterialTheme.colorScheme.error)
            }
        },
    )
}
