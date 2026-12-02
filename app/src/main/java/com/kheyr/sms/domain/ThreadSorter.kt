package com.kheyr.sms.domain

import com.kheyr.sms.data.SmsThread
import java.text.Collator
import java.util.Locale

enum class ConversationOrder { Latest, Oldest, Name }

object ThreadSorter {
    private val newest = compareByDescending<SmsThread> { it.lastMessageAt }.thenBy { it.id }
    private val pinOrder = compareByDescending<SmsThread> { it.pinnedAt }.then(newest)

    fun inboxThreads(threads: List<SmsThread>): List<SmsThread> = threads
        .filterNot { it.isSpam || it.isArchived }
        .sortedWith(compareByDescending<SmsThread> { it.isPinned }.then(pinOrder))

    fun sortGroup(threads: List<SmsThread>, order: ConversationOrder, locale: Locale, pinnedGroup: Boolean): List<SmsThread> {
        val comparator = when (order) {
            ConversationOrder.Latest -> if (pinnedGroup) pinOrder else newest
            ConversationOrder.Oldest -> compareBy<SmsThread> { it.lastMessageAt }.thenBy { it.id }
            ConversationOrder.Name -> {
                val collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
                val keys = threads.associate { it.id to collator.getCollationKey(it.displayName.trim().ifEmpty { it.address }) }
                compareBy<SmsThread> { keys.getValue(it.id) }.then(newest)
            }
        }
        return threads.sortedWith(comparator)
    }
}
