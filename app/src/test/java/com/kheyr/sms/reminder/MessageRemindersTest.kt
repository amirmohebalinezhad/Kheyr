package com.kheyr.sms.reminder

import android.app.Notification
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class MessageRemindersTest {
    @Test fun notificationOpensOnlyItsExactMessageWithNoPreviewOrIdentity() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val target = ReminderTarget(8, 12, 3400)
        val notification = MessageReminders.notification(context, target)
        val intent = shadowOf(notification.contentIntent).savedIntent
        assertEquals(target, MessageReminders.openTarget(intent))
        assertEquals(setOf(MessageReminders.MESSAGE, MessageReminders.THREAD, MessageReminders.SENT), intent.extras!!.keySet())
        assertEquals(context.getString(com.kheyr.sms.R.string.reminder_open), notification.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals(Notification.VISIBILITY_SECRET, notification.visibility)
        val other = MessageReminders.notification(context, target.copy(id = 9))
        assertNotEquals(notification.contentIntent, other.contentIntent)
    }

    @Test fun unrelatedAndIncompleteIntentsCannotOpenAnArbitraryReminder() {
        assertNull(MessageReminders.openTarget(Intent(Intent.ACTION_VIEW).putExtra(MessageReminders.MESSAGE, 8L)))
        assertNull(MessageReminders.openTarget(Intent(MessageReminders.ACTION_OPEN).putExtra(MessageReminders.MESSAGE, 8L)))
    }
}
