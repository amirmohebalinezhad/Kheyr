package com.kheyr.sms.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.util.ConversationDates

@Composable
internal fun ConversationDatePicker(
    targets: List<ConversationTimeline.DateTarget>,
    labels: ConversationDates,
    dismiss: () -> Unit,
    jump: (ConversationTimeline.DateTarget) -> Unit,
) {
    val groups = remember(targets, labels) {
        targets.map { it to labels.fields(it.date) }.groupBy { (_, day) -> day.monthKey }
    }
    var month by remember(groups, labels.calendar) { mutableStateOf(groups.keys.singleOrNull()) }
    fun monthLabel(key: Int) = labels.monthLabel(groups.getValue(key).first().second)
    val dates = month?.let(groups::get)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(month?.let(::monthLabel) ?: stringResource(R.string.jump_date)) },
        text = {
            if (groups.isEmpty()) Text(stringResource(R.string.jump_no_days))
            else Column {
                if (dates != null && groups.size > 1) {
                    TextButton(onClick = { month = null }) { Text(stringResource(R.string.jump_choose_month)) }
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (dates == null) {
                        items(groups.keys.toList(), key = { it }) { key ->
                            DateOption(monthLabel(key)) { month = key }
                        }
                    } else {
                        items(dates, key = { it.first.messageId }) { (target, date) ->
                            DateOption(labels.pickerLabel(target.date, date)) { jump(target) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun DateOption(label: String, onClick: () -> Unit) {
    Text(label, Modifier.fillMaxWidth().clickable(onClick = onClick).padding(14.dp), style = MaterialTheme.typography.bodyLarge)
}
