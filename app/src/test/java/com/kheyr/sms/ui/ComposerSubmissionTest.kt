package com.kheyr.sms.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerSubmissionTest {
    @Test fun consentAppliesOnlyToTheReviewedRecipientTextAndSim() {
        val reviewed = ComposerSubmission("12345", "پیام طولانی", 7)
        assertTrue(reviewed.stillMatches("12345", "پیام طولانی", 7))
        assertFalse(reviewed.stillMatches("12345", "پیام تازه", 7))
        assertFalse(reviewed.stillMatches("12345", "پیام طولانی", 8))
        assertFalse(reviewed.stillMatches("54321", "پیام طولانی", 7))
        assertFalse(reviewed.stillMatches("12345", "پیام طولانی", null))
    }
}
