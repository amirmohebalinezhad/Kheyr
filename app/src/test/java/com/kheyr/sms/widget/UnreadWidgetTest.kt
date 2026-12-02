package com.kheyr.sms.widget

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.widget.FrameLayout
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kheyr.sms.MainActivity
import com.kheyr.sms.R
import com.kheyr.sms.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class UnreadWidgetTest {
    @Test fun countMatchesUnreadInboxMessageScopeAcrossIncomingDeletionReadAndFolderChanges() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val dao = db.smsDao()
            val sms = SmsMessageEntity(threadId = 1, address = "BANK", body = "private", timestamp = Instant.EPOCH,
                direction = MessageDirection.Incoming, status = MessageStatus.Received, read = false)
            assertEquals(0, dao.unreadInboxMessageCount())
            dao.insertIncomingSms(sms)
            val second = dao.insertIncomingSms(sms)
            dao.insertIncomingSms(sms.copy(threadId = 2))
            dao.insertOutgoingSms(sms.copy(threadId = 3))
            dao.insertIncomingSms(sms.copy(threadId = 4, read = true))
            assertEquals(3, dao.unreadInboxMessageCount())
            dao.updateSpam(2, true)
            dao.updateArchived(1, true)
            assertEquals(0, dao.unreadInboxMessageCount())
            dao.updateArchived(1, false)
            dao.deleteMessagesByIds(listOf(second))
            assertEquals(1, dao.unreadInboxMessageCount())
            dao.markThreadRead(1)
            assertEquals(0, dao.unreadInboxMessageCount())
            dao.markThreadUnread(1)
            assertEquals(dao.inboxThreads().sumOf { it.unreadCount }, dao.unreadInboxMessageCount())
        } finally { db.close() }
    }

    @Test fun hostMustBeHomeOnlyAndRenderedWidgetCarriesNoMessageData() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val home = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        val locked = AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
        assertTrue(UnreadWidgetProvider.homeHost(home))
        listOf(0, locked, locked or home, -1).forEach { assertFalse(UnreadWidgetProvider.homeHost(it)) }
        fun render(count: Int?, link: Boolean) = UnreadWidgetProvider.views(context, count, link)
            .apply(context, FrameLayout(context)).findViewById<TextView>(R.id.unread_widget_count)
        assertEquals(java.text.NumberFormat.getIntegerInstance(context.resources.configuration.locales[0]).format(17), render(17, true).text)
        assertEquals(context.getString(R.string.unread_widget_unavailable), render(17, false).text)
        val intent = UnreadWidgetProvider.openIntent(context)
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals(UnreadWidgetProvider.ACTION_OPEN, intent.action)
        assertNull(intent.data)
        assertNull(intent.extras)
    }
}
