package com.kheyr.sms.ui

import com.kheyr.sms.data.SmsThread
import com.kheyr.sms.telephony.SimCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ThreadListFilterTest {
    @Test fun simFilterUsesLastSubscriptionIdAndClearsWhenThatSubscriptionDisappears() {
        val sim = SimCard(42, 0, "Work", "Carrier")
        val personal = SimCard(88, 1, "Personal", "Carrier")
        assertEquals(42, activeLastSimFilter(42, listOf(sim, personal)))
        assertEquals(null, activeLastSimFilter(42, listOf(personal)))
        assertEquals(null, activeLastSimFilter(42, listOf(personal, personal.copy(subscriptionId = 99))))
        assertTrue(thread().copy(simSlot = 42).matchesLastSim(42))
        assertFalse(thread().copy(simSlot = 0).matchesLastSim(42))
        assertFalse(thread().matchesLastSim(42))
        assertTrue(thread().matchesLastSim(null))
    }

    @Test
    fun allFoldersOfferNeedsReplyAlongsideTheirExistingFilters() {
        val filters = listOf(ThreadListFilter.All, ThreadListFilter.Unread, ThreadListFilter.NeedsReply)
        assertEquals(filters, ThreadFolder.Archived.listFilters())
        assertEquals(filters, ThreadFolder.Spam.listFilters())
        assertEquals(ThreadListFilter.entries, ThreadFolder.Inbox.listFilters())
        assertEquals(listOf(ThreadListFilter.All, ThreadListFilter.NeedsReply), ThreadFolder.Pinned.listFilters())
    }

    private fun thread(
        displayName: String = "09121234567",
        address: String = "09121234567",
        unreadCount: Int = 0,
    ) = SmsThread(
        id = 1L,
        address = address,
        displayName = displayName,
        lastMessage = "hi",
        lastMessageAt = Instant.now(),
        unreadCount = unreadCount,
    )

    @Test
    fun allMatchesEveryThread() {
        assertTrue(ThreadListFilter.All.matches(thread()))
        assertTrue(ThreadListFilter.All.matches(thread(unreadCount = 3)))
    }

    @Test
    fun unreadMatchesOnlyUnreadThreads() {
        assertTrue(ThreadListFilter.Unread.matches(thread(unreadCount = 2)))
        assertFalse(ThreadListFilter.Unread.matches(thread()))
    }

    @Test fun needsReplyRequiresReachableSenderAndIsIndependentOfUnreadCount() {
        val read = thread(address = "۰۹۱۲۳۴۵۶۷۸۹").copy(lastRelevantIncoming = true)
        assertTrue(ThreadListFilter.NeedsReply.matches(read))
        assertFalse(ThreadListFilter.Unread.matches(read))
        assertTrue(ThreadListFilter.NeedsReply.matches(read.copy(unreadCount = 3)))
        assertFalse(ThreadListFilter.NeedsReply.matches(read.copy(address = "MALIAT")))
        assertFalse(ThreadListFilter.NeedsReply.matches(read.copy(address = "")))
        assertFalse(ThreadListFilter.NeedsReply.matches(read.copy(unreadCount = 5, lastRelevantIncoming = false)))
    }

    @Test
    fun contactsMatchesNamedThreads() {
        assertTrue(ThreadListFilter.Contacts.matches(thread(displayName = "Ali", address = "09121234567")))
        assertFalse(ThreadListFilter.Contacts.matches(thread()))
    }

    @Test fun unknownSendersRequiresAnAddressBookLookupAndNotMerelyAMissingName() {
        assertFalse(ThreadListFilter.UnknownSenders.matches(thread()))
        assertFalse(ThreadListFilter.UnknownSenders.matches(thread().copy(isSavedContact = true)))
        val renamed = thread(displayName = "Old contact name").copy(isSavedContact = false)
        assertTrue(ThreadListFilter.UnknownSenders.matches(renamed))
        assertFalse(ThreadListFilter.Contacts.matches(renamed))
        assertFalse(ThreadListFilter.UnknownSenders in ThreadFolder.Inbox.listFilters(contactsAvailable = false))
    }
}
