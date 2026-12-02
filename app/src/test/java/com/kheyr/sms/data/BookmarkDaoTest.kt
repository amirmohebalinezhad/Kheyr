package com.kheyr.sms.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class BookmarkDaoTest {
    @Test fun savesAcrossRestartsRespectsHiddenPreviewsAndSurvivesProviderRefreshAndUndo() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "bookmarks-reopen-test"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        val source = SmsMessageEntity(telephonyId = 78, threadId = 6, address = "SHOP", body = "Parcel ready",
            timestamp = Instant.ofEpochMilli(900), direction = MessageDirection.Incoming, status = MessageStatus.Received, read = false)
        val localId = open().let { db ->
            try {
                val id = db.smsDao().insertIncomingSms(source)
                val second = db.smsDao().insertIncomingSms(source.copy(telephonyId = 79, threadId = 7, address = "Ali", body = "Lunch"))
                db.bookmarkDao().setSaved(id, 50)
                db.bookmarkDao().setSaved(second, 80)
                assertEquals(listOf(second, id), db.bookmarkDao().observeSaved(false).first().map { it.id })
                db.bookmarkDao().setSaved(second, null)
                db.smsDao().upsertTelephonyMessage(source.copy(body = "Parcel arrived"))
                id
            } finally { db.close() }
        }
        val reopened = open()
        try {
            val saved = reopened.bookmarkDao()
            assertTrue(saved.isSaved(localId))
            val item = saved.observeSaved(false).first().single()
            assertEquals("Parcel arrived", item.preview)
            assertEquals(6L, item.threadId)
            assertNull(saved.observeSaved(true).first().single().preview)
            val repo = SmsRepository(context, reopened.smsDao())
            val snapshot = repo.loadLocalMessageEntities(6)
            repo.deleteLocalMessagesByIds(listOf(localId))
            assertTrue(saved.observeSaved(false).first().isEmpty())
            repo.restoreThreadMessages(snapshot)
            val restored = saved.observeSaved(false).first().single()
            assertNotEquals(localId, restored.id)
            assertEquals(reopened.smsDao().messagesForThread(6).single().id, restored.id)
            assertEquals("Parcel arrived", restored.preview)
        } finally {
            reopened.close()
            context.deleteDatabase(name)
        }
        Unit
    }
}
