package com.kheyr.sms.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationDatesTest {
    private val zone = ZoneId.of("Asia/Tehran")
    private val today = LocalDate.of(2026, 3, 29)
    private val fa = Locale.forLanguageTag("fa-IR")

    @Test fun nowruzChangesPersianYearAndPickerMonthWhileGregorianMonthStaysMarch() {
        val before = LocalDate.of(2026, 3, 20)
        val after = before.plusDays(1)
        val p = ConversationDates(ChatCalendar.Persian, Locale.US, zone, today)
        val g = ConversationDates(ChatCalendar.Gregorian, Locale.US, zone, today)
        assertEquals("Esfand 1404", p.monthLabel(p.fields(before)))
        assertEquals("29 Esfand 1404", p.dayLabel(before))
        assertEquals("1 Farvardin", p.dayLabel(after))
        assertEquals("Farvardin 1405", p.monthLabel(p.fields(after)))
        assertEquals(p.fields(before).monthKey + 1, p.fields(after).monthKey)
        assertEquals(g.fields(before).monthKey, g.fields(after).monthKey)
        assertEquals("March 2026", g.monthLabel(g.fields(after)))
        assertEquals("21 March", g.dayLabel(after))
        val newYear = LocalDate.of(2026, 1, 1)
        assertEquals("31 December 2025", g.dayLabel(newYear.minusDays(1)))
        assertEquals("1 January", g.dayLabel(newYear))
    }

    @Test fun bothCalendarsLocalizeRelativeDaysWeekdaysAndPickerNumerals() {
        for (calendar in ChatCalendar.entries) {
            val p = ConversationDates(calendar, fa, zone, today)
            val e = ConversationDates(calendar, Locale.ENGLISH, zone, today)
            assertEquals("امروز", p.dayLabel(today))
            assertEquals("دیروز", p.dayLabel(today.minusDays(1)))
            assertEquals("Today", e.dayLabel(today))
            assertEquals("Yesterday", e.dayLabel(today.minusDays(1)))
            assertEquals("جمعه", p.dayLabel(today.minusDays(2)))
            assertEquals("Friday", e.dayLabel(today.minusDays(2)))
            assertTrue(p.pickerLabel(today, p.fields(today)).startsWith("امروز · "))
            val old = LocalDate.of(2026, 3, 21)
            assertTrue(p.pickerLabel(old, p.fields(old)).contains(if (calendar == ChatCalendar.Persian) "۱ فروردین" else "۲۱ مارس"))
            assertEquals("۰۰:۱۵", p.messageTime(Instant.parse("2026-03-28T20:45:00Z")))
            assertEquals("Yesterday 23:45", e.messageTime(Instant.parse("2026-03-28T20:15:00Z")))
        }
    }
}
