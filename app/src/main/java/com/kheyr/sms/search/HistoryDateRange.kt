package com.kheyr.sms.search

import java.io.Serializable
import java.time.LocalDate
import java.time.ZoneId

data class HistoryTimeBounds(val fromMillis: Long, val untilMillis: Long)

/** Epoch days preserve the calendar dates the user chose when the device time zone changes. */
data class HistoryDateRange(val startDay: Long? = null, val endDay: Long? = null) : Serializable {
    val active: Boolean get() = startDay != null || endDay != null
    val valid: Boolean get() = startDay == null || endDay == null || startDay <= endDay

    fun bounds(zone: ZoneId): HistoryTimeBounds {
        require(valid)
        val first = startDay?.let { LocalDate.ofEpochDay(it).atStartOfDay(zone).toInstant().toEpochMilli() } ?: Long.MIN_VALUE
        val until = endDay?.let { LocalDate.ofEpochDay(it).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() } ?: Long.MAX_VALUE
        return HistoryTimeBounds(first, until)
    }
}
