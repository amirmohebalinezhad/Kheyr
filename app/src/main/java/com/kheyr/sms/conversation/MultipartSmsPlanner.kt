package com.kheyr.sms.conversation

import android.telephony.SmsManager
import android.telephony.SmsMessage

internal data class MultipartSmsPlan(val segmentCount: Int, val unitsRemaining: Int?) {
    val showCounter: Boolean get() = segmentCount > 1 || (unitsRemaining != null && unitsRemaining <= 10)

    companion object {
        @Suppress("DEPRECATION")
        fun forDraft(draft: String, subscriptionId: Int?): MultipartSmsPlan? {
            // The sender trims the draft before handing it to the modem.
            val text = draft.trim()
            if (text.isEmpty()) return null
            return try {
                val manager = subscriptionId?.let { SmsManager.getSmsManagerForSubscriptionId(it) }
                    ?: SmsManager.getDefault()
                val parts = manager.divideMessage(text).size
                val length = SmsMessage.calculateLength(text, false)
                // calculateLength uses the default network's encoding. Show the selected SIM's
                // actual part count alone if its segmentation disagrees.
                MultipartSmsPlan(parts, length[2].takeIf { length[0] == parts })
            } catch (_: UnsupportedOperationException) {
                null // SMS telephony is optional on tablets.
            } catch (_: SecurityException) {
                null
            }
        }
    }
}
