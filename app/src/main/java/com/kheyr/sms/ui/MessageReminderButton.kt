package com.kheyr.sms.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.kheyr.sms.R
import com.kheyr.sms.reminder.MessageReminders
import com.kheyr.sms.settings.ThreadSnooze
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date

@Composable
internal fun MessageReminderButton(messageId: Long, onFinished: () -> Unit) {
    val context = LocalContext.current
    var editing by rememberSaveable(messageId) { mutableStateOf(false) }
    TextButton(onClick = { editing = true }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.reminder_action))
    }
    if (!editing) return
    val scope = rememberCoroutineScope()
    val work by remember(context, messageId) {
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(MessageReminders.name(messageId))
    }.collectAsState(initial = null)
    val active = work?.firstOrNull { !it.state.isFinished }
    val due = active?.let(MessageReminders::due)
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(MessageReminders.enabled(context)) }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        allowed = MessageReminders.enabled(context)
    }
    fun save(at: Long?) {
        saving = true
        error = false
        scope.launch {
            val ok = try {
                if (at != null) MessageReminders.schedule(context, messageId, at)
                else { MessageReminders.cancel(context, messageId); true }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
            saving = false
            if (ok) {
                Toast.makeText(context, if (at != null) R.string.reminder_saved else R.string.reminder_removed, Toast.LENGTH_SHORT).show()
                onFinished()
            } else {
                allowed = MessageReminders.enabled(context)
                error = true
            }
        }
    }
    val canSchedule = work != null && !saving && allowed
    AlertDialog(
        onDismissRequest = { if (!saving) editing = false },
        title = { Text(stringResource(R.string.reminder_action)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.reminder_timing))
                if (due != null) Text(stringResource(R.string.reminder_current, java.text.DateFormat.getDateTimeInstance().format(Date(due))))
                if (!allowed) {
                    Text(stringResource(R.string.reminder_disabled), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = {
                        val intent = if (context.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()) {
                            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, MessageReminders.CHANNEL)
                        } else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        try { settings.launch(intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                        catch (_: android.content.ActivityNotFoundException) { error = true }
                    }) { Text(stringResource(R.string.message_channel_settings)) }
                }
                TextButton(enabled = canSchedule, onClick = { save(ThreadSnooze.OneHour.until()) }) { Text(stringResource(R.string.reminder_hour)) }
                TextButton(enabled = canSchedule, onClick = { save(ThreadSnooze.TomorrowMorning.until()) }) { Text(stringResource(R.string.reminder_tomorrow)) }
                TextButton(enabled = canSchedule, onClick = {
                    val zone = ZoneId.systemDefault()
                    val seed = Instant.ofEpochMilli(due ?: ThreadSnooze.OneHour.until()).atZone(zone)
                    DatePickerDialog(context, { _, y, m, d ->
                        TimePickerDialog(context, { _, hour, minute ->
                            val at = LocalDateTime.of(y, m + 1, d, hour, minute).atZone(zone).toInstant().toEpochMilli()
                            if (at > System.currentTimeMillis()) save(at) else error = true
                        }, seed.hour, seed.minute, DateFormat.is24HourFormat(context)).show()
                    }, seed.year, seed.monthValue - 1, seed.dayOfMonth).apply {
                        datePicker.minDate = System.currentTimeMillis()
                    }.show()
                }) { Text(stringResource(R.string.schedule_at)) }
                if (active != null) TextButton(enabled = !saving, onClick = { save(null) }) { Text(stringResource(R.string.reminder_cancel)) }
                if (error || (active == null && work?.maxByOrNull { MessageReminders.due(it) ?: 0L }?.state == WorkInfo.State.FAILED)) {
                    Text(stringResource(R.string.reminder_error), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(enabled = !saving, onClick = { editing = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}
