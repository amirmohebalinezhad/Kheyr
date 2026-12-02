package com.kheyr.sms.ui

import com.kheyr.sms.data.MessageDirection
import com.kheyr.sms.data.MessageStatus
import com.kheyr.sms.data.SmsMessage
import com.kheyr.sms.data.SmsThread
import com.kheyr.sms.telephony.SimCard
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationScreenMapperTest {
    private val mapper = ConversationScreenMapper()

    @Test fun categoriesRetainImportedRowsAndIntersectActiveSearch() {
        val source = listOf(
            incoming("older import").copy(id = 1),
            incoming("your order").copy(id = 2, categoryId = "delivery"),
            incoming("delivery update").copy(id = 3, categoryId = "delivery"),
            incoming("sale").copy(id = 4, categoryId = "advertising"),
            incoming("new server category").copy(id = 5, categoryId = "new-category"),
        )
        val rows = mapper.map(thread(), source, emptyList(), SmsComposerState()).messages
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), filterConversationRows(rows, null, null).map { it.id })
        assertEquals(listOf(1L), filterConversationRows(rows, ConversationCategory.Uncategorized, null).map { it.id })
        assertEquals(listOf(5L), filterConversationRows(rows, ConversationCategory.Other, null).map { it.id })
        assertEquals(listOf(3L), filterConversationRows(rows, ConversationCategory.Delivery, setOf(3, 4)).map { it.id })
    }

    @Test fun detailsUseEachMessagesAddressAndSubscription() {
        val sim = SimCard(11, 0, "Work", "Carrier")
        val known = incoming("hello").copy(address = "BANK", simSlot = 11)
        val removed = outgoing(MessageStatus.Sent, "reply").copy(id = 2L, simSlot = 20)
        val rows = mapper.map(thread().copy(simSlot = 11), listOf(known, removed), listOf(sim), SmsComposerState()).messages
        assertEquals("BANK", rows.first().address)
        assertEquals("Work", rows.first().simName)
        assertNull(rows.last().simName)
    }

    @Test fun sentOutgoingMessageDoesNotShowRetry() {
        val row = mapper.map(thread(), listOf(outgoing(MessageStatus.Sent, "hello")), emptyList(), SmsComposerState()).messages.single()

        assertFalse(row.showRetry)
        assertNull(row.copyableCode)
    }

    @Test fun deliveredOutgoingMessageDoesNotShowRetry() {
        val row = mapper.map(thread(), listOf(outgoing(MessageStatus.Delivered, "hello")), emptyList(), SmsComposerState()).messages.single()

        assertFalse(row.showRetry)
    }

    @Test fun failedOutgoingMessageShowsRetry() {
        val row = mapper.map(thread(), listOf(outgoing(MessageStatus.Failed, "hello")), emptyList(), SmsComposerState()).messages.single()

        assertTrue(row.showRetry)
        assertNull(row.copyableCode)
    }

    @Test fun incomingOtpMessageShowsCopyCode() {
        val row = mapper.map(
            thread(),
            listOf(incoming("Your verification code is 123456")),
            emptyList(),
            SmsComposerState(),
        ).messages.single()

        assertFalse(row.showRetry)
        assertTrue(row.copyableCode == "123456")
    }

    private fun thread() = SmsThread(
        id = 1L,
        address = "+15551234567",
        displayName = "Alice",
        lastMessage = "",
        lastMessageAt = Instant.parse("2026-01-01T00:00:00Z"),
    )

    private fun outgoing(status: MessageStatus, body: String) = SmsMessage(
        id = 1L,
        threadId = 1L,
        address = "+15551234567",
        body = body,
        timestamp = Instant.parse("2026-01-01T00:00:00Z"),
        direction = MessageDirection.Outgoing,
        status = status,
    )

    private fun incoming(body: String) = SmsMessage(
        id = 2L,
        threadId = 1L,
        address = "+15551234567",
        body = body,
        timestamp = Instant.parse("2026-01-01T00:00:01Z"),
        direction = MessageDirection.Incoming,
        status = MessageStatus.Received,
    )
}
