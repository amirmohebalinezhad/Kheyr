package com.kheyr.sms.search

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InboxHistorySearchTest {
    @Test fun inclusiveDatesCoverShortAndLongLocalDaysAndAllowOpenBounds() {
        val zone = ZoneId.of("America/New_York")
        for ((date, hours) in listOf("2026-03-08" to 23L, "2026-11-01" to 25L)) {
            val day = LocalDate.parse(date)
            val epoch = day.toEpochDay()
            val (from, until) = HistoryDateRange(epoch, epoch).bounds(zone)
            assertEquals(day.atStartOfDay(zone).toInstant().toEpochMilli(), from)
            assertEquals(hours * 3_600_000, until - from)
            assertEquals(HistoryTimeBounds(Long.MIN_VALUE, until), HistoryDateRange(endDay = epoch).bounds(zone))
            assertEquals(HistoryTimeBounds(from, Long.MAX_VALUE), HistoryDateRange(startDay = epoch).bounds(zone))
            assertEquals(false, HistoryDateRange(epoch + 1, epoch).valid)
        }
    }

    @Test
    fun findsOldBodiesInEligibleThreadsWithLiteralWildcardsAndMixedDigits() = runBlocking {
        val rows = (520L downTo 1L).map { id ->
            val body = when (id) {
                510L, 400L, 3L -> "رسید كد۱۲٣_%"
                else -> "رسید کد۱۲۳۴۵"
            }
            HistoryMessage(id, if (id == 400L) 2L else 1L, body, Instant.EPOCH)
        }
        val read = { before: Long, limit: Int -> rows.filter { it.id < before }.take(limit) }
        val first = searchHistoryPage(setOf(1), " کد123_% ", Long.MAX_VALUE, 1, read)
        assertEquals(listOf(510L), first.messages.map { it.id })
        val second = searchHistoryPage(setOf(1), "کد123_%", first.beforeNext!!, 1, read)
        assertEquals(listOf(3L), second.messages.map { it.id })
        assertNull(second.beforeNext)
    }

    @Test
    fun emptyFolderAndHalfSpaceOnlyQueriesAvoidARead() = runBlocking {
        val read = { _: Long, _: Int -> error("unexpected history read") }
        assertEquals(emptyList<HistoryMessage>(), searchHistoryPage(emptySet(), "hi", Long.MAX_VALUE, read = read).messages)
        assertEquals(emptyList<HistoryMessage>(), searchHistoryPage(setOf(1), "\u200C", Long.MAX_VALUE, read = read).messages)
    }
}
