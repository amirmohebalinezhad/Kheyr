package com.kheyr.sms.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.data.AppDatabase
import com.kheyr.sms.data.SmsThread
import com.kheyr.sms.domain.PinnedOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun PinOrderDialog(
    initial: List<SmsThread>,
    manual: Boolean,
    save: suspend (List<Long>) -> Boolean,
    onSaved: (Boolean) -> Unit,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pins by remember(context) { AppDatabase.getInstance(context).smsDao().observePinList() }.collectAsState(initial = null)
    var draft by rememberSaveable { mutableStateOf<List<Long>>(ArrayList(initial.map { it.id })) }
    val names = remember(initial) { initial.associate { it.id to it.displayName.ifBlank { it.address } } }
    val live = pins.orEmpty()
    val ordered = remember(live, draft) { PinnedOrder.reconcile(draft, live.map { it.id }) }
    val byId = remember(live) { live.associateBy { it.id } }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val close = { if (!busy) dismiss() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.pin_arrange)) },
        text = {
            Column {
                if (pins == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (pins != null && ordered.size < 2) Text(stringResource(R.string.pin_arrange_empty))
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    itemsIndexed(ordered, key = { _, id -> id }) { index, id ->
                        val name = names[id] ?: byId.getValue(id).displayName
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text(name, Modifier.weight(1f), maxLines = 2)
                            IconButton(enabled = !busy && index > 0, onClick = {
                                draft = ArrayList(PinnedOrder.move(ordered, id, -1))
                            }) { Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.pin_move_up, name)) }
                            IconButton(enabled = !busy && index + 1 < ordered.size, onClick = {
                                draft = ArrayList(PinnedOrder.move(ordered, id, 1))
                            }) { Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.pin_move_down, name)) }
                        }
                    }
                }
                if (manual) TextButton(enabled = !busy, onClick = { onSaved(false) }) { Text(stringResource(R.string.pin_auto_order)) }
                if (error) Text(stringResource(R.string.pin_order_error), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && ordered.size >= 2, onClick = {
                busy = true
                scope.launch {
                    val saved = try { save(ordered) } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                    busy = false
                    if (saved) onSaved(true) else error = true
                }
            }) { Text(stringResource(R.string.pin_save_order)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text(stringResource(android.R.string.cancel)) } },
    )
}
