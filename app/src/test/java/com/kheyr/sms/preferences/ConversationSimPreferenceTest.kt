package com.kheyr.sms.preferences

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ConversationSimPreferenceTest {
    @Test fun choicesSurviveReopenForEquivalentNumbersAndNeverCrossInternationalSuffixes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = AppPreferences(context)
        store.setConversationSim("۰۹۱۲۱۲۳۴۵۶۷", 44)
        assertEquals(44, AppPreferences(context).conversationSim("0098 912 123 4567"))
        store.setConversationSim("+1 912 123 4567", 35)
        assertEquals(44, store.conversationSim("+98 912 123 4567"))
        assertEquals(35, store.conversationSim("+1 912 123 4567"))
        store.setConversationSim("+98 912 123 4567", null)
        assertNull(store.conversationSim("09121234567"))
        assertEquals(35, store.conversationSim("+1 912 123 4567"))
    }
}
