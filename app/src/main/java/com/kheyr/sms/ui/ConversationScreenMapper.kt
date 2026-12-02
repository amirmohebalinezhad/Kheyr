package com.kheyr.sms.ui

import com.kheyr.sms.data.MessageDirection
import com.kheyr.sms.contacts.PhoneNumberNormalizer
import com.kheyr.sms.data.MessageStatus
import com.kheyr.sms.util.ConversationDates
import com.kheyr.sms.util.OtpDetector
import com.kheyr.sms.data.SmsMessage
import com.kheyr.sms.data.SmsThread
import com.kheyr.sms.telephony.SimCard
import com.kheyr.sms.telephony.SimBadgeResolver
import java.time.Instant

data class ConversationMessageRow(
    val id: Long,
    val body: String,
    val layout: ConversationBubbleLayout,
    val timeLabel: String,
    val showRetry: Boolean,
    val copyableCode: String?,
    val timestamp: Instant = Instant.EPOCH,
    val direction: MessageDirection = MessageDirection.Incoming,
    val status: MessageStatus = MessageStatus.Received,
    val address: String = "",
    val simName: String? = null,
    val category: ConversationCategory = ConversationCategory.Uncategorized,
    val telephonyId: Long? = null,
)

data class ConversationScreenModel(
    val threadId: Long,
    val header: ConversationHeader,
    val messages: List<ConversationMessageRow>,
    val composer: SmsComposerState,
)

class ConversationScreenMapper(
    private val headerMapper: ConversationHeaderMapper = ConversationHeaderMapper(),
) {
    fun map(
        thread: SmsThread,
        messages: List<SmsMessage>,
        sims: List<SimCard>,
        composer: SmsComposerState,
        dates: ConversationDates = ConversationDates(),
    ): ConversationScreenModel =
        ConversationScreenModel(
            threadId = thread.id,
            header = header(thread, messages.size, sims),
            messages = messages.map { mapMessage(it, sims, dates) },
            composer = composer,
        )

    // Header-only mapping for the conversation top bar, so it doesn't map every message body
    // (date formatting + OTP regex) just to read the subtitle.
    fun header(thread: SmsThread, messageCount: Int, sims: List<SimCard>): ConversationHeader =
        headerMapper.map(
            ConversationHeaderInput(
                address = thread.address,
                displayName = thread.displayName,
                subscriptionId = thread.simSlot,
                messageCount = messageCount,
                photoUri = thread.contactPhotoUri,
            ),
            sims,
        )

    private fun mapMessage(message: SmsMessage, sims: List<SimCard>, dates: ConversationDates): ConversationMessageRow = ConversationMessageRow(
        id = message.id,
        body = message.body,
        layout = ConversationBubbleLayoutResolver.resolve(message.direction, message.body),
        timeLabel = dates.messageTime(message.timestamp),
        showRetry = message.direction == MessageDirection.Outgoing && message.status == MessageStatus.Failed &&
            PhoneNumberNormalizer.supportsSmsReply(message.address),
        copyableCode = if (message.direction == MessageDirection.Incoming) {
            OtpDetector.findCopyableCode(message.body)
        } else {
            null
        },
        timestamp = message.timestamp,
        direction = message.direction,
        status = message.status,
        address = message.address,
        simName = SimBadgeResolver.badge(message.simSlot, sims),
        category = ConversationCategory.from(message.categoryId),
        telephonyId = message.telephonyId,
    )
}
