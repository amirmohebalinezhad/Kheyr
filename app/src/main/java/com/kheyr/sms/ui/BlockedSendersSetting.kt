package com.kheyr.sms.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.kheyr.sms.R
import com.kheyr.sms.preferences.BlockedSenderEntry

@Composable
internal fun BlockedSendersSetting(senders: List<BlockedSenderEntry>, onUnblock: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.blocked_senders)
    KheyrNavRow(
        icon = KheyrIcons.Shield,
        title = title,
        subtitle = stringResource(R.string.blocked_sender_summary),
        onClick = { open = true },
    )
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                if (senders.isEmpty()) {
                    Text(stringResource(R.string.no_blocked_senders))
                } else {
                    LazyColumn {
                        items(senders, key = { it.key }) { sender ->
                            val label = sender.address ?: stringResource(R.string.blocked_number_ending, sender.key)
                            val action = stringResource(R.string.unblock_address, label)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(label, Modifier.weight(1f))
                                TextButton(
                                    onClick = { onUnblock(sender.key) },
                                    modifier = Modifier.semantics { contentDescription = action },
                                ) { Text(stringResource(R.string.unblock_sender)) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.ok)) }
            },
        )
    }
}
