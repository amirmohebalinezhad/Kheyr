package com.kheyr.sms.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

class ReviewedPairingTest {
    @Test fun expiryAndNameAreRecheckedWhenTheUserApproves() {
        val code = PairingQrContent("test-session", "kheyr", 100)
        val sent = mutableListOf<Pair<String, String>>()
        val fake = { id: String, name: String -> sent.add(id to name) }
        assertEquals(PairingApproval.InvalidCode, approveReviewedPairing(code, "Office", 100, fake))
        assertEquals(PairingApproval.InvalidName, approveReviewedPairing(code, " ", 95, fake))
        assertEquals(PairingApproval.Paired, approveReviewedPairing(code, "  خانه  ", 99, fake))
        assertEquals(listOf("test-session" to "خانه"), sent)
    }
}
