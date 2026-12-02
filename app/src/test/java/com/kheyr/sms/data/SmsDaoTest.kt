package com.kheyr.sms.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class SmsDaoTest {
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

    @Test fun historyBatchesReturnTheOriginalBodyAndContinueAtTheNextId() {
        val first = dao.insertIncomingSms(message(threadId = 1, body = "first", at = "2026-01-01T00:00:00Z"))
        val second = dao.insertIncomingSms(message(threadId = 1, body = "second", at = "2026-01-02T00:00:00Z"))
        val latest = dao.historyBatch(Long.MAX_VALUE, 1).single()
        assertEquals(second, latest.id)
        assertEquals("second", latest.body)
        assertEquals(listOf(first), dao.historyBatch(second, 2).map { it.id })
    }

    @Test fun historyDatesConstrainDatabasePagesBeforeLimitAndComposeWithThreadScope() = runBlocking {
        val date = java.time.LocalDate.parse("2026-03-08").toEpochDay()
        val bounds = com.kheyr.sms.search.HistoryDateRange(date, date).bounds(java.time.ZoneId.of("America/New_York"))
        fun add(thread: Long, time: Long) = dao.insertIncomingSms(message(thread, body = "order", at = Instant.ofEpochMilli(time).toString()))
        add(1L, bounds.fromMillis - 1)
        val start = add(1L, bounds.fromMillis)
        val end = add(1L, bounds.untilMillis - 1)
        add(2L, bounds.fromMillis + 1)
        repeat(5) { add(1L, bounds.untilMillis + it) }
        val rows = dao.historyBatch(Long.MAX_VALUE, 2, bounds.fromMillis, bounds.untilMillis)
        assertEquals(2, rows.size)
        assertEquals(end, rows.last().id)
        val repo = SmsRepository(ApplicationProvider.getApplicationContext(), dao)
        assertEquals(listOf(end, start), repo.searchHistory(setOf(1L), "order", Long.MAX_VALUE, bounds).messages.map { it.id })
        assertEquals(listOf(start), repo.searchHistory(setOf(1L), "order", end, bounds).messages.map { it.id })
    }

    @Test fun manualRefreshReportsProviderAccessAndRetainsCachedConversation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = SmsRepository(context, dao)
        dao.insertIncomingSms(message(31, body = "cached"))
        var reply = DeviceInboxRefreshResult.Updated
        val provider = object : android.content.ContentProvider() {
            override fun onCreate() = true
            override fun query(uri: android.net.Uri, projection: Array<out String>?, selection: String?,
                selectionArgs: Array<out String>?, sortOrder: String?): android.database.Cursor? = when (reply) {
                DeviceInboxRefreshResult.Updated -> android.database.MatrixCursor(projection ?: emptyArray())
                DeviceInboxRefreshResult.PermissionRequired -> throw SecurityException()
                DeviceInboxRefreshResult.Unavailable -> null
            }
            override fun getType(uri: android.net.Uri): String? = null
            override fun insert(uri: android.net.Uri, values: android.content.ContentValues?): android.net.Uri? = null
            override fun delete(uri: android.net.Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: android.net.Uri, values: android.content.ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
        }
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("sms", provider)
        for (outcome in DeviceInboxRefreshResult.entries) {
            reply = outcome
            assertEquals(outcome, repository.syncTelephonyMessages())
            assertEquals("cached", repository.loadLocalThreads().single().lastMessage)
        }
    }

    @Test fun providerRefreshKeepsStoredMessageCategory() {
        val categorized = message(1, body = "order").copy(telephonyId = 42, categoryId = "delivery")
        dao.insertIncomingSms(categorized)
        dao.upsertTelephonyMessage(categorized.copy(categoryId = null, read = true))
        assertEquals("delivery", dao.messagesForThread(1).single().categoryId)
    }

    @Test fun insertGroupsMessagesByThreadWithLatestPreviewAndUnreadCount() {
        dao.insertIncomingSms(message(threadId = 1, body = "older", at = "2026-01-01T00:00:00Z", read = false))
        dao.insertIncomingSms(message(threadId = 1, body = "newer", at = "2026-01-02T00:00:00Z", read = true))
        dao.insertOutgoingSms(message(threadId = 2, body = "outgoing", at = "2026-01-03T00:00:00Z", direction = MessageDirection.Outgoing, status = MessageStatus.Sent, read = true))

        val threads = dao.inboxThreads()

        assertEquals(listOf(2L, 1L), threads.map { it.id })
        assertEquals("newer", threads.single { it.id == 1L }.lastMessage)
        assertEquals(1, threads.single { it.id == 1L }.unreadCount)
    }

    @Test fun awaitingReplyUsesLatestRelevantRowEvenWithIdenticalTimestampsAndLateImports() {
        val incoming = message(threadId = 1, read = true)
        val outgoing = incoming.copy(direction = MessageDirection.Outgoing, status = MessageStatus.Failed)
        dao.insertOutgoingSms(outgoing)
        assertEquals(false, dao.threadWithLatest(1)?.lastRelevantIncoming)
        dao.insertIncomingSms(incoming)
        val attempt = dao.insertOutgoingSms(outgoing)
        assertEquals(true, dao.inboxThreads().single().lastRelevantIncoming)
        for (status in listOf(MessageStatus.Sending, MessageStatus.Sent, MessageStatus.Delivered)) {
            dao.updateSendStatus(attempt, status)
            assertEquals(false, dao.threadWithLatest(1)?.lastRelevantIncoming)
        }
        dao.insertOutgoingSms(outgoing)
        dao.insertIncomingSms(incoming.copy(timestamp = incoming.timestamp.minusMillis(1)))
        assertEquals(false, dao.inboxThreads().single().lastRelevantIncoming)
        dao.insertIncomingSms(incoming)
        assertEquals(true, dao.inboxThreads().single().lastRelevantIncoming)
        val retry = dao.insertOutgoingSms(outgoing.copy(status = MessageStatus.Sending))
        assertEquals(false, dao.inboxThreads().single().lastRelevantIncoming)
        dao.updateSendStatus(retry, MessageStatus.Failed)
        assertEquals(true, dao.inboxThreads().single().lastRelevantIncoming)
        dao.updatePinned(1, true, incoming.timestamp)
        assertEquals(true, dao.pinnedThreads().single().lastRelevantIncoming)
        dao.updateArchived(1, true)
        assertEquals(true, dao.archivedThreads().single().lastRelevantIncoming)
        dao.updateArchived(1, false)
        dao.updateSpam(1, true)
        assertEquals(true, dao.spamThreads().single().lastRelevantIncoming)
    }

    @Test fun spamAndArchivedThreadsAreHiddenFromInboxAndQueryableInFolders() {
        dao.insertIncomingSms(message(threadId = 1, at = "2026-01-01T00:00:00Z"))
        dao.insertIncomingSms(message(threadId = 2, at = "2026-01-02T00:00:00Z"))
        dao.insertIncomingSms(message(threadId = 3, at = "2026-01-03T00:00:00Z"))

        dao.updateSpam(2, true)
        dao.updateArchived(3, true)

        assertEquals(listOf(1L), dao.inboxThreads().map { it.id })
        assertEquals(listOf(2L), dao.spamThreads().map { it.id })
        assertEquals(listOf(3L), dao.archivedThreads().map { it.id })
    }

    @Test fun spamSummaryCountsIncomingMessagesInCurrentSpamConversations() = runBlocking {
        val since = Instant.parse("2026-01-02T00:00:00Z")
        dao.insertIncomingSms(message(threadId = 1, at = "2026-01-01T00:00:00Z"))
        dao.insertIncomingSms(message(threadId = 1, at = since.toString()))
        dao.insertOutgoingSms(message(threadId = 1, at = "2026-01-03T00:00:00Z"))
        dao.insertIncomingSms(message(threadId = 2, at = "2026-01-03T00:00:00Z"))
        dao.updateSpam(1, true)
        assertEquals(SpamFolderSummary(1, 2, 1), dao.spamFolderSummary(since).first())
        dao.updateSpam(1, false)
        assertEquals(SpamFolderSummary(0, 0, 0), dao.spamFolderSummary(since).first())
    }

    @Test fun pinnedThreadsSortBeforeRecentUnpinnedThreadsByPinnedDate() {
        dao.insertIncomingSms(message(threadId = 1, at = "2026-01-01T00:00:00Z"))
        dao.insertIncomingSms(message(threadId = 2, at = "2026-01-02T00:00:00Z"))
        dao.insertIncomingSms(message(threadId = 3, at = "2026-01-03T00:00:00Z"))

        dao.updatePinned(1, true, Instant.parse("2026-01-05T00:00:00Z"))
        dao.updatePinned(2, true, Instant.parse("2026-01-04T00:00:00Z"))

        assertEquals(listOf(1L, 2L, 3L), dao.inboxThreads().map { it.id })
    }


    @Test fun batchInsertTracksLatestSyncedTelephonyId() {
        dao.insertSmsBatch(listOf(
            message(threadId = 1, body = "first", at = "2026-01-01T00:00:00Z").copy(telephonyId = 10),
            message(threadId = 1, body = "second", at = "2026-01-02T00:00:00Z").copy(telephonyId = 12),
        ))

        assertEquals(12L, dao.latestSyncedTelephonyId())
        assertEquals(listOf(1L), dao.inboxThreads().map { it.id })
        assertEquals("second", dao.inboxThreads().single().lastMessage)
    }

    @Test fun sendStatusCanBeUpdatedByTelephonyId() {
        dao.upsertTelephonyMessage(
            message(threadId = 1, direction = MessageDirection.Outgoing, status = MessageStatus.Sending, read = true)
                .copy(telephonyId = 77),
        )

        dao.updateSendStatusByTelephonyId(77, MessageStatus.Sent)

        assertEquals(MessageStatus.Sent, dao.messageByTelephonyId(77)?.status)
    }

    @Test fun recentOutgoingTelephonyIdsReturnsUndeliveredOutgoingMessages() {
        dao.upsertTelephonyMessage(
            message(threadId = 1, direction = MessageDirection.Outgoing, status = MessageStatus.Sending, read = true)
                .copy(telephonyId = 11),
        )
        dao.upsertTelephonyMessage(
            message(threadId = 2, direction = MessageDirection.Outgoing, status = MessageStatus.Delivered, read = true)
                .copy(telephonyId = 12),
        )

        assertEquals(listOf(11L), dao.recentOutgoingTelephonyIds(10))
    }

    @Test fun sendStatusCanBeUpdatedAfterOutgoingInsert() {
        val messageId = dao.insertOutgoingSms(message(threadId = 1, direction = MessageDirection.Outgoing, status = MessageStatus.Sending, read = true))

        dao.updateSendStatus(messageId, MessageStatus.Delivered)

        assertEquals(MessageStatus.Delivered, database.query("SELECT status FROM messages WHERE id = ?", arrayOf(messageId)).use {
            it.moveToFirst()
            MessageStatus.valueOf(it.getString(0))
        })
    }

    @Test fun failedOutboxOpensOriginalIdAcrossThreadsAndDropsRecoveredOrDeletedRows() = runBlocking {
        val first = dao.insertOutgoingSms(message(20, body = "private A", at = "2026-03-01T12:00:00Z", status = MessageStatus.Failed))
        val last = dao.insertOutgoingSms(message(21, body = "private B", at = "2026-03-02T12:00:00Z", status = MessageStatus.Failed))
        dao.insertOutgoingSms(message(22, status = MessageStatus.Sent))
        dao.insertMessage(message(23, direction = MessageDirection.Incoming, status = MessageStatus.Failed))
        val visible = dao.observeFailedOutgoing(false)
        assertEquals(listOf(last to 21L, first to 20L), visible.first().map { it.id to it.threadId })
        assertEquals(listOf("private B", "private A"), visible.first().map { it.preview })
        assertEquals(listOf(null, null), dao.observeFailedOutgoing(true).first().map { it.preview })
        dao.updateSendStatus(last, MessageStatus.Sending)
        assertEquals(listOf(first), visible.first().map { it.id })
        dao.deleteMessagesByIds(listOf(first))
        assertEquals(emptyList<Long>(), visible.first().map { it.id })
    }
    @Test fun conversationMessagesLoadChronologicallyAndCanBeMarkedRead() {
        dao.insertIncomingSms(message(threadId = 1, body = "later", at = "2026-01-02T00:00:00Z", read = false))
        dao.insertIncomingSms(message(threadId = 1, body = "earlier", at = "2026-01-01T00:00:00Z", read = false))

        assertEquals(listOf("earlier", "later"), dao.messagesForThread(1).map { it.body })

        dao.markThreadRead(1)

        assertEquals(0, dao.inboxThreads().single { it.id == 1L }.unreadCount)
    }

    @Test fun unreadMarksLatestIncomingOnlyOncePreservingExistingUnreadAndOutgoingOnlyThreads() {
        val older = dao.insertIncomingSms(message(10, body = "old", read = true))
        dao.insertIncomingSms(message(10, body = "earlier tie", at = "2026-03-02T00:00:00Z", read = true))
        val newest = dao.insertIncomingSms(message(10, body = "latest tie", at = "2026-03-02T00:00:00Z", read = true).copy(telephonyId = 783))
        dao.insertOutgoingSms(message(10, body = "sent later", at = "2026-03-03T00:00:00Z", read = true))
        dao.insertOutgoingSms(message(11, read = true))
        assertEquals(UnreadTarget(newest, 783), dao.markThreadUnread(10))
        assertEquals(null, dao.markThreadUnread(10))
        assertEquals(null, dao.markThreadUnread(11))
        assertEquals(listOf(newest), dao.messagesForThread(10).filterNot { it.read }.map { it.id })
        assertEquals(1, dao.inboxThreads().single { it.id == 10L }.unreadCount)
        assertEquals(0, dao.inboxThreads().single { it.id == 11L }.unreadCount)
        dao.markThreadRead(10)
        dao.setIncomingUnread(older)
        assertEquals(null, dao.markThreadUnread(10))
        assertEquals(listOf(older), dao.messagesForThread(10).filterNot { it.read }.map { it.id })
        dao.markThreadRead(10)
        assertEquals(0, dao.inboxThreads().single { it.id == 10L }.unreadCount)
    }

    @Test fun markUnreadUpdatesOnlyTheMatchingProviderRowAndSkipsLocalOnlyCopies() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = SmsRepository(context, dao)
        val changes = org.robolectric.Shadows.shadowOf(context.contentResolver)
        val before = changes.updateStatements.size
        dao.insertIncomingSms(message(10, read = true).copy(telephonyId = 783))
        dao.insertIncomingSms(message(11, read = true))
        assertEquals(true, repository.markThreadUnread(10))
        assertEquals(false, repository.markThreadUnread(10))
        assertEquals(true, repository.markThreadUnread(11))
        val update = changes.updateStatements.drop(before).single()
        assertEquals("content://sms/783", update.uri.toString())
        assertEquals(0, update.contentValues.getAsInteger(android.provider.Telephony.Sms.READ))
        assertEquals(listOf("10", android.provider.Telephony.Sms.MESSAGE_TYPE_INBOX.toString()), update.selectionArgs.toList())
    }

    @Test fun telephonyUpsertRefreshesExistingMessageState() {
        dao.upsertTelephonyMessage(
            message(threadId = 1, body = "pending", at = "2026-01-01T00:00:00Z", direction = MessageDirection.Outgoing, status = MessageStatus.Sending, read = true)
                .copy(telephonyId = 42),
        )
        dao.upsertTelephonyMessage(
            message(threadId = 1, body = "sent", at = "2026-01-02T00:00:00Z", direction = MessageDirection.Outgoing, status = MessageStatus.Sent, read = true)
                .copy(telephonyId = 42),
        )

        val stored = dao.messageByTelephonyId(42)

        assertEquals(MessageStatus.Sent, stored?.status)
        assertEquals("sent", stored?.body)
        assertEquals("sent", dao.inboxThreads().single().lastMessage)
    }

    @Test fun searchFailedMessagesMutedThreadsAndSpamMetadataAreAvailableLocally() {
        dao.insertIncomingSms(message(threadId = 1, body = "bank alert", at = "2026-01-01T00:00:00Z"))
        dao.insertOutgoingSms(message(threadId = 2, body = "retry me", at = "2026-01-02T00:00:00Z", direction = MessageDirection.Outgoing, status = MessageStatus.Failed, read = true))
        dao.updateMuted(1, true)
        dao.upsertSyncSpamMetadata(SyncSpamMetadataEntity(threadId = 1, spamScore = 72.0, spamReason = "url,winner"))

        assertEquals(listOf("bank alert"), dao.searchMessages("bank").map { it.body })
        assertEquals(listOf("retry me"), dao.failedOutgoingMessages().map { it.body })
        assertEquals(true, dao.inboxThreads().single { it.id == 1L }.isMuted)
        assertEquals("url,winner", dao.syncSpamMetadata(1)?.spamReason)
    }

    @Test fun spamRetentionQueriesSelectOnlySpamMessagesOlderThanTheCutoff() {
        dao.insertIncomingSms(message(threadId = 1, body = "old spam", at = "2026-01-01T00:00:00Z"))
        dao.insertIncomingSms(message(threadId = 1, body = "new spam", at = "2026-03-01T00:00:00Z"))
        dao.insertIncomingSms(message(threadId = 2, body = "old ham", at = "2026-01-01T00:00:00Z"))
        dao.autoMarkSpam(1)

        val ids = dao.cleanupCandidates(Instant.parse("2026-02-01T00:00:00Z"), Long.MAX_VALUE).map { it.id }

        assertEquals(listOf("old spam"), dao.messagesByIds(ids).map { it.body })
        assertEquals(listOf("old spam", "old ham", "new spam"), dao.allMessages().map { it.body })
    }

    @Test fun storageUsesActualUtf8BytesAndOpensThreadsAcrossFolders() = runBlocking {
        val largest = "سلام 📨"
        dao.insertSms(message(7, largest))
        dao.insertSms(message(7, ""))
        dao.insertSms(message(8, "one"))
        dao.updateArchived(7, true)
        val rows = dao.observeConversationStorage().first()
        assertEquals(listOf(7L, 8L), rows.map { it.threadId })
        assertEquals(largest.toByteArray(Charsets.UTF_8).size.toLong(), rows.first().textBytes)
        assertEquals(2L, rows.first().messageCount)
        assertEquals(true, dao.threadWithLatest(7)?.isArchived)
    }

    private fun message(
        threadId: Long,
        body: String = "message $threadId",
        at: String = "2026-01-01T00:00:00Z",
        direction: MessageDirection = MessageDirection.Incoming,
        status: MessageStatus = MessageStatus.Received,
        read: Boolean = false,
    ) = SmsMessageEntity(
        threadId = threadId,
        address = "+100$threadId",
        body = body,
        timestamp = Instant.parse(at),
        direction = direction,
        status = status,
        read = read,
    )
}
