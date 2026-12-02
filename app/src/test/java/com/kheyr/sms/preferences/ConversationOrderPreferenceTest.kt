package com.kheyr.sms.preferences

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kheyr.sms.domain.ConversationOrder
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ConversationOrderPreferenceTest {
    @Test fun conversationCalendarDefaultsToPersianAndSurvivesReopening() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = AppPreferences(context)
        assertEquals(com.kheyr.sms.util.ChatCalendar.Persian, prefs.chatCalendar)
        prefs.chatCalendar = com.kheyr.sms.util.ChatCalendar.Gregorian
        assertEquals(com.kheyr.sms.util.ChatCalendar.Gregorian, AppPreferences(context).chatCalendar)
        context.getSharedPreferences("kheyr_prefs", Context.MODE_PRIVATE).edit().putString("chat_calendar", "obsolete").commit()
        assertEquals(com.kheyr.sms.util.ChatCalendar.Persian, AppPreferences(context).chatCalendar)
    }

    @Test fun densityPersistsIndependentlyOfPreviewPrivacyAndOrder() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = AppPreferences(context)
        assertEquals(false, prefs.compactInbox)
        prefs.hideInboxPreviews = true
        prefs.conversationOrder = ConversationOrder.Name
        prefs.compactInbox = true
        val reopened = AppPreferences(context)
        assertEquals(true, reopened.compactInbox)
        assertEquals(true, reopened.hideInboxPreviews)
        assertEquals(ConversationOrder.Name, reopened.conversationOrder)
    }

    @Test fun defaultsToLatestAndReopensWithSelectedOrder() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = AppPreferences(context)
        assertEquals(ConversationOrder.Latest, prefs.conversationOrder)
        prefs.conversationOrder = ConversationOrder.Name
        assertEquals(ConversationOrder.Name, AppPreferences(context).conversationOrder)
        context.getSharedPreferences("kheyr_prefs", Context.MODE_PRIVATE).edit().putString("conversation_order", "obsolete").commit()
        assertEquals(ConversationOrder.Latest, AppPreferences(context).conversationOrder)
    }
}
