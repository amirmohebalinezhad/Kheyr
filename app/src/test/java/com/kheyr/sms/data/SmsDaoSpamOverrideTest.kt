package com.kheyr.sms.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/** Covers the "Not spam" override (B-23) and the thread row preserved on re-sync (B-30). */
@RunWith(RobolectricTestRunner::class)
class SmsDaoSpamOverrideTest {
    private lateinit var database: AppDatabase
    private lateinit var dao: SmsDao

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.smsDao()
    }

    @After fun tearDown() {
        database.close()
    }

    @Test fun swipeArchiveAndUndoOnlyApplyToTheExpectedNonSpamConversation() {
        val first = dao.insertIncomingSms(message(77))
        val other = dao.insertIncomingSms(message(78))
        assertEquals(1, dao.changeArchivedIfCurrent(77, false, true))
        assertEquals(0, dao.changeArchivedIfCurrent(77, false, true))
        assertEquals(listOf(77L), dao.archivedThreads().map { it.id })
        assertEquals(listOf(78L), dao.inboxThreads().map { it.id })
        assertEquals(1, dao.changeArchivedIfCurrent(77, true, false))
        assertEquals(0, dao.changeArchivedIfCurrent(77, true, false))
        dao.updateSpam(77, true)
        assertEquals(0, dao.changeArchivedIfCurrent(77, false, true))
        assertEquals(listOf(first), dao.messagesForThread(77).map { it.id })
        assertEquals(listOf(other), dao.messagesForThread(78).map { it.id })
        dao.deleteThreadMessages(78)
        assertEquals(0, dao.changeArchivedIfCurrent(78, false, true))
    }

    @Test fun notificationReadOnlyCoversIncomingRowsPresentAtTheTime() {
        fun incoming(thread: Long, provider: Long, day: Int): Long {
            return dao.insertIncomingSms(message(thread, at = "2026-01-0${day}T00:00:00Z").copy(telephonyId = provider))
        }
        incoming(1, 101, 1)
        val latestSeen = incoming(1, 102, 2)
        incoming(1, 103, 2) // Same millisecond, higher row ID.
        incoming(1, 104, 3)
        incoming(1, 105, 1) // Backdated import after the notification.
        incoming(2, 106, 1)
        dao.insertOutgoingSms(message(1).copy(telephonyId = 107))

        assertEquals(setOf(101L, 102L), dao.markReadThrough(1, Instant.parse("2026-01-02T00:00:00Z"), latestSeen).toSet())
        assertEquals(setOf(101L, 102L), dao.messagesForThread(1).filter { it.read }.mapTo(mutableSetOf()) { it.telephonyId })
        assertEquals(false, dao.messageByTelephonyId(106)!!.read)
        assertEquals(emptyList<Long>(), dao.markReadThrough(1, Instant.parse("2026-01-02T00:00:00Z"), latestSeen))
    }

    @Test fun recentRecipientsComeOnlyFromSuccessfullySentRowsInTimeOrder() {
        dao.insertOutgoingSms(message(1).copy(address = "111", status = MessageStatus.Sent))
        dao.insertOutgoingSms(message(2, at = "2026-03-01T00:00:00Z").copy(address = "222", status = MessageStatus.Delivered))
        dao.insertOutgoingSms(message(1).copy(address = "111", status = MessageStatus.Sent))
        dao.insertOutgoingSms(message(3).copy(address = "333", status = MessageStatus.Failed))
        dao.insertOutgoingSms(message(4).copy(address = "444", status = MessageStatus.Sending))
        dao.insertIncomingSms(message(5))
        assertEquals(listOf("222", "111"), dao.recentSentAddresses())
    }

    @Test fun capturedBulkDeleteRowsLeaveNewMessagesAndOtherThreadsAlone() {
        dao.insertIncomingSms(message(1, "selected"))
        dao.insertIncomingSms(message(2, "also selected"))
        dao.insertIncomingSms(message(3, "outside selection"))
        val captured = dao.messageIdsInThreads(listOf(1, 2))
        dao.insertIncomingSms(message(1, "arrived after confirmation"))
        dao.deleteMessagesByIds(captured.map { it.id })
        assertEquals(setOf(1L, 2L), captured.mapTo(mutableSetOf()) { it.threadId })
        assertEquals(listOf("arrived after confirmation"), dao.messagesForThread(1).map { it.body })
        assertEquals(listOf("outside selection"), dao.messagesForThread(3).map { it.body })
    }

    @Test fun autoMarkSpamIsIgnoredAfterTheUserMarkedTheThreadNotSpam() {
        dao.insertIncomingSms(message(threadId = 1))
        dao.updateSpam(1, true)
        dao.updateSpam(1, false)

        dao.autoMarkSpam(1)

        assertEquals(false, dao.isThreadSpam(1))
        assertEquals(true, dao.isUserNotSpam(1))
        assertEquals(listOf(1L), dao.inboxThreads().map { it.id })
    }

    @Test fun autoMarkSpamFlagsAThreadTheUserNeverCorrected() {
        dao.insertIncomingSms(message(threadId = 2))

        dao.autoMarkSpam(2)

        assertEquals(true, dao.isThreadSpam(2))
        // The automatic path must not claim the user made a decision.
        assertEquals(false, dao.isUserNotSpam(2))
        assertEquals(listOf(2L), dao.spamThreads().map { it.id })
    }

    @Test fun markingSpamAgainClearsTheNotSpamOverride() {
        dao.insertIncomingSms(message(threadId = 3))
        dao.updateSpam(3, false)
        dao.updateSpam(3, true)
        dao.updateSpam(3, false)
        dao.updateSpam(3, true)

        assertEquals(false, dao.isUserNotSpam(3))
        assertEquals(true, dao.isThreadSpam(3))
    }

    @Test fun telephonyUpsertOfAnExistingMessageKeepsTheThreadDisplayName() {
        dao.upsertTelephonyMessage(message(threadId = 1, at = "2026-01-01T00:00:00Z").copy(telephonyId = 42))
        dao.upsertThread(
            SmsThreadEntity(
                id = 1,
                address = "+1001",
                displayName = "Alice",
                createdAt = Instant.parse("2026-01-01T00:00:00Z"),
            ),
        )

        dao.upsertTelephonyMessage(
            message(threadId = 1, body = "resynced", at = "2026-01-02T00:00:00Z").copy(telephonyId = 42),
        )

        assertEquals("Alice", dao.inboxThreads().single().displayName)
    }

    private fun message(
        threadId: Long,
        body: String = "message $threadId",
        at: String = "2026-01-01T00:00:00Z",
    ) = SmsMessageEntity(
        threadId = threadId,
        address = "+100$threadId",
        body = body,
        timestamp = Instant.parse(at),
        direction = MessageDirection.Incoming,
        status = MessageStatus.Received,
        read = false,
    )
}
