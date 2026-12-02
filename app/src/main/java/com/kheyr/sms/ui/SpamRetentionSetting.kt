package com.kheyr.sms.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.data.SpamCleanupPreview
import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToInt

@Composable
internal fun SpamRetentionSetting(days: Int, load: (Int) -> Flow<SpamCleanupPreview>, save: (Int) -> Unit, resume: Int) {
    var selected by remember(days) { mutableIntStateOf(days.coerceIn(0, 30)) }
    val title = stringResource(R.string.spam_retention)
    val period = if (selected == 0) stringResource(R.string.spam_retention_never)
        else pluralStringResource(R.plurals.spam_retention_days, selected, selected)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(period, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = selected.toFloat(), onValueChange = { selected = it.roundToInt() },
            onValueChangeFinished = { if (days != selected) save(selected) }, valueRange = 0f..30f, steps = 29,
            modifier = Modifier.semantics { contentDescription = title; stateDescription = period })
        if (selected == 0) Text(stringResource(R.string.spam_retention_off), style = MaterialTheme.typography.bodySmall)
        else key(selected, resume) {
            val count by remember { load(selected) }.collectAsState(initial = null)
            val preview = count
            Text(if (preview == null) stringResource(R.string.spam_retention_counting)
                else stringResource(R.string.spam_retention_preview, preview.eligible, preview.saved),
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
