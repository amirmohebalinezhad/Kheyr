package com.kheyr.sms.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.domain.ConversationOrder

@Composable
internal fun ConversationOrderDialog(selected: ConversationOrder, onDismiss: () -> Unit, choose: (ConversationOrder) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.sort_conversations)) },
        text = {
            Column(Modifier.selectableGroup()) {
                ConversationOrder.entries.forEach { order ->
                    val label = when (order) {
                        ConversationOrder.Latest -> R.string.conversation_order_latest
                        ConversationOrder.Oldest -> R.string.conversation_order_oldest
                        ConversationOrder.Name -> R.string.conversation_order_name
                    }
                    Row(Modifier.fillMaxWidth().selectable(selected == order, role = Role.RadioButton, onClick = { choose(order) })
                        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected == order, onClick = null)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(label))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } })
}
