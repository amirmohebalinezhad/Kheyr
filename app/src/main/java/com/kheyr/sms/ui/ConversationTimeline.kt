package com.kheyr.sms.ui

import com.kheyr.sms.util.ConversationDates
import com.kheyr.sms.data.MessageDirection
import com.kheyr.sms.data.SmsMessage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

sealed interface ConversationTimelineItem {
    data class Day(val label: String, val date: LocalDate) : ConversationTimelineItem
    data class Message(val row: ConversationMessageRow) : ConversationTimelineItem
}

/**
 * Inserts day separators into a conversation without changing message order. Kept pure so the
 * grouping can be unit-tested independently of Compose.
 */
object ConversationTimeline {
    fun selectedRows(visibleRows: List<ConversationMessageRow>, ids: Set<Long>): List<ConversationMessageRow> =
        if (ids.isEmpty()) emptyList() else visibleRows.filter { it.id in ids }
            .sortedWith(compareBy<ConversationMessageRow> { it.timestamp }.thenBy { it.id })

    fun firstUnreadId(messagesInOrder: List<SmsMessage>): Long? =
        messagesInOrder.firstOrNull { !it.read && it.direction == MessageDirection.Incoming }?.id

    data class DateTarget(val date: LocalDate, val messageId: Long, val index: Int)

    fun dates(items: List<ConversationTimelineItem>): List<DateTarget> =
        items.mapIndexedNotNull { index, item ->
            if (item !is ConversationTimelineItem.Day) return@mapIndexedNotNull null
            val first = items.getOrNull(index + 1) as? ConversationTimelineItem.Message ?: return@mapIndexedNotNull null
            DateTarget(item.date, first.row.id, index + 1)
        }.asReversed()

    fun messageIndex(items: List<ConversationTimelineItem>, messageId: Long): Int =
        items.indexOfFirst { it is ConversationTimelineItem.Message && it.row.id == messageId }

    fun build(
        rows: List<ConversationMessageRow>,
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<ConversationTimelineItem> = build(rows, ConversationDates(zone = zone, today = now.atZone(zone).toLocalDate()))

    fun build(rows: List<ConversationMessageRow>, dates: ConversationDates): List<ConversationTimelineItem> {
        val items = ArrayList<ConversationTimelineItem>(rows.size + 4)
        var lastDate: LocalDate? = null
        rows.forEach { row ->
            val date = row.timestamp.atZone(dates.zone).toLocalDate()
            if (date != lastDate) {
                items += ConversationTimelineItem.Day(dates.dayLabel(date), date)
                lastDate = date
            }
            items += ConversationTimelineItem.Message(row)
        }
        return items
    }

    fun dayLabel(
        instant: Instant,
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = ConversationDates(zone = zone, today = now.atZone(zone).toLocalDate()).dayLabel(instant.atZone(zone).toLocalDate())
}
