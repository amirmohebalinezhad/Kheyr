package com.kheyr.sms.scheduled

import android.content.Context
import com.kheyr.sms.conversation.ConversationDraftStore
import androidx.test.core.app.ApplicationProvider
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ScheduledOutboxTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = context.getSharedPreferences(UUID.randomUUID().toString(), Context.MODE_PRIVATE)
    private val queue = ScheduledOutbox(prefs)
    private val initial = ScheduledMessage(42L, "+989123456789", 17, " original text ", 500L)
    private val armed = mutableListOf<ScheduledMessage>()

    @Test fun graceSubmissionMovesDraftExactlyOnceAndUndoRestoresItAfterRestartWithLaterEdits() {
        val drafts = ConversationDraftStore(prefs)
        drafts.save(42, initial.body, initial.recipient, "Contact")
        val now = 100L
        assertTrue(drafts.queueUndoSend(42, initial.recipient, 17, initial.body, now, armed::add))
        assertFalse(drafts.queueUndoSend(42, initial.recipient, 17, initial.body, now, armed::add))
        val item = armed.single()
        assertTrue(item.undoSend)
        assertEquals(5_100L, item.at)
        val restarted = ConversationDraftStore(prefs)
        assertEquals("", restarted.read(42))
        assertEquals(item, restarted.scheduledOutbox.messages.value.single())
        assertNull(restarted.scheduledOutbox.claim(item.id, item.revision, 5_099L, true))
        restarted.save(42, "later edit", initial.recipient)
        restarted.save(99, "different recipient", "9900")
        assertTrue(restarted.undoSend(item))
        assertEquals("${initial.body}\nlater edit", restarted.read(42))
        assertEquals("different recipient", restarted.read(99))
        assertFalse(restarted.undoSend(item))
        assertNull(restarted.scheduledOutbox.claim(item.id, item.revision, 5_100L, false))
    }

    @Test fun graceUndoRacingForegroundAndAlarmHasOneWinnerAndNeverResendsAfterCrash() {
        val drafts = ConversationDraftStore(prefs)
        drafts.save(42, initial.body, initial.recipient)
        assertTrue(drafts.queueUndoSend(42, initial.recipient, 17, initial.body, 100L, armed::add))
        val item = armed.single()
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(3)
        try {
            val undo = pool.submit(Callable { start.await(); drafts.undoSend(item) })
            val attempts = (1..2).map {
                pool.submit(Callable { start.await(); drafts.scheduledOutbox.claim(item.id, item.revision, item.at, false) })
            }
            start.countDown()
            val claims = attempts.mapNotNull { it.get() }
            assertEquals(1, claims.size + if (undo.get()) 1 else 0)
            val restart = ConversationDraftStore(prefs)
            assertNull(restart.scheduledOutbox.claim(item.id, item.revision, item.at + 1, true))
            if (claims.isEmpty()) assertEquals(initial.body, restart.read(42))
            else {
                assertEquals(17, claims.single().simId)
                assertEquals(SendPhase.Unconfirmed, restart.scheduledOutbox.messages.value.single().phase)
                assertFalse(restart.undoSend(restart.scheduledOutbox.messages.value.single()))
            }
        } finally { pool.shutdownNow() }
    }

    @Test fun failedArmingKeepsTheOriginalDraftAndMissingSimCanBeRestoredWithoutSending() {
        val drafts = ConversationDraftStore(prefs)
        drafts.save(42, initial.body, initial.recipient)
        assertThrows(IllegalStateException::class.java) {
            drafts.queueUndoSend(42, initial.recipient, 17, initial.body, 100L) { error("fake unavailable alarm") }
        }
        assertEquals(initial.body, drafts.read(42))
        assertTrue(drafts.scheduledOutbox.messages.value.isEmpty())
        assertTrue(drafts.queueUndoSend(42, initial.recipient, 17, initial.body, 100L, armed::add))
        val item = armed.single()
        val claim = requireNotNull(drafts.scheduledOutbox.claim(item.id, item.revision, item.at, false))
        drafts.scheduledOutbox.finish(claim, SendPhase.NeedsAttention)
        val restart = ConversationDraftStore(prefs)
        assertNull(restart.scheduledOutbox.claim(item.id, item.revision, item.at + 1, false))
        assertTrue(restart.undoSend(restart.scheduledOutbox.messages.value.single()))
        assertEquals(initial.body, restart.read(42))
        assertEquals(initial.recipient, restart.list().single().address)
    }

    @Test fun editAndCancelInvalidateStaleAlarmsAndPersistTheSelectedSimAndBody() {
        assertTrue(queue.schedule(null, initial, 100L) { armed.add(it) })
        val first = armed.single()
        val reopened = ScheduledOutbox(prefs)
        assertEquals(first, reopened.messages.value.single())
        assertNull(reopened.claim(first.id, first.revision, 499L, false))
        assertTrue(reopened.schedule(first, first.copy(body = "new", at = 600L), 400L) { armed.add(it) })
        assertNull(reopened.claim(first.id, first.revision, 500L, false))
        assertFalse(reopened.cancel(first))
        assertTrue(reopened.cancel(armed.last()))
        assertTrue(ScheduledOutbox(prefs).messages.value.isEmpty())
        assertNull(reopened.claim(first.id, armed.last().revision, 600L, false))
    }

    @Test fun manualSendAndBothAlarmModesOnlyClaimOnceEvenIfProcessRestarts() {
        queue.schedule(null, initial, 100L) { armed.add(it) }
        val scheduled = armed.single()
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(3)
        val claims = try {
            val attempts = (0..2).map { source ->
                pool.submit(Callable {
                    start.await()
                    queue.claim(scheduled.id, scheduled.revision, scheduled.at, sendNow = source == 0)
                })
            }
            start.countDown()
            attempts.mapNotNull { it.get() }
        } finally { pool.shutdownNow() }
        assertEquals(1, claims.size)
        assertFalse(queue.cancel(scheduled))
        val recovered = ScheduledOutbox(prefs)
        assertEquals(SendPhase.Unconfirmed, recovered.messages.value.single().phase)
        assertNull(recovered.claim(scheduled.id, scheduled.revision, scheduled.at, true))
        queue.finish(claims.single(), null)
        assertTrue(ScheduledOutbox(prefs).messages.value.isEmpty())
    }

    @Test fun failedArmingLeavesTheOriginalScheduleAndAttentionRequiresUserAction() {
        queue.schedule(null, initial, 100L) { armed.add(it) }
        val first = armed.single()
        assertThrows(IllegalStateException::class.java) {
            queue.schedule(first, first.copy(body = "replacement"), 200L) { error("alarm unavailable") }
        }
        assertEquals(first, queue.messages.value.single())
        assertThrows(IllegalArgumentException::class.java) {
            queue.schedule(first, first.copy(at = 99L), 100L) { error("unexpected alarm") }
        }
        val manual = requireNotNull(queue.claim(first.id, first.revision, 150L, true))
        queue.finish(manual, SendPhase.NeedsAttention)
        assertNull(queue.claim(first.id, first.revision, 700L, false))
        assertNotNull(queue.claim(first.id, first.revision, 701L, true))
    }
}
