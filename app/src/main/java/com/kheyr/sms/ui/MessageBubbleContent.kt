package com.kheyr.sms.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kheyr.sms.R
import com.kheyr.sms.data.MessageDirection
import com.kheyr.sms.data.MessageStatus
import com.kheyr.sms.util.MessageCopyableSegmentDetector
import com.kheyr.sms.util.CopyableSegmentKind
import com.kheyr.sms.util.copySensitiveText

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubbleContent(
    row: ConversationMessageRow,
    highlight: String?,
    onRetry: () -> Unit,
    emojiStyle: Boolean,
    selecting: Boolean,
    onSelect: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showCopyMenu by remember { mutableStateOf(false) }
    var showTextSelection by remember(row.id, row.body) { mutableStateOf(false) }
    var showDetails by rememberSaveable(row.id) { mutableStateOf(false) }
    val copyableSegments = remember(row.body) { MessageCopyableSegmentDetector.findAll(row.body) }
    val bubbleModifier = Modifier
        .widthIn(max = 300.dp)
        .then(if (selecting) Modifier else Modifier.combinedClickable(onClick = {}, onLongClick = { showCopyMenu = true }))

    if (showDetails) {
        MessageDetailsDialog(row, onDismiss = { showDetails = false })
    }
    if (showTextSelection) MessageTextSelectionDialog(row.body) { showTextSelection = false }
    if (showCopyMenu) {
        MessageCopyMenuDialog(
            messageId = row.id,
            body = row.body,
            segments = copyableSegments,
            onSelect = {
                showCopyMenu = false
                onSelect()
            },
            onSelectText = { showCopyMenu = false; showTextSelection = true },
            onDismiss = { showCopyMenu = false },
            onDetails = {
                showCopyMenu = false
                showDetails = true
            },
            onAddToCalendar = {
                val event = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
                    putExtra(CalendarContract.Events.TITLE, context.getString(R.string.message_event_title, row.address))
                    putExtra(CalendarContract.Events.DESCRIPTION, row.body)
                }
                try {
                    context.startActivity(event)
                    showCopyMenu = false
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.no_calendar_app, Toast.LENGTH_SHORT).show()
                }
            },
            onCopy = { text ->
                if (text == row.body && copyableSegments.any { it.kind == CopyableSegmentKind.Amount }) {
                    copySensitiveText(context, text, context.getString(R.string.message_amount))
                } else if (row.copyableCode != null && text == row.body) {
                    copySensitiveText(context, text)
                } else {
                    clipboard.setText(AnnotatedString(text))
                }
                showCopyMenu = false
            },
            onCopyAmount = { amount ->
                copySensitiveText(context, amount, context.getString(R.string.message_amount))
                showCopyMenu = false
            },
            onShare = {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, row.body)
                }
                context.startActivity(Intent.createChooser(share, null))
                showCopyMenu = false
            },
            onEmail = { address ->
                try {
                    context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", address, null)))
                    showCopyMenu = false
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.no_email_app, Toast.LENGTH_SHORT).show()
                }
            },
            onCall = { number ->
                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
                showCopyMenu = false
            },
            onSms = { number ->
                context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")))
                showCopyMenu = false
            },
        )
    }

    val contentColor = LocalContentColor.current
    val outgoing = row.direction == MessageDirection.Outgoing
    val metaColor = contentColor.copy(alpha = 0.72f)
    val horizontal = if (outgoing) Alignment.End else Alignment.Start

    Column(
        modifier = bubbleModifier,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        horizontalAlignment = horizontal,
    ) {
        if (emojiStyle) {
            val scale = LocalMessageTextSize.current / 16f
            Text(
                row.body,
                fontSize = (34 * scale).sp,
                lineHeight = (42 * scale).sp,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge.copy(
                    color = contentColor,
                    textDirection = MessageTextDirection.resolve(row.body),
                ),
            )
        } else {
            HighlightedMessageText(
                text = row.body,
                highlight = highlight,
                linksEnabled = !selecting,
                linkColor = if (outgoing) contentColor else MaterialTheme.colorScheme.primary,
                highlightColor = if (outgoing) {
                    contentColor.copy(alpha = 0.24f)
                } else {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                },
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = row.timeLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = metaColor,
            )
            if (outgoing) {
                when (row.status) {
                    MessageStatus.Sending -> CircularProgressIndicator(
                        modifier = Modifier.size(9.dp),
                        strokeWidth = 1.2.dp,
                        color = metaColor,
                    )
                    MessageStatus.Sent -> MessageTicks(color = metaColor, double = false)
                    MessageStatus.Delivered -> MessageTicks(color = metaColor, double = true)
                    MessageStatus.Failed -> Text(
                        text = "Not sent",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = contentColor.copy(alpha = 0.9f),
                        fontWeight = FontWeight.Bold,
                    )
                    MessageStatus.Received -> Unit
                }
            }
        }
        if (!selecting) row.copyableCode?.let { code ->
            Surface(
                onClick = { copySensitiveText(context, code) },
                shape = RoundedCornerShape(9.dp),
                color = contentColor.copy(alpha = 0.12f),
                contentColor = contentColor,
                modifier = Modifier.padding(top = 2.dp),
            ) {
                Text(
                    text = "Copy code  ·  $code",
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (row.showRetry && !selecting) {
            TextButton(
                onClick = onRetry,
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                modifier = Modifier.padding(top = 2.dp),
            ) {
                Icon(
                    Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = contentColor,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
