package com.kheyr.sms.ui

import com.kheyr.sms.data.SmsThread
import com.kheyr.sms.domain.ConversationOrder
import com.kheyr.sms.domain.ThreadSorter
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

data class ThreadSection(
    val title: String,
    val threads: List<SmsThread>,
)

/**
 * The inbox keeps a leading pinned section. Chronological views group dates, while a name-sorted
 * list runs alphabetically across dates.
 */
object ThreadSectionBuilder {
    fun build(
        threads: List<SmsThread>,
        folder: ThreadFolder,
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
        order: ConversationOrder = ConversationOrder.Latest,
        locale: Locale = Locale.getDefault(),
        manualPinOrder: Boolean = false,
    ): List<ThreadSection> {
        if (threads.isEmpty()) return emptyList()
        val pinnedOrder = if (manualPinOrder) ConversationOrder.Latest else order
        if (folder == ThreadFolder.Pinned) {
            return listOf(ThreadSection("Pinned", ThreadSorter.sortGroup(threads, pinnedOrder, locale, true)))
        }

        val sections = LinkedHashMap<String, MutableList<SmsThread>>()
        val pinned = if (folder == ThreadFolder.Inbox) threads.filter { it.isPinned } else emptyList()
        if (pinned.isNotEmpty()) sections["Pinned"] = ThreadSorter.sortGroup(pinned, pinnedOrder, locale, true).toMutableList()

        val regular = ThreadSorter.sortGroup(threads.filterNot { folder == ThreadFolder.Inbox && it.isPinned }, order, locale, false)
        if (order == ConversationOrder.Name) {
            if (regular.isNotEmpty()) sections[""] = regular.toMutableList()
            return sections.map { (title, items) -> ThreadSection(title, items) }
        }

        val today = now.atZone(zone).toLocalDate()
        regular.forEach { thread ->
            val date = thread.lastMessageAt.atZone(zone).toLocalDate()
            val daysAgo = ChronoUnit.DAYS.between(date, today)
            val label = when {
                daysAgo <= 0L -> "Today"
                daysAgo == 1L -> "Yesterday"
                daysAgo in 2L..6L -> "This week"
                else -> "Older"
            }
            sections.getOrPut(label) { mutableListOf() }.add(thread)
        }
        return sections.map { (title, items) -> ThreadSection(title, items) }
    }
}
