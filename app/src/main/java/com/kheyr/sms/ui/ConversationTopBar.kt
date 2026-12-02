package com.kheyr.sms.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.data.SmsThread

@Composable
fun ConversationTopBar(
    thread: SmsThread,
    headerSubtitle: String?,
    callEnabled: Boolean,
    onNavigateBack: () -> Unit,
    onSearchToggle: () -> Unit,
    onDatePickerOpen: (() -> Unit)?,
    onCall: () -> Unit,
    onEditLabel: () -> Unit,
    senderLabel: String?,
    modifier: Modifier = Modifier,
) {
    val title = thread.displayName.ifBlank { thread.address }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val secondaryActions = listOf(callEnabled, onDatePickerOpen != null).count { it }
        val layout = conversationToolbarLayout(maxWidth.value, LocalDensity.current.fontScale, secondaryActions)
        val stacked = layout == ConversationToolbarLayout.Stacked
        val full = layout == ConversationToolbarLayout.Full
        val actions: @Composable () -> Unit = {
            if (full && onDatePickerOpen != null) {
                KheyrIconButton(Icons.Default.DateRange, stringResource(R.string.jump_date), onDatePickerOpen, size = 48.dp)
            }
            ScheduledOutboxButton()
            KheyrIconButton(Icons.Default.Search, stringResource(R.string.conversation_search_action), onSearchToggle, size = 48.dp)
            if (full && callEnabled) {
                KheyrIconButton(Icons.Default.Call, stringResource(R.string.conversation_call_action), onCall, size = 48.dp)
            }
            if (!full) {
                var open by remember(thread.id) { mutableStateOf(false) }
                Box {
                    KheyrIconButton(Icons.Default.MoreVert, stringResource(R.string.conversation_actions_menu), { open = true }, size = 48.dp)
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        if (onDatePickerOpen != null) DropdownMenuItem(text = { Text(stringResource(R.string.jump_date)) },
                            onClick = { open = false; onDatePickerOpen() })
                        if (callEnabled) DropdownMenuItem(text = { Text(stringResource(R.string.conversation_call_action)) },
                            onClick = { open = false; onCall() })
                        DropdownMenuItem(text = { Text(stringResource(R.string.sender_label)) },
                            onClick = { open = false; onEditLabel() })
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = if (full) 8.dp else 4.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (stacked) 48.dp else 64.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KheyrIconButton(
                    Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.conversation_back_action), onNavigateBack,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f), size = 48.dp,
                )
                if (full) {
                    ContactAvatar(title, thread.contactPhotoUri, Modifier.clearAndSetSemantics { }, size = 40.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Column(
                    Modifier.weight(1f).heightIn(min = 48.dp)
                        .clickable(onClickLabel = stringResource(R.string.sender_label), onClick = onEditLabel)
                        .padding(horizontal = 4.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        maxLines = if (stacked) 2 else 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(senderLabel ?: stringResource(R.string.label_add), "SMS", headerSubtitle).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (stacked) 2 else 1, overflow = TextOverflow.Ellipsis)
                }
                if (!stacked) actions()
            }
            if (stacked) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) { actions() }
        }
    }
}
