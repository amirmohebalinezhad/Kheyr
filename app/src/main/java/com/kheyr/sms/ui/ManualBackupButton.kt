package com.kheyr.sms.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import com.kheyr.sms.R
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.worker.KheyrWorkerScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ManualBackupButton(enabled: Boolean, unmetered: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val requests by remember(context) { WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(KheyrWorkerScheduler.MANUAL) }
        .collectAsState(initial = emptyList())
    val prefs = remember(context) { AppPreferences(context) }
    val device = prefs.syncSettings().deviceId
    val eligible = enabled && !device.isNullOrBlank() && !prefs.authTokens().first.isNullOrBlank()
    val current = KheyrWorkerScheduler.newestManual(requests.filter { (KheyrWorkerScheduler.DEVICE + device) in it.tags })
    var enqueuing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val status = when {
        !enabled -> null
        !eligible -> R.string.backup_now_pair
        failed -> R.string.backup_now_failed
        current?.state == WorkInfo.State.ENQUEUED || current?.state == WorkInfo.State.BLOCKED -> when {
            (current?.runAttemptCount ?: 0) > 0 -> R.string.backup_now_retry
            unmetered -> R.string.backup_now_wait_unmetered
            else -> R.string.backup_now_wait
        }
        current?.state == WorkInfo.State.RUNNING -> R.string.backup_now_running
        current?.state == WorkInfo.State.SUCCEEDED -> R.string.backup_now_complete
        current?.state == WorkInfo.State.FAILED -> R.string.backup_now_failed
        current?.state == WorkInfo.State.CANCELLED -> R.string.backup_now_cancelled
        else -> null
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Button(enabled = eligible && !enqueuing && current?.state?.isFinished != false, onClick = {
            enqueuing = true
            failed = false
            scope.launch {
                try { failed = KheyrWorkerScheduler.requestBackup(context)?.await() == null }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { failed = true }
                finally { enqueuing = false }
            }
        }) { Text(stringResource(R.string.backup_now)) }
        status?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
    }
}
