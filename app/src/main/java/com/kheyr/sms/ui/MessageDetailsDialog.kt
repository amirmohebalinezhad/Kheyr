package com.kheyr.sms.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.data.MessageDirection
import com.kheyr.sms.data.MessageStatus
import com.kheyr.sms.data.AppDatabase
import com.kheyr.sms.domain.SpamClassification
import com.kheyr.sms.domain.SpamEvidence
import com.kheyr.sms.domain.SpamRuleType

@Composable
internal fun MessageDetailsDialog(row: ConversationMessageRow, onDismiss: () -> Unit) {
    val incoming = row.direction == MessageDirection.Incoming
    val dateTime = DateUtils.formatDateTime(
        LocalContext.current,
        row.timestamp.toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME,
    )
    val statusText = when (row.status) {
        MessageStatus.Received -> R.string.detail_received
        MessageStatus.Sending -> R.string.detail_sending
        MessageStatus.Sent -> R.string.detail_sent
        MessageStatus.Delivered -> R.string.detail_delivered
        MessageStatus.Failed -> R.string.detail_failed
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.message_details)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DetailField(R.string.detail_time, dateTime)
                DetailField(R.string.detail_direction, stringResource(if (incoming) R.string.detail_incoming else R.string.detail_outgoing))
                DetailField(if (incoming) R.string.detail_sender else R.string.detail_recipient, row.address)
                DetailField(R.string.detail_status, stringResource(statusText))
                row.simName?.let { DetailField(R.string.detail_sim, it) }
                if (incoming) ReceiptSpamDetails(row.id)
                else OutgoingPartDetails(row)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) }
        },
    )
}

@Composable
private fun OutgoingPartDetails(row: ConversationMessageRow) {
    val context = LocalContext.current
    val id = row.telephonyId
    val progress = if (id == null) null else remember(context, id, row.timestamp) {
        com.kheyr.sms.telephony.SmsPartProgress.observe(context, id, row.timestamp.toEpochMilli())
    }.collectAsState(initial = null).value
    val details = if (progress == null) stringResource(R.string.part_report_unavailable) else buildList {
        add(stringResource(R.string.part_report_accepted, progress.accepted, progress.total))
        add(stringResource(R.string.part_report_delivered, progress.delivered, progress.total))
        if (progress.sendFailures > 0) add(stringResource(R.string.part_report_send_failed, progress.sendFailures))
        if (progress.deliveryFailures > 0) add(stringResource(R.string.part_report_delivery_failed, progress.deliveryFailures))
        if (progress.interrupted) add(stringResource(R.string.part_report_interrupted))
        if (progress.delivered + progress.deliveryFailures < progress.total) add(stringResource(R.string.part_report_missing))
    }.joinToString("\n")
    DetailField(R.string.part_report_title, details)
}

@Composable
private fun ReceiptSpamDetails(id: Long) {
    val context = LocalContext.current
    val details by remember(context, id) { AppDatabase.getInstance(context).smsDao().observeSpamDetails(id) }
        .collectAsState(initial = null)
    val record = details ?: return
    val evidence = remember(record.receiptEvidence) { SpamEvidence.decode(record.receiptEvidence) }
    val lines = mutableListOf<String>()
    if (record.manuallyMarkedSpam == true) lines += stringResource(R.string.spam_explain_manual)
    if (record.userNotSpam == true) lines += stringResource(R.string.spam_explain_restored)
    if (evidence == null) {
        lines += stringResource(R.string.spam_explain_unknown)
    } else {
        val result = when (evidence.classification) {
            SpamClassification.Spam -> R.string.spam_verdict_spam
            SpamClassification.Suspicious -> R.string.spam_verdict_suspicious
            SpamClassification.Normal -> R.string.spam_verdict_normal
        }
        lines += stringResource(R.string.spam_explain_score, stringResource(result), record.spamScore, evidence.threshold, evidence.version)
        if (evidence.weights.isEmpty()) lines += stringResource(R.string.spam_no_match)
        evidence.weights.forEach { (type, points) ->
            val label = when (type) {
                SpamRuleType.SenderExact -> R.string.spam_reason_exact
                SpamRuleType.SenderContains -> R.string.spam_reason_sender
                SpamRuleType.NumberPrefix -> R.string.spam_reason_prefix
                SpamRuleType.MessageKeyword -> R.string.spam_reason_keyword
                SpamRuleType.MessageRegex -> R.string.spam_reason_pattern
                SpamRuleType.UrlDetected -> R.string.spam_reason_url
                SpamRuleType.SuspiciousLinkPattern -> R.string.spam_reason_link
                SpamRuleType.SenderNotInContacts -> R.string.spam_reason_contact
                SpamRuleType.OtpRegex -> R.string.spam_reason_code
                SpamRuleType.KnownSafeSender -> R.string.spam_reason_safe
                SpamRuleType.ShortCode -> R.string.spam_reason_short
            }
            lines += if (type == SpamRuleType.KnownSafeSender) stringResource(label)
                else stringResource(R.string.spam_reason_weight, stringResource(label), points)
        }
    }
    DetailField(R.string.spam_explain_heading, lines.joinToString("\n"))
}

@Composable
private fun DetailField(label: Int, value: String) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
