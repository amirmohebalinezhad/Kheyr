package com.kheyr.sms.util

import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class ChatCalendar { Persian, Gregorian }

/** Formats real local days without changing the message IDs, local dates or ordering behind them. */
class ConversationDates(
    val calendar: ChatCalendar = ChatCalendar.Persian,
    val locale: Locale = Locale.ENGLISH,
    val zone: ZoneId = ZoneId.systemDefault(),
    val today: LocalDate = LocalDate.now(zone),
) {
    data class Day(val year: Int, val month: Int, val day: Int) {
        val monthKey: Int get() = year * 12 + month - 1
    }

    private val persian = locale.language == "fa"
    private val numbers = NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = false }
    private val time = DateTimeFormatter.ofPattern("HH:mm", locale).withDecimalStyle(DecimalStyle.of(locale))
    private val currentYear = fields(today).year

    fun fields(date: LocalDate): Day = when (calendar) {
        ChatCalendar.Gregorian -> Day(date.year, date.monthValue, date.dayOfMonth)
        ChatCalendar.Persian -> JalaliDateFormatter.gregorianToJalali(date).let { Day(it.year, it.month, it.day) }
    }

    private fun monthName(month: Int): String = when (calendar) {
        ChatCalendar.Gregorian -> Month.of(month).getDisplayName(TextStyle.FULL, locale)
        ChatCalendar.Persian -> if (persian) JalaliDateFormatter.monthNames[month - 1] else englishPersianMonths[month - 1]
    }

    fun monthLabel(day: Day): String = "${monthName(day.month)} ${numbers.format(day.year)}"

    private fun shortDate(day: Day): String = "${numbers.format(day.day)} ${monthName(day.month)}"

    private fun relative(date: LocalDate): String? = when (ChronoUnit.DAYS.between(date, today)) {
        0L -> if (persian) "امروز" else "Today"
        1L -> if (persian) "دیروز" else "Yesterday"
        else -> null
    }

    fun dayLabel(date: LocalDate): String {
        relative(date)?.let { return it }
        if (ChronoUnit.DAYS.between(date, today) in 2L..6L) return date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        val day = fields(date)
        return if (day.year == currentYear) shortDate(day) else "${shortDate(day)} ${numbers.format(day.year)}"
    }

    fun pickerLabel(date: LocalDate, day: Day): String {
        val name = relative(date) ?: date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        return "$name · ${shortDate(day)}"
    }

    fun messageTime(instant: Instant): String {
        val local = instant.atZone(zone)
        val clock = time.format(local)
        return if (local.toLocalDate() == today) clock else "${dayLabel(local.toLocalDate())} $clock"
    }

    private companion object {
        val englishPersianMonths = listOf("Farvardin", "Ordibehesht", "Khordad", "Tir", "Mordad", "Shahrivar",
            "Mehr", "Aban", "Azar", "Dey", "Bahman", "Esfand")
    }
}
