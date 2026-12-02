package com.kheyr.sms.ui

import com.kheyr.sms.data.MessageDirection
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConcealedVerificationTest {
    @Test fun masksReceivedVerificationAndLeavesOrdinaryReferencesVisible() {
        val incoming = MessageDirection.Incoming
        assertTrue(shouldConcealVerification(incoming, ConversationCategory.Uncategorized, "کد ورود شما: ۰۰۱۲۳۴"))
        assertTrue(shouldConcealVerification(incoming, ConversationCategory.Otp, "Check the app to approve"))
        assertFalse(shouldConcealVerification(incoming, ConversationCategory.Delivery, "کد رهگیری: ۱۲۳۴۵۶"))
        assertFalse(shouldConcealVerification(MessageDirection.Outgoing, ConversationCategory.Otp, "کد ورود ۵۴۳۲"))
    }
}
