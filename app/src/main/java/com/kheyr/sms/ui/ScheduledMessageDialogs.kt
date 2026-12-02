package com.kheyr.sms.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.scheduled.*
import com.kheyr.sms.util.DigitNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Date

private fun formattedTime(at: Long): String = java.text.DateFormat.getDateTimeInstance().format(Date(at))

@Composable
internal fun ScheduleMessageEditor(
    initial: ScheduledMessage,
    editing: Boolean,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var body by remember(initial) { mutableStateOf(initial.body) }
    var hours by remember { mutableStateOf("1") }
    var relative by remember { mutableStateOf(!editing) }
    var at by remember(initial) { mutableLongStateOf(initial.at) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var exact by remember { mutableStateOf(ScheduledSmsAlarms.exactAllowed(context)) }
    val grant = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        exact = ScheduledSmsAlarms.exactAllowed(context)
    }
    val hoursNumber = DigitNormalizer.toAsciiDigits(hours).toLongOrNull()
    val delayMillis = hoursNumber?.takeIf { it > 0 && it <= (Long.MAX_VALUE - System.currentTimeMillis()) / 3_600_000L }?.times(3_600_000L)
    val onClose = { if (!saving) onDismiss() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.schedule_sms)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(initial.recipient)
                OutlinedTextField(body, { body = it }, label = { Text(stringResource(R.string.scheduled_text)) },
                    maxLines = 4, modifier = Modifier.fillMaxWidth(), enabled = !saving)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(relative, { relative = true }, label = { Text(stringResource(R.string.schedule_after)) })
                    FilterChip(!relative, { relative = false }, label = { Text(stringResource(R.string.schedule_at)) })
                }
                if (relative) {
                    OutlinedTextField(hours, { hours = it }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text(stringResource(R.string.schedule_hours)) })
                } else {
                    TextButton(onClick = {
                        val value = Calendar.getInstance().apply { timeInMillis = at }
                        DatePickerDialog(context, { _, year, month, day ->
                            value.set(Calendar.YEAR, year)
                            value.set(Calendar.MONTH, month)
                            value.set(Calendar.DAY_OF_MONTH, day)
                            TimePickerDialog(context, { _, hour, minute ->
                                value.set(Calendar.HOUR_OF_DAY, hour)
                                value.set(Calendar.MINUTE, minute)
                                value.set(Calendar.SECOND, 0)
                                value.set(Calendar.MILLISECOND, 0)
                                at = value.timeInMillis
                            }, value.get(Calendar.HOUR_OF_DAY), value.get(Calendar.MINUTE), DateFormat.is24HourFormat(context)).show()
                        }, value.get(Calendar.YEAR), value.get(Calendar.MONTH), value.get(Calendar.DAY_OF_MONTH)).show()
                    }) { Text(formattedTime(at)) }
                }
                if (!exact && Build.VERSION.SDK_INT >= 31) {
                    Text(stringResource(R.string.schedule_inexact), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        try {
                            grant.launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null)))
                        } catch (_: android.content.ActivityNotFoundException) {
                            Toast.makeText(context, R.string.schedule_inexact, Toast.LENGTH_LONG).show()
                        }
                    }) { Text(stringResource(R.string.schedule_allow_exact)) }
                }
                if (error) Text(stringResource(R.string.schedule_error), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !saving) { Text(stringResource(android.R.string.cancel)) } },
        confirmButton = {
            TextButton(
                enabled = !saving && body.isNotBlank() && (if (relative) delayMillis != null else at > System.currentTimeMillis()),
                onClick = {
                    saving = true
                    val target = if (relative) System.currentTimeMillis() + requireNotNull(delayMillis) else at
                    val next = initial.copy(body = body, at = target)
                    scope.launch {
                        val success = try {
                            withContext(Dispatchers.IO) {
                                val ok = ScheduledSmsAlarms.store(context).schedule(initial.takeIf { editing }, next, System.currentTimeMillis()) {
                                    ScheduledSmsAlarms.arm(context, it)
                                }
                                if (ok && editing) ScheduledSmsAlarms.disarm(context, initial)
                                ok
                            }
                        } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { false }
                        saving = false
                        error = !success
                        if (success) onSaved()
                    }
                },
            ) { Text(stringResource(R.string.schedule_save)) }
        },
    )
}

