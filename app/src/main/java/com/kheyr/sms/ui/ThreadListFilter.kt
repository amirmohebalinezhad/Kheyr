package com.kheyr.sms.ui

import com.kheyr.sms.contacts.PhoneNumberNormalizer
import com.kheyr.sms.data.SmsThread
import com.kheyr.sms.telephony.SimCard

internal fun activeLastSimFilter(requested: Int?, sims: List<SimCard>): Int? =
    requested?.takeIf { id -> sims.size > 1 && sims.any { it.subscriptionId == id } }

internal fun SmsThread.matchesLastSim(subscriptionId: Int?): Boolean =
    subscriptionId == null || simSlot == subscriptionId

enum class ThreadListFilter {
    All,
    Unread,
    NeedsReply,
    Contacts,
    UnknownSenders,
}

@JvmOverloads
fun ThreadFolder.listFilters(contactsAvailable: Boolean = true): List<ThreadListFilter> = when (this) {
    ThreadFolder.Inbox -> ThreadListFilter.entries.filter { contactsAvailable || it != ThreadListFilter.UnknownSenders }
    ThreadFolder.Archived, ThreadFolder.Spam -> listOf(ThreadListFilter.All, ThreadListFilter.Unread, ThreadListFilter.NeedsReply)
    ThreadFolder.Pinned -> listOf(ThreadListFilter.All, ThreadListFilter.NeedsReply)
}

fun ThreadListFilter.matches(thread: SmsThread): Boolean = when (this) {
    ThreadListFilter.All -> true
    ThreadListFilter.Unread -> thread.unreadCount > 0
    ThreadListFilter.NeedsReply -> thread.lastRelevantIncoming && PhoneNumberNormalizer.supportsSmsReply(thread.address)
    ThreadListFilter.Contacts -> thread.isSavedContact ?: (thread.displayName.isNotBlank() && thread.displayName != thread.address)
    ThreadListFilter.UnknownSenders -> thread.isSavedContact == false
}
