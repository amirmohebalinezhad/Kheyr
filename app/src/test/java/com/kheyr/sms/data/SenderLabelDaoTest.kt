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
class SenderLabelDaoTest {
    @Test fun labelsPersistDeduplicateAndNeverOverwriteMessageOrSenderClassifications() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "sender-label-test"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name).allowMainThreadQueries().build()
        val first = open()
        try {
            val dao = first.senderLabelDao()
            first.smsDao().insertIncomingSms(SmsMessageEntity(threadId = 4, address = "BANK", body = "private",
                timestamp = Instant.EPOCH, direction = MessageDirection.Incoming, status = MessageStatus.Received,
                read = false, categoryId = "otp"))
            dao.putAssignment(SenderCategoryEntity("BANK", "financial", "user", Instant.EPOCH))
            dao.create(" خرید  روز ", "BANK")
            dao.create("خريد روز", "۰۹۱۲۱۲۳۴۵۶۷")
            val state = SenderLabels(dao.observe().first())
            val label = state.available.single()
            assertEquals("خرید روز", label.name)
            assertEquals(label.id, state.assignedId("bank"))
            assertEquals(label.id, state.assignedId("+98 912 123 4567"))
            assertNull(state.assignedId("+1 912 123 4567"))
        } finally { first.close() }
        val reopened = open()
        try {
            val dao = reopened.senderLabelDao()
            val original = SenderLabels(dao.observe().first()).available.single()
            dao.create("Family", null)
            val family = dao.active().single { it.name == "Family" }
            dao.assign("bank", family.id)
            assertEquals("Family", SenderLabels(dao.observe().first()).assignedName("BANK"))
            dao.assign("bank", null)
            assertNull(SenderLabels(dao.observe().first()).assignedId("BANK"))
            dao.delete(original.id)
            val state = SenderLabels(dao.observe().first())
            assertNull(state.assignedId("00989121234567"))
            assertEquals(listOf("Family"), state.available.map { it.name })
            assertEquals("otp", reopened.smsDao().messagesForThread(4).single().categoryId)
            reopened.query("SELECT categoryId FROM sender_category WHERE senderKey = 'BANK'", emptyArray()).use { rows ->
                assertTrue(rows.moveToFirst())
                assertEquals("financial", rows.getString(0))
            }
        } finally { reopened.close(); context.deleteDatabase(name) }
        Unit
    }
}
