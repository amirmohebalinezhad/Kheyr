package com.kheyr.sms.bale

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.kheyr.sms.data.SmsRepository
import com.kheyr.sms.onboarding.DefaultSmsRoleChecker
import com.kheyr.sms.telephony.OwnNumberResolver
import com.kheyr.sms.telephony.SimRepository
import com.kheyr.sms.telephony.SmsSendRequest
import com.kheyr.sms.telephony.SmsSender
import kotlinx.coroutines.CancellationException

internal suspend fun forwardOrdinarySms(context: Context, entry: BaleDelivery, sender: String, notice: BaleRouting.Notice): BaleReply {
    val phone = entry.phone?.let(::normalizedForwardPhone) ?: return BaleReply(BaleStatus.SmsUnavailable)
    if (ForwardingCondition(sender = phone).matches(sender, "") || OwnNumberResolver(context).isOwnNumber(phone)) {
        return BaleReply(BaleStatus.Canceled)
    }
    if (!DefaultSmsRoleChecker.isDefaultSmsApp(context) || ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
        return BaleReply(BaleStatus.SmsUnavailable)
    }
    val subscription = entry.subscriptionId
    if (subscription == null || SimRepository(context).activeSims().none { it.subscriptionId == subscription }) {
        return BaleReply(BaleStatus.SmsUnavailable)
    }
    val repository = SmsRepository(context)
    val content = BaleRouting.SMS_MARKER + notice.text
    var outgoingId: Long? = null
    var submitted = false
    return try {
        val id = repository.persistOutgoing(phone, content, subscription)
        outgoingId = id
        repository.markSending(id)
        repository.syncTelephonyMessagesByIds(listOf(id))
        SmsSender(context).send(SmsSendRequest(phone, content, subscription, id))
        submitted = true
        repository.notifyRefreshForTelephonyId(id)
        BaleReply(BaleStatus.SmsSubmitted)
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) {
        if (!submitted) outgoingId?.let { runCatching { repository.markFailed(it); repository.notifyRefreshForTelephonyId(it) } }
        BaleReply(if (submitted) BaleStatus.SmsSubmitted else BaleStatus.Unknown)
    }
}
