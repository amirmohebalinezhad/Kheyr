package com.kheyr.sms.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.data.AppDatabase
import com.kheyr.sms.preferences.AppPreferences

@Composable
internal fun BackupProgress() {
    val context = LocalContext.current
    val pending by remember(context) {
        AppDatabase.getInstance(context).syncQueueDao().observePendingCount()
    }.collectAsState(initial = null)
    val preferences = remember(context) { AppPreferences(context) }
    val lastUpload by remember(preferences) { preferences.observeLastUpload() }
        .collectAsState(initial = preferences.syncSettings().lastSuccessfulUploadAt)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        pending?.let { count ->
            Text(pluralStringResource(R.plurals.backup_progress_pending, count, count))
        }
        val date = lastUpload?.let {
            DateUtils.formatDateTime(context, it.toEpochMilli(), DateUtils.FORMAT_SHOW_DATE or
                DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME)
        }
        Text(
            text = if (date == null) stringResource(R.string.backup_progress_never)
                else stringResource(R.string.backup_progress_last, date),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
