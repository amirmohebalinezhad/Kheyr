package com.kheyr.sms.settings

import java.time.Instant
import java.time.ZoneId

enum class ThreadSnooze {
    OneHour, TomorrowMorning;

    fun until(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Long = when (this) {
        OneHour -> now.plusSeconds(3600)
        TomorrowMorning -> now.atZone(zone).toLocalDate().plusDays(1).atTime(8, 0).atZone(zone).toInstant()
    }.toEpochMilli()
}
