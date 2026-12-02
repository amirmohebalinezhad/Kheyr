package com.kheyr.sms.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kheyr.sms.preferences.AppPreferences
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ThreadSnoozeTest {
    @Test
    fun tomorrowUsesLocalMorningAcrossADaylightSavingTransition() {
        val now = Instant.parse("2026-03-07T17:00:00Z")
        val zone = ZoneId.of("America/New_York")
        assertEquals(Instant.parse("2026-03-08T12:00:00Z").toEpochMilli(), ThreadSnooze.TomorrowMorning.until(now, zone))
        assertEquals(now.plusSeconds(3600).toEpochMilli(), ThreadSnooze.OneHour.until(now, zone))
    }

    @Test
    fun persistedMuteIsPerThreadCancelableAndExpiresAtTheChosenInstant() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = AppPreferences(context)
        prefs.setSnoozeUntil(1L, 5000)
        val reopened = AppPreferences(context)
        assertEquals(5000L, reopened.activeSnoozeUntil(1, 4999))
        assertNull(reopened.activeSnoozeUntil(1, 5000))
        assertNull(reopened.activeSnoozeUntil(2, 4999))
        prefs.setSnoozeUntil(1, null)
        assertNull(reopened.activeSnoozeUntil(1, 4999))
    }
}
