package com.kheyr.sms.search

import com.kheyr.sms.util.PersianTextNormalizer
import java.time.Instant
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class HistoryMessage(val id: Long, val threadId: Long, val body: String, val timestamp: Instant)
data class HistoryPage(val messages: List<HistoryMessage>, val beforeNext: Long? = null)

/** Read in primary-key order so even a sparse match never loads the entire inbox into memory. */
internal suspend fun searchHistoryPage(
    threadIds: Set<Long>,
    query: String,
    before: Long,
    pageSize: Int = 40,
    read: (before: Long, limit: Int) -> List<HistoryMessage>,
): HistoryPage {
    val needle = PersianTextNormalizer.normalize(query.trim())
    val hits = mutableListOf<HistoryMessage>()
    if (needle.isBlank() || threadIds.isEmpty()) return HistoryPage(hits)
    var cursor = before
    do {
        currentCoroutineContext().ensureActive()
        val batch = read(cursor, 256)
        for (row in batch) {
            if (row.threadId !in threadIds || !PersianTextNormalizer.normalize(row.body).contains(needle, ignoreCase = true)) continue
            if (hits.size == pageSize) return HistoryPage(hits, hits.last().id)
            hits.add(row)
        }
        if (batch.size < 256) return HistoryPage(hits)
        cursor = batch.last().id
    } while (true)
}
