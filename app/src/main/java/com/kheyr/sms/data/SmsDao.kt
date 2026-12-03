package com.kheyr.sms.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.kheyr.sms.search.HistoryMessage
import kotlinx.coroutines.flow.Flow
import java.time.Instant

data class MessageIdentifier(val threadId: Long, val id: Long)

data class PinListItem(val id: Long, val displayName: String, val pinnedAt: Instant?)

private const val PIN_LIST = """
    SELECT t.id, t.displayName, s.pinnedAt FROM thread_state s JOIN threads t ON t.id = s.threadId
    JOIN messages m ON m.id = (SELECT id FROM messages WHERE threadId = t.id ORDER BY timestamp DESC, id DESC LIMIT 1)
    WHERE s.isPinned = 1 AND s.isSpam = 0 AND s.isArchived = 0
    ORDER BY s.pinnedAt DESC, m.timestamp DESC, t.id ASC
"""

data class SpamFolderSummary(val conversations: Int, val received: Int, val lastSevenDays: Int)

/**
 * One incoming message the active rule pack has never scored, joined with the sender name the
 * preview row needs. [receiptEvidence] carries the previous verdict's version so the screen can
 * tell "never checked" apart from "checked by an older pack".
 */
data class SpamRescanRow(
    val id: Long,
    val threadId: Long,
    val address: String,
    val displayName: String,
    val body: String,
    val timestamp: Instant,
    val receiptEvidence: String?,
)

/** The column changes a completed rescan writes back for one message. */
data class SpamAssessmentUpdate(
    val messageId: Long,
    val evidence: String,
    val score: Int,
    val category: String?,
)

data class SpamCleanupPreview(val eligible: Int, val saved: Int)
data class SpamCleanupTarget(val id: Long, val threadId: Long, val telephonyId: Long?)
private const val OLD_SPAM = " FROM messages m JOIN thread_state s ON s.threadId = m.threadId WHERE s.isSpam = 1 AND m.timestamp < :cutoff"

data class ConversationStorage(val threadId: Long, val displayName: String, val messageCount: Long, val textBytes: Long)

private const val THREAD_WITH_LATEST = """
        SELECT t.id, t.address, t.displayName, m.body AS lastMessage, m.timestamp AS lastMessageAt,
            (SELECT COUNT(*) FROM messages unread
                WHERE unread.threadId = t.id AND unread.direction = 'Incoming' AND unread.read = 0) AS unreadCount,
            CASE WHEN m.direction = 'Incoming' THEN 1
                 WHEN m.direction = 'Outgoing' AND m.status IN ('Sending', 'Sent', 'Delivered') THEN 0
                 ELSE COALESCE((SELECT relevant.direction = 'Incoming' FROM messages relevant
                     WHERE relevant.threadId = t.id AND (relevant.direction = 'Incoming' OR
                         (relevant.direction = 'Outgoing' AND relevant.status IN ('Sending', 'Sent', 'Delivered')))
                     ORDER BY relevant.timestamp DESC, relevant.id DESC LIMIT 1), 0)
            END AS lastRelevantIncoming,
            COALESCE(s.isPinned, 0) AS isPinned, s.pinnedAt AS pinnedAt, COALESCE(s.isMuted, 0) AS isMuted,
            COALESCE(s.isSpam, 0) AS isSpam, COALESCE(s.isArchived, 0) AS isArchived, m.simSlot AS simSlot
        FROM threads t
        JOIN messages m ON m.id = (SELECT newest.id FROM messages newest WHERE newest.threadId = t.id ORDER BY newest.timestamp DESC, newest.id DESC LIMIT 1)
        LEFT JOIN thread_state s ON s.threadId = t.id
"""
data class UnreadTarget(val id: Long, val telephonyId: Long?)

data class MessageSpamDetails(val receiptEvidence: String?, val spamScore: Int, val manuallyMarkedSpam: Boolean?, val userNotSpam: Boolean?)

private const val FAILED_OUTGOING = "m.direction = 'Outgoing' AND m.status = 'Failed'"

