package com.kheyr.sms.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.util.CopyableSegment
import com.kheyr.sms.util.CopyableSegmentKind

/**
 * Message long-press menu. A sheet keeps the options reachable one-handed and lets each detected
 * phone / IBAN / card number offer its own actions without cramming icon buttons into the bubble.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessageCopyMenuDialog(
    body: String,
    segments: List<CopyableSegment>,
    onDismiss: () -> Unit,
    onCopy: (String) -> Unit,
    onCopyAmount: (String) -> Unit,
    onSelect: () -> Unit,
    onSelectText: () -> Unit,
    onShare: () -> Unit,
    onDetails: () -> Unit,
    onAddToCalendar: () -> Unit,
    onEmail: (String) -> Unit,
    onCall: (String) -> Unit = {},
    onSms: (String) -> Unit = {},
    messageId: Long? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        dragHandle = { androidx.compose.material3.BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Message options",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            KheyrCard(modifier = Modifier.fillMaxWidth()) {
                CopyActionRow(
                    title = "Copy full message",
                    subtitle = "Keep the whole conversation bubble",
                    onClick = { onCopy(body) },
                )
            }
            TextButton(onClick = onSelect, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.select_message_texts))
            }
            TextButton(onClick = onSelectText, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.message_select_part))
            }
            TextButton(onClick = onShare, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.share_message))
            }
            TextButton(onClick = onDetails, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.message_details))
            }
            if (messageId != null) MessageBookmarkButton(messageId, onDismiss)
            if (messageId != null) MessageReminderButton(messageId, onDismiss)
            TextButton(onClick = onAddToCalendar, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.add_message_to_calendar))
            }
            segments.forEach { segment ->
                val isIranianIban = segment.kind == CopyableSegmentKind.Iban && segment.normalized.startsWith("IR")
                KheyrCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            text = segmentLabel(segment),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = segment.normalized,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(
                            modifier = Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SegmentAction(
                                label = when {
                                    isIranianIban -> "Copy IBAN"
                                    segment.kind == CopyableSegmentKind.Amount -> stringResource(R.string.copy_message_amount)
                                    else -> stringResource(R.string.copy_value)
                                },
                                icon = null,
                                onClick = { if (segment.kind == CopyableSegmentKind.Amount) onCopyAmount(segment.raw) else onCopy(segment.normalized) },
                            )
                            if (segment.kind == CopyableSegmentKind.Email) {
                                SegmentAction(
                                    label = stringResource(R.string.compose_email),
                                    icon = null,
                                    onClick = { onEmail(segment.normalized) },
                                )
                            }
                            if (isIranianIban) {
                                SegmentAction(
                                    label = "Copy digits",
                                    icon = null,
                                    onClick = { onCopy(segment.normalized.drop(2)) },
                                )
                            }
                            if (segment.kind == CopyableSegmentKind.Phone) {
                                SegmentAction(
                                    label = "Call",
                                    icon = Icons.Default.Call,
                                    onClick = { onCall(segment.normalized) },
                                )
                                SegmentAction(
                                    label = "Message",
                                    icon = Icons.AutoMirrored.Filled.Send,
                                    onClick = { onSms(segment.normalized) },
                                )
                            }
                        }
                    }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CopyActionRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(onClick = onClick, color = androidx.compose.ui.graphics.Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            KheyrIconTile(
                icon = KheyrIcons.Copy,
                size = 38.dp,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                imageVector = KheyrIcons.Copy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SegmentAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(11.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f),
        contentColor = MaterialTheme.colorScheme.primary,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
            }
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun segmentLabel(segment: CopyableSegment): String = when (segment.kind) {
    CopyableSegmentKind.Amount -> stringResource(R.string.message_amount)
    CopyableSegmentKind.Email -> stringResource(R.string.email_address)
    CopyableSegmentKind.Phone -> "Phone number"
    CopyableSegmentKind.Iban -> "IBAN"
    CopyableSegmentKind.CardNumber -> "Card number"
}
