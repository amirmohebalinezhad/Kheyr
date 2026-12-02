package com.kheyr.sms.telephony

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.ContentUris
import android.provider.Telephony
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import com.kheyr.sms.data.SmsRepository
import com.kheyr.sms.receiver.SmsSendStatusReceiver

class SmsSender(private val context: Context) {
    /** Store and expose the outbox row before handing a new message to the radio. */
    suspend fun sendNew(repository: SmsRepository, request: SmsSendRequest, onRecorded: (Long) -> Unit) {
        val id = repository.persistOutgoing(request.recipient, request.body, request.subscriptionId)
        onRecorded(id)
        repository.markSending(id)
        repository.syncTelephonyMessagesByIds(listOf(id))
        send(request.copy(messageId = id))
    }

    fun send(request: SmsSendRequest): SmsSendResult {
        require(request.recipient.isNotBlank()) { "recipient is required" }
        require(request.body.isNotBlank()) { "message body is required" }

        val smsManager = request.subscriptionId?.let { subscriptionId ->
            @Suppress("DEPRECATION")
            SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
        } ?: run {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }

        val parts = smsManager.divideMessage(request.body)
        val messageId = request.messageId?.takeIf { it > 0 }
        val attempt = messageId?.let {
            val date = runCatching {
                context.contentResolver.query(ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, it),
                    arrayOf(Telephony.Sms.DATE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getLong(0) else null
                }
            }.getOrNull()
            SmsPartProgress.begin(context, it, parts.size, date)
        }
        val sentIntents = parts.indices.map { index ->
            statusIntent(ACTION_SMS_SENT, request, attempt?.token, index, parts.size)
        }
        val deliveryIntents = parts.indices.map { index ->
            statusIntent(ACTION_SMS_DELIVERED, request, attempt?.token, index, parts.size)
        }
        try { smsManager.sendMultipartTextMessage(
            request.recipient,
            null,
            parts,
            ArrayList(sentIntents),
            ArrayList(deliveryIntents),
        ) } catch (e: RuntimeException) {
            if (messageId != null && attempt != null) SmsPartProgress.interrupted(context, messageId, attempt.token)
            throw e
        }
        return SmsSendResult(parts = parts.size, subscriptionId = request.subscriptionId)
    }

    internal fun statusIntent(action: String, request: SmsSendRequest, token: String?, partIndex: Int, partCount: Int): PendingIntent {
        val identity = Uri.Builder().scheme("kheyr-sms-status").authority("part")
            .appendPath(token ?: "untracked").appendPath(partIndex.toString()).build()
        // Android supplies the delivery-report PDU via fill-in extras. Only that explicit broadcast needs mutability.
        val flags = if (action == ACTION_SMS_DELIVERED) {
            if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        } else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, SmsSendStatusReceiver::class.java).setAction(action).setData(identity)
                .putExtra(EXTRA_MESSAGE_ID, request.messageId)
                .putExtra(EXTRA_ATTEMPT, token)
                .putExtra(EXTRA_PART_INDEX, partIndex)
                .apply {
                    if (request.scheduledId != null) {
                        putExtra(EXTRA_SCHEDULE_ID, request.scheduledId)
                        putExtra(EXTRA_SCHEDULE_REVISION, request.scheduledRevision)
                    }
                }
                .putExtra(EXTRA_PART_COUNT, partCount),
            PendingIntent.FLAG_UPDATE_CURRENT or flags,
        )
    }

    companion object {
        const val ACTION_SMS_SENT = "com.kheyr.sms.action.SMS_SENT"
        const val ACTION_SMS_DELIVERED = "com.kheyr.sms.action.SMS_DELIVERED"
        const val EXTRA_MESSAGE_ID = "message_id"
        const val EXTRA_ATTEMPT = "attempt"
        const val EXTRA_PART_INDEX = "part_index"
        const val EXTRA_PART_COUNT = "part_count"
        const val EXTRA_SCHEDULE_ID = "schedule_id"
        const val EXTRA_SCHEDULE_REVISION = "schedule_revision"
    }
}