@Dao
interface SmsDao {
    @Query("""
        SELECT m.receiptEvidence, m.spamScore, s.manuallyMarkedSpam, s.userNotSpam FROM messages m
        LEFT JOIN thread_state s ON s.threadId = m.threadId WHERE m.id = :id AND m.direction = 'Incoming'
    """)
    fun observeSpamDetails(id: Long): Flow<MessageSpamDetails?>

    @Query("SELECT id, threadId, timestamp AS sentAt FROM messages WHERE id = :id")
    suspend fun reminderTarget(id: Long): com.kheyr.sms.reminder.ReminderTarget?

    @Query("""
        SELECT COUNT(*) FROM messages m LEFT JOIN thread_state s ON s.threadId = m.threadId
        WHERE m.read = 0 AND m.direction = 'Incoming' AND COALESCE(s.isSpam, 0) = 0 AND COALESCE(s.isArchived, 0) = 0
    """)
    fun unreadInboxMessageCount(): Int
    @Query("""
        SELECT address FROM messages
        WHERE direction = 'Outgoing' AND status IN ('Sent', 'Delivered')
        GROUP BY address ORDER BY MAX(timestamp) DESC, MAX(id) DESC
    """)
    fun recentSentAddresses(): List<String>

    @Query("SELECT threadId, id FROM messages WHERE threadId IN (:threads)")
    fun messageIdsInThreads(threads: List<Long>): List<MessageIdentifier>

    @Query("""
        SELECT m.id, m.body FROM messages m
        LEFT JOIN thread_state s ON s.threadId = m.threadId
        WHERE m.direction = 'Incoming' AND COALESCE(s.isSpam, 0) = 0
        ORDER BY m.timestamp DESC, m.id DESC
    """)
    fun receivedWidgetCandidates(): android.database.Cursor

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertThread(thread: SmsThreadEntity)

