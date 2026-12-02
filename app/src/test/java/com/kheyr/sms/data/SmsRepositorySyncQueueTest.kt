package com.kheyr.sms.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.sync.ArchiveStatusSyncRecord
import com.kheyr.sms.sync.DeleteEventSyncRecord
import com.kheyr.sms.sync.InitialBackfillSyncRecord
import com.kheyr.sms.sync.MessageChangeSyncRecord
import com.kheyr.sms.sync.NotificationSettingsSyncRecord
import com.kheyr.sms.sync.PinnedStatusSyncRecord
import com.kheyr.sms.sync.RoomSyncQueueStore
import com.kheyr.sms.sync.SpamStatusSyncRecord
import com.kheyr.sms.sync.SyncSettings
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/** Covers the sync_queue feed added for B-03 and the retention helper added for B-18. */
@RunWith(RobolectricTestRunner::class)
class SmsRepositorySyncQueueTest {
    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var dao: SmsDao
    private lateinit var queue: RoomSyncQueueStore
    private lateinit var repository: SmsRepository

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.smsDao()
        queue = RoomSyncQueueStore(database.syncQueueDao())
        repository = SmsRepository(context, dao, queue)
    }

    @After fun tearDown() {
        database.close()
    }

    private fun enableSync() {
        AppPreferences(context).saveSyncSettings(SyncSettings(enabled = true, deviceId = "device-1"))
    }

    private fun pending() = queue.pendingRecords(100)

    @Test fun reorderingPinsHandlesTiedRanksAndKeepsConcurrentUnpinsAndNewPins() = runBlocking {
        for (thread in 1L..4L) dao.insertIncomingSms(entity(thread, "message"))
        for (thread in 1L..3L) dao.updatePinned(thread, true, Instant.EPOCH)
        val staleDraft = listOf(3L, 2L, 1L)
        dao.updatePinned(2L, false, null)
        dao.updatePinned(4L, true, Instant.EPOCH.plusSeconds(5))
        enableSync()
        assertTrue(repository.savePinOrder(staleDraft))
        val saved = dao.pinList()
        assertEquals(listOf(4L, 3L, 1L), saved.map { it.id })
        assertEquals(3, saved.map { it.pinnedAt }.distinct().size)
        val events = pending().filterIsInstance<PinnedStatusSyncRecord>()
        assertEquals(saved.map { it.id }.toSet(), events.map { it.threadId }.toSet())
        assertTrue(events.all { it.isPinned && saved.single { p -> p.id == it.threadId }.pinnedAt == it.pinnedAt })
        assertEquals(false, dao.threadWithLatest(2L)?.isPinned)
        assertTrue(repository.savePinOrder(saved.map { it.id }))
        assertEquals(events, pending().filterIsInstance<PinnedStatusSyncRecord>())
    }

    @Test fun receiptEvidenceSurvivesImportRaceRefreshAndManualFolderDecisions() = runBlocking {
        val provider = entity(7, "private").copy(telephonyId = 99L)
        dao.upsertTelephonyMessage(provider)
        val receipt = provider.copy(spamScore = 77, receiptEvidence = "1|2|70|Spam|MessageKeyword=77", categoryId = "advertising")
        dao.insertIncomingSms(receipt)
        dao.insertIncomingSms(receipt.copy(receiptEvidence = "later rule pack", spamScore = 0))
        dao.upsertTelephonyMessage(provider.copy(read = true))
        val matched = dao.messageByTelephonyId(99L)!!
        assertEquals(receipt.receiptEvidence, matched.receiptEvidence)
        assertEquals(77, matched.spamScore)
        dao.autoMarkSpam(7)
        assertEquals(null, dao.observeSpamDetails(matched.id).first()?.manuallyMarkedSpam)
        dao.updateSpam(7, true)
        assertEquals(true, dao.observeSpamDetails(matched.id).first()?.manuallyMarkedSpam)
        dao.updateSpam(7, false)
        val restored = dao.observeSpamDetails(matched.id).first()!!
        assertEquals(true, restored.userNotSpam)
        assertEquals(false, restored.manuallyMarkedSpam)
        assertEquals(receipt.receiptEvidence, restored.receiptEvidence)
    }

    @Test fun reminderLookupResolvesOnlyExistingMessagesByTheirOriginalIdentity() = runBlocking {
        val first = dao.insertIncomingSms(entity(4, "sensitive body", Instant.ofEpochMilli(17)))
        val next = dao.insertIncomingSms(entity(4, "another message", Instant.ofEpochMilli(18)))
        assertEquals(com.kheyr.sms.reminder.ReminderTarget(first, 4L, 17L), dao.reminderTarget(first))
        dao.deleteMessagesByIds(listOf(first))
        assertEquals(null, dao.reminderTarget(first))
        assertEquals(com.kheyr.sms.reminder.ReminderTarget(next, 4L, 18L), dao.reminderTarget(next))
    }

    @Test fun manualBackupSnapshotExcludesNewerQueuedEventsEvenWhenTheirTimestampIsEarlier() {
        val dao = database.syncQueueDao()
        val event = SyncQueueEntity(eventType = "test", payloadJson = "{}", createdAt = Instant.EPOCH)
        val first = dao.insert(event)
        val boundary = dao.lastPendingId()!!
        val later = dao.insert(event.copy(createdAt = Instant.EPOCH.minusSeconds(1)))
        assertEquals(first, dao.firstPendingId(boundary))
        assertEquals(listOf(first), dao.pending(100, boundary).map { it.id })
        dao.deleteByIds(listOf(first))
        assertEquals(null, dao.firstPendingId(boundary))
        assertEquals(listOf(later), dao.pending(100).map { it.id })
    }

    @Test fun progressExcludesUploadedChangesAndIgnoresOldDeviceCompletion() = runBlocking {
        enableSync()
        val queueDao = database.syncQueueDao()
        val record = SyncQueueEntity(eventType = "test", payloadJson = "{}", createdAt = Instant.EPOCH)
        val id = queueDao.insert(record)
        queueDao.insert(record)
        assertEquals(2, queueDao.observePendingCount().first())
        queueDao.markUploaded(listOf(id))
        assertEquals(1, queueDao.observePendingCount().first())
        val preferences = AppPreferences(context)
        preferences.recordUpload("device-1", Instant.EPOCH)
        assertEquals(Instant.EPOCH, preferences.observeLastUpload().first())
        preferences.saveSyncSettings(SyncSettings(deviceId = "device-2"))
        preferences.recordUpload("device-1", Instant.now())
        assertEquals(null, preferences.observeLastUpload().first())
    }

    @Test fun nothingIsQueuedWhileSyncIsDisabled() = runBlocking {
        val messageId = repository.insertIncomingSms(threadId = 1, address = "+989120000000", body = "hello")
        repository.updatePinned(1, true)
        repository.updateArchived(1, true)
        repository.updateSpam(1, true)
        repository.updateMuted(1, true)
        repository.autoMarkSpam(1)
        // Asserted while the message still exists, so the 0 means "sync is off", not "nothing to queue".
        assertEquals(0, repository.enqueueInitialBackfill())
        repository.deleteLocalMessagesByIds(listOf(messageId))

        assertEquals(emptyList<Any>(), pending())
    }

    @Test fun insertedMessageIsQueuedAndDecodesBack() {
        enableSync()

        repository.insertIncomingSms(threadId = 7, address = "+989120000000", body = "salam", timestamp = Instant.parse("2026-01-01T00:00:00Z"))

        val record = pending().single() as MessageChangeSyncRecord
        assertEquals(7L, record.message.threadId)
        assertEquals("+989120000000", record.message.address)
        assertEquals("salam", record.message.body)
        assertEquals(MessageDirection.Incoming, record.message.direction)
        assertEquals(MessageStatus.Received, record.message.status)
    }

    @Test fun outgoingSendStatusTransitionsAreQueued() {
        enableSync()

        val messageId = repository.insertOutgoingSms(threadId = 7, address = "+989120000000", body = "hi")
        repository.updateSendStatus(messageId, MessageStatus.Sent)

        val statuses = pending().filterIsInstance<MessageChangeSyncRecord>().map { it.message.status }
        assertEquals(listOf(MessageStatus.Sending, MessageStatus.Sent), statuses)
    }

    @Test fun threadStateChangesAreQueuedWithDecodablePayloads() = runBlocking {
        enableSync()
        repository.insertIncomingSms(threadId = 3, address = "+989120000000", body = "hello")

        repository.updatePinned(3, true, Instant.parse("2026-02-01T00:00:00Z"))
        repository.updateArchived(3, true)
        repository.updateSpam(3, true)
        repository.updateMuted(3, true)

        val records = pending().drop(1)
        val pin = records[0] as PinnedStatusSyncRecord
        assertEquals(3L, pin.threadId)
        assertTrue(pin.isPinned)
        assertEquals(Instant.parse("2026-02-01T00:00:00Z"), pin.pinnedAt)
        assertTrue((records[1] as ArchiveStatusSyncRecord).isArchived)
        assertTrue((records[2] as SpamStatusSyncRecord).isSpam)
        assertTrue((records[3] as NotificationSettingsSyncRecord).settings.muted)
    }

    @Test fun deletingLocalMessagesQueuesADeleteEvent() = runBlocking {
        enableSync()
        val messageId = repository.insertIncomingSms(threadId = 4, address = "+989120000000", body = "hello")

        repository.deleteLocalMessagesByIds(listOf(messageId))

        val delete = pending().filterIsInstance<DeleteEventSyncRecord>().single()
        assertEquals(messageId, delete.messageId)
        assertTrue(dao.messagesForThread(4).isEmpty())
    }

    @Test fun selectedDeletionIsAtomicScopedAndUpdatesSavedAndSyncViews() = runBlocking {
        enableSync()
        val saved = database.bookmarkDao()
        val first = repository.insertIncomingSms(74, "7400", "selected", telephonyId = 741)
        val second = repository.insertIncomingSms(74, "7400", "also selected", telephonyId = 742)
        val outside = repository.insertIncomingSms(75, "7500", "other thread", telephonyId = 751)
        saved.setSaved(first, 1)
        saved.setSaved(outside, 2)
        val captured = setOf(first, second)
        val later = repository.insertIncomingSms(74, "7400", "new arrival", telephonyId = 743)
        assertEquals(false, repository.deleteSelectedConversationMessages(74, setOf(first, outside)))
        assertEquals(false, repository.deleteSelectedConversationMessages(74, setOf(first, Long.MAX_VALUE)))
        assertEquals(true, repository.deleteSelectedConversationMessages(74, captured))
        assertEquals(false, repository.deleteSelectedConversationMessages(74, captured))
        assertEquals(listOf(later), dao.messagesForThread(74).map { it.id })
        assertEquals(listOf(outside), saved.observeSaved(false).first().map { it.id })
        assertEquals(captured, pending().filterIsInstance<DeleteEventSyncRecord>().mapTo(mutableSetOf()) { it.messageId })
        val tombstones = context.getSharedPreferences("kheyr_deleted_telephony_ids", Context.MODE_PRIVATE)
            .getString("telephony_ids", null).orEmpty().split(',').toSet()
        assertTrue(tombstones.containsAll(listOf("741", "742")))
        assertTrue("743" !in tombstones && "751" !in tombstones)
        assertEquals(true, repository.deleteSelectedConversationMessages(74, setOf(later)))
        assertTrue(dao.messagesForThread(74).isEmpty())
    }

    @Test fun undoingADeleteQueuesTheRestoredRowsUnderTheirNewIds() = runBlocking {
        enableSync()
        val originalId = repository.insertIncomingSms(threadId = 5, address = "+989120000000", body = "undo me")
        val snapshot = repository.loadLocalMessageEntities(5)
        repository.deleteLocalMessagesByIds(listOf(originalId))

        repository.restoreThreadMessages(snapshot)

        // The row comes back under a fresh AUTOINCREMENT id, so the sync event has to carry that id
        // and not the snapshot's. Uploading the old one would key the restored copy to the row the
        // delete event already removed, and the other devices would keep believing it is gone.
        val restored = dao.messagesForThread(5).single()
        assertTrue("restore should not reuse the deleted row's id", restored.id != originalId)
        val queued = pending().filterIsInstance<MessageChangeSyncRecord>().last()
        assertEquals(restored.id, queued.message.id)
        assertEquals("undo me", queued.message.body)
    }

    @Test fun initialBackfillQueuesEveryLocalMessage() = runBlocking {
        dao.insertIncomingSms(entity(threadId = 1, body = "one"))
        dao.insertIncomingSms(entity(threadId = 2, body = "two"))
        enableSync()

        assertEquals(2, repository.enqueueInitialBackfill())

        val bodies = pending().filterIsInstance<InitialBackfillSyncRecord>().map { it.message.body }
        assertEquals(listOf("one", "two"), bodies)
    }

    @Test fun autoMarkSpamRespectsAUserNotSpamCorrectionAndQueuesNothingForIt() {
        enableSync()
        repository.insertIncomingSms(threadId = 9, address = "+989120000000", body = "prize")
        dao.updateSpam(9, false)

        repository.autoMarkSpam(9)

        assertEquals(false, dao.isThreadSpam(9))
        assertTrue(pending().none { it is SpamStatusSyncRecord })
    }

    @Test fun deleteSpamOlderThanNeverDeletesWhenRetentionIsZero() = runBlocking {
        dao.insertIncomingSms(entity(threadId = 1, body = "old spam", at = Instant.parse("2020-01-01T00:00:00Z")))
        dao.updateSpam(1, true)

        assertEquals(0, repository.deleteSpamOlderThan(0))
        assertEquals(SpamCleanupPreview(0, 0), repository.spamCleanupPreview(0).first())
        assertEquals(1, dao.messagesForThread(1).size)
    }

    @Test fun retentionRechecksBookmarksRestorationsAndOnlyRemovesConfirmedOriginalRows() = runBlocking {
        val old = Instant.parse("2026-01-01T00:00:00Z")
        val cutoff = old.plusSeconds(86400)
        val saved = dao.insertIncomingSms(entity(1L, "saved", old))
        val restored = dao.insertIncomingSms(entity(2L, "restored", old))
        val eligible = dao.insertIncomingSms(entity(3L, "discard", old))
        dao.insertIncomingSms(entity(3L, "at cutoff", cutoff))
        (1L..3L).forEach { dao.updateSpam(it, true) }
        val boundary = dao.latestMessageId()!!
        assertEquals(SpamCleanupPreview(3, 0), dao.observeSpamCleanup(cutoff).first())
        database.bookmarkDao().setSaved(saved, 42L)
        dao.updateSpam(2L, false)
        val later = dao.insertIncomingSms(entity(3L, "imported after run began", old))
        assertEquals(SpamCleanupPreview(2, 1), dao.observeSpamCleanup(cutoff).first())
        val removed = dao.deleteExpiredSpamBatch(cutoff, boundary, sync = true)
        assertEquals(listOf(eligible), removed.map { it.id })
        assertEquals(listOf(eligible), pending().filterIsInstance<DeleteEventSyncRecord>().map { it.messageId })
        assertEquals(setOf(saved, restored, later), dao.messagesByIds(listOf(saved, restored, later)).map { it.id }.toSet())
        assertEquals(SpamCleanupPreview(1, 1), dao.observeSpamCleanup(cutoff).first())
        assertEquals(emptyList<SpamCleanupTarget>(), dao.deleteExpiredSpamBatch(cutoff, boundary, sync = false))
        repository.deleteSelectedConversationMessages(1L, setOf(saved))
        assertEquals(emptyList<SmsMessageEntity>(), dao.messagesForThread(1L))
    }

    @Test fun deleteSpamOlderThanDeletesOnlyOldSpamMessages() = runBlocking {
        dao.insertIncomingSms(entity(threadId = 1, body = "old spam", at = Instant.parse("2020-01-01T00:00:00Z")))
        dao.insertIncomingSms(entity(threadId = 1, body = "fresh spam", at = Instant.now()))
        dao.insertIncomingSms(entity(threadId = 2, body = "old but not spam", at = Instant.parse("2020-01-01T00:00:00Z")))
        dao.updateSpam(1, true)

        assertEquals(1, repository.deleteSpamOlderThan(30))

        assertEquals(listOf("fresh spam"), dao.messagesForThread(1).map { it.body })
        assertEquals(1, dao.messagesForThread(2).size)
    }

    private fun entity(threadId: Long, body: String, at: Instant = Instant.parse("2026-01-01T00:00:00Z")) = SmsMessageEntity(
        threadId = threadId,
        address = "+989120000000",
        body = body,
        timestamp = at,
        direction = MessageDirection.Incoming,
        status = MessageStatus.Received,
        read = false,
    )
}