@Composable
internal fun ScheduledOutboxButton(openFromNotification: Boolean = false, onDismiss: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var store by remember { mutableStateOf<ScheduledOutbox?>(null) }
    LaunchedEffect(context) {
        store = withContext(Dispatchers.IO) { runCatching { ScheduledSmsAlarms.store(context) }.getOrNull() }
    }
    val queue = store ?: return
    val allItems by queue.messages.collectAsState()
    val items = allItems.filterNot { it.undoSend }.sortedBy {
        it.phase == SendPhase.Pending || it.phase == SendPhase.Dispatching
    }
    if (items.isEmpty() && !openFromNotification) return
    var opened by remember { mutableStateOf(openFromNotification) }
    val close = { opened = false; onDismiss() }
    var edit by remember { mutableStateOf<ScheduledMessage?>(null) }
    val label = stringResource(R.string.schedule_count, items.size)
    if (!openFromNotification) IconButton(onClick = { opened = true }, modifier = Modifier.size(48.dp).semantics { contentDescription = label }) {
        BadgedBox(modifier = Modifier.clearAndSetSemantics { }, badge = {
            Badge { Text(java.text.NumberFormat.getIntegerInstance().format(items.size), maxLines = 1) }
        }) {
            Icon(painterResource(R.drawable.ic_schedule_sms), contentDescription = null)
        }
    }
    if (opened) {
        val view = LocalView.current
        DisposableEffect(view) {
            val lifecycle = view.findViewTreeLifecycleOwner()?.lifecycle
            var active = false
            val observer = LifecycleEventObserver { _, _ ->
                val resumed = lifecycle?.currentState == Lifecycle.State.RESUMED
                if (active != resumed) {
                    active = resumed
                    ScheduledAttentionNotifier.viewing(context, active)
                }
            }
            lifecycle?.addObserver(observer)
            onDispose {
                lifecycle?.removeObserver(observer)
                if (active) ScheduledAttentionNotifier.viewing(context, false)
            }
        }
    }
    val selected = edit
    if (selected != null && selected in items) {
        ScheduleMessageEditor(selected, true, { edit = null }, { edit = null })
    } else if (opened) {
        AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.scheduled_messages)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (items.isEmpty()) Text(stringResource(R.string.schedule_queue_empty))
                    items.forEach { item ->
                        Text(item.recipient, style = MaterialTheme.typography.titleSmall)
                        Text(item.body, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        Text(formattedTime(item.at), style = MaterialTheme.typography.labelMedium)
                        if (item.phase != SendPhase.Pending) {
                            Text(stringResource(when (item.phase) {
                                SendPhase.NeedsAttention -> R.string.schedule_attention
                                SendPhase.FailedInHistory -> R.string.schedule_failed_in_history
                                SendPhase.Unconfirmed -> R.string.schedule_unconfirmed
                                else -> R.string.schedule_dispatching
                            }))
                        }
                        if (item.phase != SendPhase.Dispatching) {
                            if (item.phase == SendPhase.Pending || item.phase == SendPhase.NeedsAttention) {
                                TextButton(onClick = { edit = item }) { Text(stringResource(R.string.schedule_edit)) }
                                TextButton(onClick = {
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) { runCatching {
                                            ScheduledSmsAlarms.dispatch(context, item.id, item.revision, true)
                                        }.getOrDefault(false) }
                                        if (!ok) Toast.makeText(context, R.string.schedule_send_error, Toast.LENGTH_LONG).show()
                                    }
                                }) { Text(stringResource(R.string.schedule_send_now)) }
                            }
                            TextButton(onClick = {
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) { runCatching {
                                        queue.cancel(item).also { if (it) ScheduledSmsAlarms.disarm(context, item) }
                                    }.getOrDefault(false) }
                                    if (!ok) Toast.makeText(context, R.string.schedule_error, Toast.LENGTH_LONG).show()
                                }
                            }) { Text(stringResource(R.string.schedule_remove)) }
                        }
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = { TextButton(onClick = close) { Text(stringResource(android.R.string.ok)) } },
        )
    }
}
