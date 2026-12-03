package com.kheyr.sms.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kheyr.sms.domain.SpamEvidence
import com.kheyr.sms.spam.SpamRescanAssessment
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SmsDaoSpamRescanTest {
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

    @Test fun candidatesOnlyIncludeNonSpamMessagesWithoutACurrentVerdict() {
        val neverChecked = dao.insertIncomingSms(message(thread = 1, at = "2026-01-01T00:00:00Z"))
        val oldRules = dao.insertIncomingSms(
            message(thread = 2, at = "2026-01-02T00:00:00Z", evidence = "1|2|70|Normal|MessageKeyword=10"),
        )
        dao.insertIncomingSms(
            message(thread = 3, at = "2026-01-03T00:00:00Z", evidence = "1|4|70|Normal|MessageKeyword=10"),
        )
        dao.insertIncomingSms(message(thread = 4, at = "2026-01-04T00:00:00Z", evidence = null))
        dao.updateSpam(4, true)
        val archived = dao.insertIncomingSms(message(thread = 5, at = "2026-01-05T00:00:00Z", evidence = null))
        dao.updateArchived(5, true)
        dao.insertIncomingSms(message(thread = 6, at = "2026-01-06T00:00:00Z", evidence = null))
        dao.updateSpam(6, true)
        dao.updateSpam(6, false)
        // Outgoing rows are never scored by the spam rules.
        dao.insertOutgoingSms(message(thread = 1, at = "2026-01-07T00:00:00Z", direction = MessageDirection.Outgoing))

        val ids = dao.spamRescanRows("1|4|%").map { it.id }

        assertEquals(listOf(archived, oldRules, neverChecked), ids)
    }

    @Test fun applyingAssessmentsPersistsTheNewVerdictAndOnlyFlagsAllowedThreads() = runBlocking {
        dao.insertIncomingSms(message(thread = 1, at = "2026-01-01T00:00:00Z"))
        dao.insertIncomingSms(message(thread = 2, at = "2026-01-02T00:00:00Z"))
        // Thread 2 was explicitly restored with "Not spam"; the rescan must respect that.
        dao.updateSpam(2, true)
        dao.updateSpam(2, false)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = SmsRepository(context, dao)

        val moved = repository.applySpamRescan(
            assessments = listOf(
                assessment(messageId = 1, score = 90, classification = "Spam"),
                assessment(messageId = 2, score = 90, classification = "Spam"),
            ),
            spamThreadIds = setOf(1L, 2L),
        )

        assertEquals(1, moved)
        assertTrue(dao.isThreadSpam(1) == true)
        assertFalse(dao.isThreadSpam(2) == true)
        val updated = dao.messagesForThread(1).single()
        assertEquals(90, updated.spamScore)
        assertEquals(4, SpamEvidence.decode(updated.receiptEvidence)!!.version)
        assertTrue(dao.spamRescanRows("1|4|%").isEmpty())
    }

    private fun assessment(messageId: Long, score: Int, classification: String) = SpamRescanAssessment(
        messageId = messageId,
        evidence = "1|4|70|$classification|MessageKeyword=$score",
        score = score,
        category = "advertising",
    )

    private fun message(
        thread: Long,
        at: String,
        evidence: String? = null,
        direction: MessageDirection = MessageDirection.Incoming,
    ) = SmsMessageEntity(
        threadId = thread,
        address = "+100$thread",
        body = "message $thread",
        timestamp = Instant.parse(at),
        direction = direction,
        status = if (direction == MessageDirection.Incoming) MessageStatus.Received else MessageStatus.Sent,
        read = direction == MessageDirection.Outgoing,
        receiptEvidence = evidence,
    )
}
