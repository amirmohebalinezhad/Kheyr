package com.kheyr.sms.ui

import com.kheyr.sms.data.MessageDirection
import com.kheyr.sms.data.MessageStatus
import com.kheyr.sms.data.SmsMessage
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationTimelineTest {
    private val zone = ZoneId.of("UTC")
    private val now = Instant.parse("2026-01-10T12:00:00Z")

    private fun row(id: Long, at: String) = ConversationMessageRow(
        id = id,
        body = "Message $id",
        layout = ConversationBubbleLayout(
            alignment = BubbleAlignment.Start,
            showBubble = true,
            emphasizeEmoji = false,
        ),
        timeLabel = "12:00",
        showRetry = false,
        copyableCode = null,
        timestamp = Instant.parse(at),
        direction = MessageDirection.Incoming,
        status = MessageStatus.Received,
    )

    @Test fun arrivalsNeverOverrideExplicitNavigationOrInterruptSomeoneScrolling() {
        assertEquals(ArrivalScroll.KeepPosition, arrivalScroll(true, true, true, false))
        assertEquals(ArrivalScroll.OpenTarget, arrivalScroll(false, true, true, false))
        assertEquals(ArrivalScroll.KeepPosition, arrivalScroll(false, false, false, false))
        assertEquals(ArrivalScroll.KeepPosition, arrivalScroll(false, false, true, true))
        assertEquals(ArrivalScroll.FollowLatest, arrivalScroll(false, false, true, false))
    }

    @Test fun copiedRowsRetainExactBodiesInChronologicalOrderIncludingTimestampTies() {
        val at = "2026-01-10T12:00:00Z"
        val rows = listOf(row(4, at).copy(body = "  last\nline"), row(3, at).copy(body = "۰۰۴۲"),
            row(9, "2026-01-09T12:00:00Z").copy(body = "first"), row(1, at))
        val selection = linkedSetOf(4L, 77L, 9L, 3L)
        assertEquals(listOf("first", "۰۰۴۲", "  last\nline"), ConversationTimeline.selectedRows(rows, selection).map { it.body })
        assertEquals(listOf(3L), ConversationTimeline.selectedRows(rows.filter { it.id == 3L }, selection).map { it.id })
        assertTrue(ConversationTimeline.selectedRows(rows, emptySet()).isEmpty())
    }

    @Test fun arrivalsCountNewIncomingAtTailWithoutCountingHistoryOrOnesOwnSentMessage() {
        val time = "2026-01-10T12:00:00Z"
        val seen = row(10, time)
        val rows = listOf(row(98, "2026-01-09T12:00:00Z"), seen, row(11, time),
            row(12, time).copy(direction = MessageDirection.Outgoing), row(13, "2026-01-11T12:00:00Z"))
        assertEquals(2, ConversationTail.of(seen)!!.arrivals(rows))
        assertEquals(0, ConversationTail.of(rows.last())!!.arrivals(rows))
        assertEquals(0, ConversationTail.of(seen)!!.arrivals(listOf(seen.copy(body = "updated"))))
    }

    @Test
    fun openingBoundarySkipsOutgoingAndAlreadyReadRows() {
        val base = SmsMessage(1, 42, "shop", "hello", now, MessageDirection.Incoming, MessageStatus.Received)
        val firstUnread = base.copy(id = 3, read = false)
        val openingSnapshot = listOf(base, base.copy(id = 2, direction = MessageDirection.Outgoing, read = false),
            firstUnread, firstUnread.copy(id = 4))
        assertEquals(3L, ConversationTimeline.firstUnreadId(openingSnapshot))
        assertEquals(null, ConversationTimeline.firstUnreadId(openingSnapshot.map { it.copy(read = true) }))
    }

    @Test
    fun dateTargetsUseLocalDaysAndJumpToTheirFirstVisibleMessages() {
        val rows = listOf(
            row(1, "2026-01-08T22:00:00Z"),
            row(2, "2026-01-09T08:00:00Z"),
            row(3, "2026-01-09T22:00:00Z"),
        )
        val localZone = ZoneId.of("Asia/Tehran")
        val dates = ConversationTimeline.dates(ConversationTimeline.build(rows, now, localZone))
        assertEquals(listOf("2026-01-10", "2026-01-09"), dates.map { it.date.toString() })
        assertEquals(listOf(3L, 1L), dates.map { it.messageId })
        assertEquals(listOf(4, 1), dates.map { it.index })
        val gregorian = com.kheyr.sms.util.ConversationDates(com.kheyr.sms.util.ChatCalendar.Gregorian, java.util.Locale.forLanguageTag("fa-IR"), localZone, now.atZone(localZone).toLocalDate())
        assertEquals(dates, ConversationTimeline.dates(ConversationTimeline.build(rows, gregorian)))
        val filtered = ConversationTimeline.dates(ConversationTimeline.build(rows.drop(1), now, localZone))
        assertEquals(2L, filtered.last().messageId)
        assertEquals(1, filtered.last().index)
    }

    @Test
    fun searchNavigationAccountsForDaySeparatorsAndRemovedMatches() {
        val items = ConversationTimeline.build(
            listOf(row(1, "2026-01-09T08:00:00Z"), row(2, "2026-01-10T09:00:00Z")),
            now,
            zone,
        )
        assertEquals(1, ConversationTimeline.messageIndex(items, 1))
        assertEquals(3, ConversationTimeline.messageIndex(items, 2))
        assertEquals(-1, ConversationTimeline.messageIndex(items, 3))
    }

    @Test
    fun dayLabelsCoverTodayYesterdayAndWeekday() {
        assertEquals("Today", ConversationTimeline.dayLabel(Instant.parse("2026-01-10T01:00:00Z"), now, zone))
        assertEquals("Yesterday", ConversationTimeline.dayLabel(Instant.parse("2026-01-09T23:00:00Z"), now, zone))
        assertEquals("Wednesday", ConversationTimeline.dayLabel(Instant.parse("2026-01-07T10:00:00Z"), now, zone))
    }

    @Test
    fun olderMessagesUseJalaliMonthNames() {
        val label = ConversationTimeline.dayLabel(Instant.parse("2025-12-20T10:00:00Z"), now, zone)

        assertTrue(label.contains("Azar"))
        assertTrue(label.contains("29"))
    }

    @Test
    fun separatorIsInsertedOnlyWhenTheDayChanges() {
        val items = ConversationTimeline.build(
            listOf(
                row(1, "2026-01-10T08:00:00Z"),
                row(2, "2026-01-10T09:00:00Z"),
                row(3, "2026-01-09T22:00:00Z"),
            ),
            now,
            zone,
        )

        assertEquals(5, items.size)
        assertEquals("Today", (items[0] as ConversationTimelineItem.Day).label)
        assertTrue(items[1] is ConversationTimelineItem.Message)
        assertTrue(items[2] is ConversationTimelineItem.Message)
        assertEquals("Yesterday", (items[3] as ConversationTimelineItem.Day).label)
        assertEquals(3L, (items[4] as ConversationTimelineItem.Message).row.id)
    }
}
