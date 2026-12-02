package com.kheyr.sms.preferences

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * B-19 blocking is only useful if the address the user blocks in the UI matches the address the
 * carrier puts in the PDU. Those are formatted differently far more often than not, so the block
 * list is keyed by match key rather than by the raw string.
 */
@RunWith(RobolectricTestRunner::class)
class BlockedSenderTest {
    private val preferences = AppPreferences(ApplicationProvider.getApplicationContext<Context>())

    @Test fun previouslyBlockedPersianDigitsStillMatchAndCanBeUnblocked() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("kheyr_prefs", Context.MODE_PRIVATE).edit()
            .putStringSet("blocked_senders", setOf("۹۱۲۳۴۵۶۷۸۹")).commit()
        assertTrue(preferences.isBlockedSender("+989123456789"))
        assertEquals(listOf(BlockedSenderEntry("9123456789", null)), preferences.blockedSenders())
        preferences.setBlockedSender("09123456789", blocked = false)
        assertFalse(preferences.isBlockedSender("۰۹۱۲۳۴۵۶۷۸۹"))
    }

    @Test fun preservesOriginalAddressAndListsBlockedSendersWithoutAConversation() {
        preferences.setBlockedSender("+98 912-345-6789", true)
        preferences.setBlockedSender("MyBank", true)
        assertTrue(preferences.blockedSenders().contains(BlockedSenderEntry("9123456789", "+98 912-345-6789")))
        assertTrue(preferences.blockedSenders().contains(BlockedSenderEntry("MYBANK", "MyBank")))
        preferences.setBlockedSender("9123456789", false)
        assertFalse(preferences.blockedSenders().any { it.key == "9123456789" })
    }

    @Test fun blockingAFormattedNumberBlocksTheCarriersFormOfIt() {
        preferences.setBlockedSender("(555) 123-4567", blocked = true)

        assertTrue(preferences.isBlockedSender("+15551234567"))
        assertTrue(preferences.isBlockedSender("555-123-4567"))
    }

    @Test fun unblockingUsesTheSameKeySoItActuallyUnblocks() {
        preferences.setBlockedSender("+15551234567", blocked = true)
        preferences.setBlockedSender("(555) 123-4567", blocked = false)

        assertFalse(preferences.isBlockedSender("+15551234567"))
    }

    @Test fun distinctAlphanumericSendersDoNotBlockEachOther() {
        preferences.setBlockedSender("VERIFY", blocked = true)

        assertTrue(preferences.isBlockedSender("verify"))
        assertFalse(preferences.isBlockedSender("CHASE"))
        assertFalse(preferences.isBlockedSender("+15551234567"))
    }
}
