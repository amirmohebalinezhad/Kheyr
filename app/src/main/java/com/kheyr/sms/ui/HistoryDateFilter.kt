package com.kheyr.sms.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.search.HistoryDateRange
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun HistoryDateFilter(active: HistoryDateRange, change: (HistoryDateRange) -> Unit) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    fun day(value: Long) = formatter.format(LocalDate.ofEpochDay(value))
    val start = active.startDay
    val end = active.endDay
    val label = when {
        start != null && end != null -> stringResource(R.string.history_date_both, day(start), day(end))
        start != null -> stringResource(R.string.history_date_from, day(start))
        end != null -> stringResource(R.string.history_date_to, day(end))
        else -> stringResource(R.string.history_dates)
    }
    var editing by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.padding(horizontal = 12.dp)) {
        TextButton(onClick = { editing = true }) { Text(label) }
        if (active.active) TextButton(onClick = { change(HistoryDateRange()) }) { Text(stringResource(R.string.history_date_clear)) }
    }
    if (!editing) return
    var draft by rememberSaveable(active) { mutableStateOf(active) }
    val anytime = stringResource(R.string.history_date_any)
    fun choose(isStart: Boolean) {
        val selected = if (isStart) draft.startDay ?: draft.endDay else draft.endDay ?: draft.startDay
        val date = selected?.let(LocalDate::ofEpochDay) ?: LocalDate.now()
        DatePickerDialog(context, { _, y, m, d ->
            val chosen = LocalDate.of(y, m + 1, d).toEpochDay()
            draft = if (isStart) draft.copy(startDay = chosen) else draft.copy(endDay = chosen)
        }, date.year, date.monthValue - 1, date.dayOfMonth).show()
    }
    AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text(stringResource(R.string.history_dates)) },
        text = {
            Column {
                Row {
                    TextButton(onClick = { choose(true) }) { Text(stringResource(R.string.history_date_from, draft.startDay?.let(::day) ?: anytime)) }
                    if (draft.startDay != null) TextButton(onClick = { draft = draft.copy(startDay = null) }) { Text(stringResource(R.string.history_start_clear)) }
                }
                Row {
                    TextButton(onClick = { choose(false) }) { Text(stringResource(R.string.history_date_to, draft.endDay?.let(::day) ?: anytime)) }
                    if (draft.endDay != null) TextButton(onClick = { draft = draft.copy(endDay = null) }) { Text(stringResource(R.string.history_end_clear)) }
                }
                if (!draft.valid) Text(stringResource(R.string.history_dates_invalid), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(enabled = draft.valid, onClick = { change(draft); editing = false }) { Text(stringResource(R.string.history_date_apply)) } },
        dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}