    @Query("SELECT * FROM threads WHERE id IN (:ids)")
    fun draftRecipients(ids: List<Long>): List<SmsThreadEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertThreadState(state: ThreadStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSyncSpamMetadata(metadata: SyncSpamMetadataEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertMessage(message: SmsMessageEntity): Long

    @Transaction
    fun insertIncomingSms(message: SmsMessageEntity): Long {
        val id = insertSms(message.copy(direction = MessageDirection.Incoming, status = MessageStatus.Received))
        // A provider notification can import this row before the receiver completes its own insert.
        if (id < 0 && message.telephonyId != null && message.receiptEvidence != null) {
            attachReceiptEvidence(message.telephonyId, message.threadId, message.timestamp, message.receiptEvidence, message.spamScore, message.categoryId)
        }
        return id
    }

    @Query("""
        UPDATE messages SET receiptEvidence = :evidence, spamScore = :score, categoryId = :category
        WHERE telephonyId = :providerId AND threadId = :thread AND timestamp = :receivedAt
        AND direction = 'Incoming' AND receiptEvidence IS NULL
    """)
    fun attachReceiptEvidence(providerId: Long, thread: Long, receivedAt: Instant, evidence: String, score: Int, category: String?)

    @Query("""
        UPDATE messages SET receiptEvidence = :evidence, spamScore = :score, categoryId = :category
        WHERE id = :messageId AND direction = 'Incoming'
    """)
    fun updateSpamAssessment(messageId: Long, evidence: String, score: Int, category: String?)

    @Transaction
    fun applySpamAssessments(updates: List<SpamAssessmentUpdate>) {
        updates.forEach { updateSpamAssessment(it.messageId, it.evidence, it.score, it.category) }
    }

    @Transaction
    fun insertOutgoingSms(message: SmsMessageEntity): Long = insertSms(message.copy(direction = MessageDirection.Outgoing))

    @Query("""
        INSERT INTO threads (id, address, displayName, createdAt)
        VALUES (:id, :address, :displayName, :createdAt)
        ON CONFLICT(id) DO UPDATE SET
            address = excluded.address,
            displayName = CASE WHEN threads.displayName = threads.address THEN excluded.displayName ELSE threads.displayName END,
            createdAt = MIN(threads.createdAt, excluded.createdAt)
    """)
    fun upsertThreadInitial(id: Long, address: String, displayName: String, createdAt: Instant)

    @Transaction
    fun insertSms(message: SmsMessageEntity): Long {
        upsertThreadInitial(message.threadId, message.address, message.address, message.timestamp)
        insertThreadState(ThreadStateEntity(message.threadId))
        return insertMessage(message)
    }

    /**
     * Inserts a batch and reports the row id each message actually received, in the order given.
     *
     * The ids matter to the caller: an entity handed in with `id = 0` gets a fresh AUTOINCREMENT id,
     * so anything keyed by message id afterwards - the sync payload above all - has to use the new
     * id rather than whatever the in-memory copy was carrying. `insertMessage` ignores conflicts and
     * reports -1 when it did not insert, and that value is passed through unchanged.
     */
    @Transaction
    fun insertSmsBatch(messages: List<SmsMessageEntity>): List<Long> = messages.map { insertSms(it) }

    @Query("SELECT COALESCE(MAX(telephonyId), 0) FROM messages WHERE telephonyId IS NOT NULL")
    fun latestSyncedTelephonyId(): Long

    @Query(THREAD_WITH_LATEST + """
        WHERE COALESCE(s.isSpam, 0) = 0 AND COALESCE(s.isArchived, 0) = 0
        ORDER BY COALESCE(s.isPinned, 0) DESC, s.pinnedAt DESC, m.timestamp DESC
    """)
    fun inboxThreads(): List<ThreadWithLatestMessage>

    @Query(THREAD_WITH_LATEST + """
        WHERE COALESCE(s.isSpam, 0) = 1
        ORDER BY m.timestamp DESC
    """)
    fun spamThreads(): List<ThreadWithLatestMessage>

    /**
     * Incoming messages the current rule pack has not scored.
     *
     * A current verdict is encoded with a `1|<version>|` prefix, so anything else - an older
     * version, a malformed row, or no evidence at all - is a candidate. Spam threads are skipped
     * because their messages are already out of the inbox, and `userNotSpam` threads because an
     * automatic rescan must not override a "Not spam" correction. Archived threads stay in scope:
     * archiving only hides a conversation, it does not make its messages non-spam.
     */
    @Query("""
        SELECT m.id, m.threadId, m.address, t.displayName, m.body, m.timestamp, m.receiptEvidence
        FROM messages m
        JOIN threads t ON t.id = m.threadId
        LEFT JOIN thread_state s ON s.threadId = m.threadId
        WHERE m.direction = 'Incoming'
          AND COALESCE(s.isSpam, 0) = 0
          AND COALESCE(s.userNotSpam, 0) = 0
          AND (m.receiptEvidence IS NULL OR m.receiptEvidence NOT LIKE :currentEvidencePrefix)
        ORDER BY m.timestamp DESC, m.id DESC
    """)
    fun spamRescanRows(currentEvidencePrefix: String): List<SpamRescanRow>

    @Query("""
        SELECT COUNT(DISTINCT m.threadId) AS conversations,
               COUNT(CASE WHEN m.direction = 'Incoming' THEN 1 END) AS received,
               COUNT(CASE WHEN m.direction = 'Incoming' AND m.timestamp >= :since THEN 1 END) AS lastSevenDays
        FROM messages m JOIN thread_state s ON s.threadId = m.threadId
        WHERE s.isSpam = 1
    """)
    fun spamFolderSummary(since: Instant): Flow<SpamFolderSummary>

    @Query(THREAD_WITH_LATEST + """
        WHERE COALESCE(s.isArchived, 0) = 1 AND COALESCE(s.isSpam, 0) = 0
        ORDER BY m.timestamp DESC
    """)
    fun archivedThreads(): List<ThreadWithLatestMessage>

    @Query(THREAD_WITH_LATEST + " WHERE t.id = :id")
    fun threadWithLatest(id: Long): ThreadWithLatestMessage?

    @Query("""
        SELECT m.threadId, t.displayName, COUNT(*) AS messageCount,
               SUM(LENGTH(CAST(m.body AS BLOB))) AS textBytes
        FROM messages m JOIN threads t ON t.id = m.threadId
        GROUP BY m.threadId, t.displayName ORDER BY textBytes DESC, m.threadId ASC
    """)
    fun observeConversationStorage(): Flow<List<ConversationStorage>>

    @Query("SELECT * FROM messages WHERE threadId = :threadId ORDER BY timestamp ASC, id ASC")
    fun messagesForThread(threadId: Long): List<SmsMessageEntity>

    @Query("SELECT * FROM messages ORDER BY timestamp ASC, id ASC")
    fun allMessages(): List<SmsMessageEntity>

    // timestamp is stored as epoch millis by Converters, so the Instant parameter binds directly.
    @Query("SELECT COUNT(CASE WHEN m.bookmarkedAt IS NULL THEN 1 END) AS eligible, COUNT(m.bookmarkedAt) AS saved" + OLD_SPAM)
    fun observeSpamCleanup(cutoff: Instant): Flow<SpamCleanupPreview>

    @Query("SELECT MAX(id) FROM messages")
    fun latestMessageId(): Long?

    @Query("SELECT m.id, m.threadId, m.telephonyId" + OLD_SPAM +
        " AND m.bookmarkedAt IS NULL AND m.id <= :throughId ORDER BY m.id LIMIT 256")
    fun cleanupCandidates(cutoff: Instant, throughId: Long): List<SpamCleanupTarget>

    @Transaction
    fun deleteExpiredSpamBatch(cutoff: Instant, throughId: Long, sync: Boolean): List<SpamCleanupTarget> {
        val targets = cleanupCandidates(cutoff, throughId)
        if (targets.isEmpty()) return targets
        deleteMessagesByIds(targets.map { it.id })
        if (sync) {
            val now = Instant.now()
            targets.forEach { target -> insertSyncEvent(com.kheyr.sms.sync.deleteQueueEvent(target.threadId, target.id, now)) }
        }
        return targets
    }

    @Query("SELECT * FROM messages WHERE body LIKE '%' || :query || '%' OR address LIKE '%' || :query || '%' ORDER BY timestamp DESC, id DESC")
    fun searchMessages(query: String): List<SmsMessageEntity>

    @Query("""
        SELECT id, threadId, body, timestamp FROM messages WHERE id < :before
        AND timestamp >= :fromMillis AND timestamp < :untilMillis ORDER BY id DESC LIMIT :limit
    """)
    fun historyBatch(before: Long, limit: Int, fromMillis: Long = Long.MIN_VALUE, untilMillis: Long = Long.MAX_VALUE): List<HistoryMessage>

    @Query("SELECT * FROM messages m WHERE " + FAILED_OUTGOING + " ORDER BY m.timestamp ASC, m.id ASC")
    fun failedOutgoingMessages(): List<SmsMessageEntity>

    @Query(MESSAGE_LIST_SELECT + " WHERE " + FAILED_OUTGOING + " ORDER BY m.timestamp DESC, m.id DESC")
    fun observeFailedOutgoing(hidePreview: Boolean): Flow<List<MessageListEntry>>

    @Transaction
    fun ensureThreadState(threadId: Long) {
        insertThreadState(ThreadStateEntity(threadId))
    }

    @Transaction
    fun markThreadRead(threadId: Long) {
        ensureThreadState(threadId)
        markThreadReadMessages(threadId)
    }

    @Query("UPDATE messages SET read = 1 WHERE threadId = :threadId AND direction = 'Incoming'")
    fun markThreadReadMessages(threadId: Long)

    @Query("""
        SELECT id, telephonyId FROM messages WHERE threadId = :threadId AND direction = 'Incoming'
        AND read = 0 AND timestamp <= :at AND id <= :lastId
    """)
    fun notificationReadTargets(threadId: Long, at: Instant, lastId: Long): List<UnreadTarget>

    @Query("UPDATE messages SET read = 1 WHERE id IN (:ids) AND direction = 'Incoming'")
    fun markCapturedRead(ids: List<Long>)

    @Transaction
    fun markReadThrough(threadId: Long, at: Instant, lastId: Long): List<Long> {
        val targets = notificationReadTargets(threadId, at, lastId)
        targets.chunked(500).forEach { batch -> markCapturedRead(batch.map { it.id }) }
        return targets.mapNotNull { it.telephonyId }
    }

    @Query("""
        SELECT id, telephonyId FROM messages
        WHERE threadId = :threadId AND direction = 'Incoming'
          AND NOT EXISTS (SELECT 1 FROM messages WHERE threadId = :threadId AND direction = 'Incoming' AND read = 0)
        ORDER BY timestamp DESC, id DESC LIMIT 1
    """)
    fun newestIncomingForUnread(threadId: Long): UnreadTarget?

    @Query("UPDATE messages SET read = 0 WHERE id = :id AND direction = 'Incoming'")
    fun setIncomingUnread(id: Long)

    @Transaction
    fun markThreadUnread(threadId: Long): UnreadTarget? {
        val target = newestIncomingForUnread(threadId) ?: return null
        setIncomingUnread(target.id)
        return target
    }

    @Transaction
    fun updatePinned(threadId: Long, isPinned: Boolean, pinnedAt: Instant?) {
        ensureThreadState(threadId)
        updatePinnedState(threadId, isPinned, pinnedAt)
    }

    @Query("UPDATE thread_state SET isPinned = :isPinned, pinnedAt = :pinnedAt WHERE threadId = :threadId")
    fun updatePinnedState(threadId: Long, isPinned: Boolean, pinnedAt: Instant?)

    @Query(PIN_LIST)
    fun observePinList(): Flow<List<PinListItem>>

    @Query(PIN_LIST)
    fun pinList(): List<PinListItem>

    @Insert
    fun insertSyncEvent(event: SyncQueueEntity)

    @Transaction
    fun changePinAndQueue(id: Long, pinned: Boolean, at: Instant?, sync: Boolean) {
        updatePinned(id, pinned, at)
        if (sync) insertSyncEvent(com.kheyr.sms.sync.pinQueueEvent(id, pinned, at))
    }

    @Query("UPDATE thread_state SET pinnedAt = :at WHERE threadId = :id AND isPinned = 1 AND isSpam = 0 AND isArchived = 0")
    fun moveExistingPin(id: Long, at: Instant): Int

    @Transaction
    fun savePinOrder(draft: List<Long>, now: Instant, sync: Boolean): Boolean {
        val rows = pinList()
        if (rows.size < 2) return false
        val ids = rows.map { it.id }
        val order = com.kheyr.sms.domain.PinnedOrder.reconcile(draft, ids)
        val ranks = rows.map { it.pinnedAt }
        // Reuse the existing timestamps if they already distinguish every position. Legacy null/tied
        // ranks get unique millisecond values so a later message cannot perturb the saved order.
        val reusable = ranks.none { it == null } && ranks.distinct().size == ranks.size
        val previous = rows.associate { it.id to it.pinnedAt }
        order.forEachIndexed { index, id ->
            val at = if (reusable) requireNotNull(ranks[index]) else Instant.ofEpochMilli(now.toEpochMilli() - index)
            if (previous[id] == at) return@forEachIndexed
            val changed = moveExistingPin(id, at)
            if (sync && changed == 1) insertSyncEvent(com.kheyr.sms.sync.pinQueueEvent(id, true, at))
        }
        return true
    }

    @Transaction
    fun updateArchived(threadId: Long, isArchived: Boolean) {
        ensureThreadState(threadId)
        updateArchivedState(threadId, isArchived)
    }

    @Query("UPDATE thread_state SET isArchived = :isArchived WHERE threadId = :threadId")
    fun updateArchivedState(threadId: Long, isArchived: Boolean)

    @Query("""
        UPDATE thread_state SET isArchived = :target
        WHERE threadId = :threadId AND isSpam = 0 AND isArchived = :expected
          AND EXISTS (SELECT 1 FROM messages WHERE threadId = :threadId)
    """)
    fun changeArchivedIfCurrent(threadId: Long, expected: Boolean, target: Boolean): Int

    @Transaction
    fun updateSpam(threadId: Long, isSpam: Boolean) {
        ensureThreadState(threadId)
        updateSpamState(threadId, isSpam)
    }

    // The UI path records the user's intent as well as the flag: marking a thread "Not spam" pins that
    // decision so [autoMarkSpam] can no longer re-flag it, and marking it spam again clears the override.
    @Query("UPDATE thread_state SET isSpam = :isSpam, manuallyMarkedSpam = :isSpam, userNotSpam = NOT :isSpam WHERE threadId = :threadId")
    fun updateSpamState(threadId: Long, isSpam: Boolean)

    @Query("SELECT COALESCE(userNotSpam, 0) FROM thread_state WHERE threadId = :threadId")
    fun isUserNotSpam(threadId: Long): Boolean?

    /**
     * Automatic (classifier-driven) spam flagging. Unlike [updateSpam] this respects an earlier
     * "Not spam" correction and never touches [ThreadStateEntity.userNotSpam] itself.
     */
    @Transaction
    /**
     * Returns false when the user has restored this thread with "Not spam", meaning the classifier
     * does not get to touch it; the caller must then treat the message as a normal inbox message
     * rather than silently suppressing it.
     */
    fun autoMarkSpam(threadId: Long): Boolean {
        ensureThreadState(threadId)
        if (isUserNotSpam(threadId) == true) return false
        markSpamAutomatically(threadId)
        return true
    }

    @Query("UPDATE thread_state SET isSpam = 1 WHERE threadId = :threadId")
    fun markSpamAutomatically(threadId: Long)

    @Transaction
    fun updateMuted(threadId: Long, isMuted: Boolean) {
        ensureThreadState(threadId)
        updateMutedState(threadId, isMuted)
    }

    @Query("UPDATE thread_state SET isMuted = :isMuted WHERE threadId = :threadId")
    fun updateMutedState(threadId: Long, isMuted: Boolean)

    @Query("UPDATE messages SET status = :status WHERE id = :messageId")
    fun updateSendStatus(messageId: Long, status: MessageStatus)

    @Query("UPDATE messages SET status = :status WHERE telephonyId = :telephonyId")
    fun updateSendStatusByTelephonyId(telephonyId: Long, status: MessageStatus)

    @Query("UPDATE messages SET status = 'Sending', simSlot = :subscriptionId WHERE telephonyId = :telephonyId")
    fun markSendingVia(telephonyId: Long, subscriptionId: Int)

    @Query("""
        SELECT telephonyId FROM messages
        WHERE telephonyId IS NOT NULL AND direction = 'Outgoing' AND status != 'Delivered'
        ORDER BY timestamp DESC
        LIMIT :limit
    """)
    fun recentOutgoingTelephonyIds(limit: Int): List<Long>

    @Query("SELECT * FROM messages WHERE telephonyId = :telephonyId LIMIT 1")
    fun messageByTelephonyId(telephonyId: Long): SmsMessageEntity?

    @Query("""
        UPDATE messages
        SET threadId = :threadId, address = :address, body = :body, timestamp = :timestamp,
            direction = :direction, status = :status, read = :read, simSlot = :simSlot
        WHERE telephonyId = :telephonyId
    """)
    fun updateTelephonyMessage(
        telephonyId: Long,
        threadId: Long,
        address: String,
        body: String,
        timestamp: Instant,
        direction: MessageDirection,
        status: MessageStatus,
        read: Boolean,
        simSlot: Int?,
    ): Int

    @Transaction
    fun upsertTelephonyMessage(message: SmsMessageEntity) {
        val telephonyId = message.telephonyId
        if (telephonyId == null) {
            insertSms(message)
            return
        }
        val existing = messageByTelephonyId(telephonyId)
        if (existing == null) {
            insertSms(message)
        } else {
            val direction = if (
                existing.direction == MessageDirection.Outgoing &&
                message.direction == MessageDirection.Incoming
            ) {
                MessageDirection.Outgoing
            } else {
                message.direction
            }
            val status = if (direction == MessageDirection.Outgoing) {
                preferOutgoingSendStatus(existing.status, message.status)
            } else {
                message.status
            }
            updateTelephonyMessage(
                telephonyId = telephonyId,
                threadId = message.threadId,
                address = message.address,
                body = message.body,
                timestamp = message.timestamp,
                direction = direction,
                status = status,
                read = message.read,
                simSlot = message.simSlot,
            )
            // Re-syncing an existing message must not reset the thread row: upsertThreadInitial keeps a
            // display name the user/contacts already gave the thread and the earliest createdAt (B-30).
            upsertThreadInitial(message.threadId, message.address, message.address, message.timestamp)
        }
    }

    @Transaction
    fun upsertTelephonyMessageBatch(messages: List<SmsMessageEntity>) {
        messages.forEach(::upsertTelephonyMessage)
    }

    @Query("SELECT telephonyId FROM messages WHERE telephonyId IS NOT NULL")
    fun syncedTelephonyIds(): List<Long>

    @Query("SELECT telephonyId FROM messages WHERE telephonyId >= :start AND telephonyId <= :end")
    fun syncedTelephonyIdsInRange(start: Long, end: Long): List<Long>

    @Query(THREAD_WITH_LATEST + """
        WHERE COALESCE(s.isPinned, 0) = 1 AND COALESCE(s.isSpam, 0) = 0 AND COALESCE(s.isArchived, 0) = 0
        ORDER BY s.pinnedAt DESC, m.timestamp DESC, t.id ASC
    """)
    fun pinnedThreads(): List<ThreadWithLatestMessage>

    @Query("DELETE FROM messages WHERE threadId = :threadId")
    fun deleteThreadMessages(threadId: Long)

    @Query("DELETE FROM messages WHERE id IN (:ids)")
    fun deleteMessagesByIds(ids: List<Long>)

    @Query("SELECT * FROM messages WHERE id IN (:ids)")
    fun messagesByIds(ids: List<Long>): List<SmsMessageEntity>

    @Transaction
    fun deleteConfirmedMessages(threadId: Long, ids: List<Long>): List<SmsMessageEntity> {
        if (ids.isEmpty()) return emptyList()
        val batches = ids.chunked(500)
        val captured = batches.flatMap(::messagesByIds)
        if (captured.size != ids.size || captured.any { it.threadId != threadId }) return emptyList()
        batches.forEach(::deleteMessagesByIds)
        return captured
    }

    @Query("SELECT COALESCE(s.isMuted, 0) FROM thread_state s WHERE s.threadId = :threadId")
    fun isThreadMuted(threadId: Long): Boolean?

    @Query("SELECT COALESCE(s.isSpam, 0) FROM thread_state s WHERE s.threadId = :threadId")
    fun isThreadSpam(threadId: Long): Boolean?

    @Query("""
        SELECT threadId FROM messages
        WHERE address = :address AND body = :body AND direction = 'Outgoing'
        AND timestamp >= :since
        ORDER BY timestamp DESC LIMIT 1
    """)
    fun recentOutgoingThreadId(address: String, body: String, since: Instant): Long?

    @Query("SELECT * FROM sync_spam_metadata WHERE threadId = :threadId")
    fun syncSpamMetadata(threadId: Long): SyncSpamMetadataEntity?
}

private fun preferOutgoingSendStatus(local: MessageStatus, synced: MessageStatus): MessageStatus {
    if (local == MessageStatus.Sent || local == MessageStatus.Delivered) {
        return when (synced) {
            MessageStatus.Failed, MessageStatus.Sending -> local
            else -> synced
        }
    }
    return synced
}
