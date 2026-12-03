package com.kheyr.sms.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Telephony
import android.util.Log
import com.kheyr.sms.domain.SpamEvidence
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.search.HistoryPage
import com.kheyr.sms.search.searchHistoryPage
import com.kheyr.sms.spam.SpamRescanAssessment
import com.kheyr.sms.spam.SpamRescanMessage
import com.kheyr.sms.sync.RoomSyncQueueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Instant
import java.time.temporal.ChronoUnit

class SmsRepository(
    private val context: Context,
    private val smsDao: SmsDao = AppDatabase.getInstance(context).smsDao(),
    injectedSyncQueueStore: RoomSyncQueueStore? = null,
) {
    // Every message write and every thread-state change funnels through this class, so this is where
    // sync_queue gets fed (B-03). Built lazily so a caller that injects only [smsDao] never forces the
    // encrypted store open, and so a sync-disabled install never touches the queue at all.
    private val syncQueueStore: RoomSyncQueueStore by lazy {
        injectedSyncQueueStore ?: RoomSyncQueueStore(AppDatabase.getInstance(context).syncQueueDao())
    }

    private val preferences: AppPreferences by lazy { AppPreferences(context) }

    /**
     * Telephony ids the user deleted. Android silently ignores a provider delete from a non-default
     * SMS app, so the system rows can survive the delete and the gap-window backfill in
     * [findMissingTelephonyIds] would re-import the conversation seconds later (B-13). Stored in this
     * class's own preferences file (never [AppPreferences]) as a bounded, newest-last id list.
     */
    private val deletedTelephonyIdPrefs: SharedPreferences by lazy {
        context.getSharedPreferences(DELETED_TELEPHONY_IDS_PREFS, Context.MODE_PRIVATE)
    }

    suspend fun loadLocalThreads(): List<SmsThread> = withContext(Dispatchers.IO) {
        smsDao.inboxThreads().map { it.toModel() }
    }

    suspend fun loadLocalThread(id: Long): SmsThread? = withContext(Dispatchers.IO) {
        smsDao.threadWithLatest(id)?.toModel()
    }

    suspend fun draftRecipients(ids: List<Long>): Map<Long, SmsThreadEntity> = withContext(Dispatchers.IO) {
        ids.chunked(800).flatMap(smsDao::draftRecipients).associateBy { it.id }
    }

    suspend fun syncTelephonyMessages(): DeviceInboxRefreshResult = withContext(Dispatchers.IO) {
        try {
            syncNewTelephonyMessages()
            refreshRecentOutgoingMessages()
            DeviceInboxRefreshResult.Updated
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: SecurityException) { DeviceInboxRefreshResult.PermissionRequired }
        catch (_: Exception) { DeviceInboxRefreshResult.Unavailable }
    }

    /**
     * Imports exactly these provider rows. Callers use this right after writing a message to the
     * provider themselves (send, retry, notification reply), so it is a positive assertion that the
     * rows are live: any tombstone on those ids is stale and is dropped rather than honoured.
     */
    suspend fun syncTelephonyMessagesByIds(telephonyIds: List<Long>) = withContext(Dispatchers.IO) {
        if (telephonyIds.isEmpty()) return@withContext
        forgetDeletedTelephonyIds(telephonyIds)
        syncTelephonyMessages(telephonyIds = telephonyIds)
    }

    suspend fun loadPinnedThreads(): List<SmsThread> = withContext(Dispatchers.IO) { smsDao.pinnedThreads().map { it.toModel() } }

    suspend fun loadSpamThreads(): List<SmsThread> = withContext(Dispatchers.IO) { smsDao.spamThreads().map { it.toModel() } }

    fun spamFolderSummary() = flow {
        emitAll(smsDao.spamFolderSummary(Instant.now().minus(7, ChronoUnit.DAYS)))
    }.flowOn(Dispatchers.IO)

    /**
     * Messages the active rule version has never judged. The SQL keeps the scan bounded to non-spam
     * threads and skips conversations the user corrected; decoding the old evidence here only
     * enriches the preview, so a malformed verdict is simply shown as "never checked".
     */
    suspend fun spamRescanMessages(activeRuleVersion: Int): List<SpamRescanMessage> = withContext(Dispatchers.IO) {
        smsDao.spamRescanRows("1|$activeRuleVersion|%").map { row ->
            SpamRescanMessage(
                messageId = row.id,
                threadId = row.threadId,
                address = row.address,
                displayName = row.displayName.ifBlank { row.address },
                body = row.body,
                timestamp = row.timestamp,
                previousRuleVersion = SpamEvidence.decode(row.receiptEvidence)?.version,
            )
        }
    }

    /**
     * Persists every verdict from the preview, then files the conversations behind the selected
     * messages. Assessments are written even for messages the user left unchecked: they were
     * rescanned, and recording that keeps them out of the next preview while leaving them in the
     * inbox. Returns how many conversations actually left the inbox, so an already-spam thread or
     * one corrected with "Not spam" in the meantime is not counted.
     */
    suspend fun applySpamRescan(
        assessments: List<SpamRescanAssessment>,
        spamThreadIds: Set<Long>,
    ): Int = withContext(Dispatchers.IO) {
        smsDao.applySpamAssessments(
            assessments.map { assessment ->
                SpamAssessmentUpdate(
                    messageId = assessment.messageId,
                    evidence = assessment.evidence,
                    score = assessment.score,
                    category = assessment.category,
                )
            },
        )
        var moved = 0
        spamThreadIds.forEach { threadId ->
            val wasSpam = smsDao.isThreadSpam(threadId) == true
            if (autoMarkSpam(threadId) && !wasSpam) moved++
        }
        moved
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun spamCleanupPreview(days: Int): kotlinx.coroutines.flow.Flow<SpamCleanupPreview> {
        if (days <= 0) return flowOf(SpamCleanupPreview(0, 0))
        return flow {
            while (true) {
                emit(Instant.now().minus(days.toLong(), ChronoUnit.DAYS))
                delay(60_000L)
            }
        }.flatMapLatest { cutoff -> smsDao.observeSpamCleanup(cutoff) }.flowOn(Dispatchers.IO)
    }

    suspend fun loadArchivedThreads(): List<SmsThread> = withContext(Dispatchers.IO) { smsDao.archivedThreads().map { it.toModel() } }

    fun insertIncomingSms(
        threadId: Long,
        address: String,
        body: String,
        timestamp: Instant = Instant.now(),
        telephonyId: Long? = null,
        read: Boolean = false,
        simSlot: Int? = null,
        categoryId: String? = null,
        spamScore: Int = 0,
        receiptEvidence: String? = null,
    ): Long {
        val message = SmsMessageEntity(
            telephonyId = telephonyId,
            threadId = threadId,
            address = address,
            body = body,
            timestamp = timestamp,
            direction = MessageDirection.Incoming,
            status = MessageStatus.Received,
            read = read,
            simSlot = simSlot,
            categoryId = categoryId,
            spamScore = spamScore,
            receiptEvidence = receiptEvidence,
        )
        val id = smsDao.insertIncomingSms(message)
        if (id <= 0) return telephonyId?.let { smsDao.messageByTelephonyId(it)?.id } ?: id
        enqueueMessageChange(message.copy(id = id))
        return id
    }

    fun insertOutgoingSms(
        threadId: Long,
        address: String,
        body: String,
        timestamp: Instant = Instant.now(),
        status: MessageStatus = MessageStatus.Sending,
        simSlot: Int? = null,
    ): Long {
        val message = SmsMessageEntity(
            threadId = threadId,
            address = address,
            body = body,
            timestamp = timestamp,
            direction = MessageDirection.Outgoing,
            status = status,
            read = true,
            simSlot = simSlot,
        )
        val id = smsDao.insertOutgoingSms(message)
        enqueueMessageChange(message.copy(id = id))
        return id
    }

    suspend fun updatePinned(threadId: Long, pinned: Boolean, pinnedAt: Instant? = if (pinned) Instant.now() else null) =
        withContext(Dispatchers.IO) {
            smsDao.changePinAndQueue(threadId, pinned, pinnedAt, syncEnabled())
        }

    suspend fun savePinOrder(draft: List<Long>): Boolean = withContext(Dispatchers.IO) {
        smsDao.savePinOrder(draft, Instant.now(), syncEnabled())
    }

    suspend fun updateArchived(threadId: Long, archived: Boolean) =
        withContext(Dispatchers.IO) {
            smsDao.updateArchived(threadId, archived)
            enqueueArchiveChange(threadId, archived)
        }

    suspend fun swipeArchive(threadId: Long, wasArchived: Boolean): Boolean = withContext(Dispatchers.IO) {
        val changed = smsDao.changeArchivedIfCurrent(threadId, wasArchived, !wasArchived) == 1
        if (changed) enqueueArchiveChange(threadId, !wasArchived)
        changed
    }

    private fun enqueueArchiveChange(threadId: Long, archived: Boolean) = enqueueForSync { store ->
        store.enqueueThreadState(threadId, "archive", JSONObject().put("is_archived", archived))
    }

    suspend fun updateSpam(threadId: Long, spam: Boolean) =
        withContext(Dispatchers.IO) {
            smsDao.updateSpam(threadId, spam)
            enqueueForSync { store ->
                store.enqueueThreadState(threadId, "spam", JSONObject().put("is_spam", spam))
            }
        }

    /**
     * Automatic (classifier-driven) spam flagging for the receive pipeline. Unlike [updateSpam] this
     * cannot stomp an explicit user "Not spam" correction (B-23), so the sync event is only queued
     * when the flag actually took.
     */
    /**
     * Flags [threadId] as spam unless the user has already corrected it with "Not spam".
     *
     * Returns whether the thread is spam afterwards, so the receive pipeline can tell "hidden as
     * spam" from "the user's correction stands" and still notify in the second case.
     */
    fun autoMarkSpam(threadId: Long): Boolean {
        val wasSpam = smsDao.isThreadSpam(threadId) == true
        if (!smsDao.autoMarkSpam(threadId)) return false
        // Only on the transition: re-enqueueing an identical event for every message on an
        // already-flagged spam thread would grow sync_queue without adding information.
        if (!wasSpam) {
            enqueueForSync { store ->
                store.enqueueThreadState(threadId, "spam", JSONObject().put("is_spam", true))
            }
        }
        return true
    }

    suspend fun updateMuted(threadId: Long, muted: Boolean) =
        withContext(Dispatchers.IO) {
            smsDao.updateMuted(threadId, muted)
            enqueueForSync { store ->
                store.enqueueThreadState(threadId, "notification", JSONObject().put("muted", muted))
            }
        }

    suspend fun markThreadRead(threadId: Long): Unit = withContext(Dispatchers.IO) {
        readStatusLock.withLock {
            smsDao.markThreadRead(threadId)
            val values = ContentValues().apply { put(Telephony.Sms.READ, 1) }
            try {
                context.contentResolver.update(
                    Telephony.Sms.CONTENT_URI,
                    values,
                    "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0",
                    arrayOf(threadId.toString()),
                )
            } catch (e: SecurityException) {
                // Writing to the provider is refused once the app is no longer the default SMS
                // handler; the local read state is already committed, so this must not throw (B-22).
                Log.w(TAG, "Unable to mark the thread read in the SMS provider", e)
            }
        }
    }

    suspend fun markThreadUnread(threadId: Long): Boolean = withContext(Dispatchers.IO) {
        readStatusLock.withLock {
            val target = smsDao.markThreadUnread(threadId) ?: return@withLock false
            target.telephonyId?.let { providerId ->
                try {
                    context.contentResolver.update(ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, providerId),
                        ContentValues().apply { put(Telephony.Sms.READ, 0) },
                        "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.TYPE} = ?",
                        arrayOf(threadId.toString(), Telephony.Sms.MESSAGE_TYPE_INBOX.toString()))
                } catch (_: SecurityException) {
                    Log.w(TAG, "Unable to mark the message unread in the SMS provider")
                } catch (_: IllegalArgumentException) {
                    Log.w(TAG, "The original SMS provider row is unavailable")
                }
            }
            true
        }
    }

    suspend fun markReadThrough(threadId: Long, at: Long, lastId: Long) = withContext(Dispatchers.IO) {
        readStatusLock.withLock {
            val providers = smsDao.markReadThrough(threadId, Instant.ofEpochMilli(at), lastId)
            val values = ContentValues().apply { put(Telephony.Sms.READ, 1) }
            try {
                for (ids in providers.chunked(500)) {
                    val placeholders = ids.joinToString(",") { "?" }
                    context.contentResolver.update(Telephony.Sms.CONTENT_URI, values,
                        "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_INBOX} AND ${Telephony.Sms._ID} IN ($placeholders)",
                        (listOf(threadId) + ids).map(Long::toString).toTypedArray())
                }
            } catch (_: SecurityException) {
                Log.w(TAG, "Unable to update notification read state in the SMS provider")
            }
        }
    }

    fun updateSendStatus(messageId: Long, status: MessageStatus) {
        smsDao.updateSendStatus(messageId, status)
        enqueueMessageChangeById(messageId)
    }

    private fun syncNewTelephonyMessages() {
        val lastSyncedId = smsDao.latestSyncedTelephonyId()
        syncTelephonyMessages(newerThanId = lastSyncedId, requireProvider = true)
        // Also check for any missing messages in a recent window to handle out-of-order inserts/backups.
        if (lastSyncedId > 0) {
            val windowStart = (lastSyncedId - SYNC_ID_GAP_WINDOW).coerceAtLeast(0)
            val locallyPresent = smsDao.syncedTelephonyIdsInRange(windowStart, lastSyncedId).toSet()
            val missing = findMissingTelephonyIds(windowStart, lastSyncedId, locallyPresent)
            if (missing.isNotEmpty()) {
                syncTelephonyMessages(telephonyIds = missing, requireProvider = true)
            }
        }
    }

    private fun findMissingTelephonyIds(start: Long, end: Long, locallyPresent: Set<Long>): List<Long> {
        val projection = arrayOf(Telephony.Sms._ID)
        val cursor = checkNotNull(context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            projection,
            "${Telephony.Sms._ID} >= ? AND ${Telephony.Sms._ID} <= ?",
            arrayOf(start.toString(), end.toString()),
            null,
        ))
        // Rows the user deleted must not come back even when the provider still holds them (B-13).
        val tombstoned = deletedTelephonyIds()
        return cursor.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(Telephony.Sms._ID)
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    if (id !in locallyPresent && id !in tombstoned) add(id)
                }
            }
        }
    }

    private fun refreshRecentOutgoingMessages() {
        smsDao.recentOutgoingTelephonyIds(RECENT_OUTGOING_REFRESH_LIMIT)
            .chunked(RECENT_OUTGOING_REFRESH_BATCH_SIZE)
            .forEach { ids -> syncTelephonyMessages(telephonyIds = ids, requireProvider = true) }
    }

    private fun syncTelephonyMessages(newerThanId: Long? = null, telephonyIds: List<Long>? = null, requireProvider: Boolean = false) {
        val selection: String
        val selectionArgs: Array<String>
        when {
            telephonyIds != null -> {
                if (telephonyIds.isEmpty()) return
                val placeholders = telephonyIds.joinToString(",") { "?" }
                selection = "${Telephony.Sms._ID} IN ($placeholders)"
                selectionArgs = telephonyIds.map(Long::toString).toTypedArray()
            }
            newerThanId != null -> {
                selection = "${Telephony.Sms._ID} > ?"
                selectionArgs = arrayOf(newerThanId.toString())
            }
            else -> return
        }
        // Drafts left behind by the previous SMS app are not messages the user sent; importing them
        // renders them as sent bubbles, so they are excluded at the query instead (B-29).
        val importSelection = "($selection) AND ${TelephonyDirectionMapper.IMPORTABLE_TYPE_SELECTION}"
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.READ,
            Telephony.Sms.TYPE,
            Telephony.Sms.STATUS,
            SUBSCRIPTION_ID,
        )
        val cursor = try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                importSelection,
                selectionArgs,
                "${Telephony.Sms._ID} ASC",
            )
        } catch (e: SecurityException) {
            // READ_SMS can be withdrawn when the app is no longer the default SMS handler. Keep the
            // already-synced local data instead of crashing the caller.
            if (requireProvider) throw e
            return
        }
        if (requireProvider) checkNotNull(cursor)
        cursor?.use { cursor ->
            val id = cursor.getColumnIndexOrThrow(Telephony.Sms._ID)
            val thread = cursor.getColumnIndexOrThrow(Telephony.Sms.THREAD_ID)
            val address = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val body = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val date = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
            val read = cursor.getColumnIndexOrThrow(Telephony.Sms.READ)
            val subId = cursor.getColumnIndex(SUBSCRIPTION_ID)
            val type = cursor.getColumnIndexOrThrow(Telephony.Sms.TYPE)
            val statusColumn = cursor.getColumnIndexOrThrow(Telephony.Sms.STATUS)
            val messages = mutableListOf<SmsMessageEntity>()
            // Rows the user deleted must never come back. Filtering only in findMissingTelephonyIds is
            // not enough: deleting the newest thread lowers latestSyncedTelephonyId, so the plain
            // "newer than" query reaches those rows again on the very next refresh (B-13).
            //
            // Only the discovery paths are filtered. An explicit id list means the caller just wrote
            // that row and wants it imported; the provider reuses rowids, so honouring a tombstone
            // there would silently drop a message the user actually sent.
            val tombstoned = if (telephonyIds == null) deletedTelephonyIds() else emptySet()
            while (cursor.moveToNext()) {
                val telephonyId = cursor.getLong(id)
                if (telephonyId in tombstoned) continue
                val messageType = cursor.getInt(type)
                // The query already excludes drafts; this keeps a provider that ignores the selection
                // from turning one into a sent bubble anyway (B-29).
                if (!TelephonyDirectionMapper.isImportableType(messageType)) continue
                val direction = TelephonyDirectionMapper.directionFromType(messageType)
                val status = if (direction == MessageDirection.Outgoing) {
                    messageStatus(messageType, cursor.getInt(statusColumn))
                } else {
                    MessageStatus.Received
                }
                messages += SmsMessageEntity(
                    telephonyId = telephonyId,
                    threadId = cursor.getLong(thread),
                    address = cursor.getString(address).orEmpty(),
                    simSlot = cursor.intOrNull(subId),
                    body = cursor.getString(body).orEmpty(),
                    timestamp = Instant.ofEpochMilli(cursor.getLong(date)),
                    direction = direction,
                    status = status,
                    read = cursor.getInt(read) != 0 || direction == MessageDirection.Outgoing,
                )
                if (messages.size == SYNC_INSERT_BATCH_SIZE) {
                    smsDao.upsertTelephonyMessageBatch(messages)
                    messages.clear()
                }
            }
            if (messages.isNotEmpty()) {
                smsDao.upsertTelephonyMessageBatch(messages)
            }
        }
    }

    suspend fun recentOutgoingThreadId(address: String, body: String, withinSeconds: Long = 120): Long? = withContext(Dispatchers.IO) {
        smsDao.recentOutgoingThreadId(address, body, Instant.now().minusSeconds(withinSeconds))
    }

    suspend fun deleteThreadMessages(threadId: Long) =
        withContext(Dispatchers.IO) {
            val deleted = if (syncEnabled()) smsDao.messagesForThread(threadId) else emptyList()
            // Read the provider ids BEFORE the delete: the delete itself is silently ignored when the
            // app is not the default SMS handler, and these ids are the tombstones that keep the
            // backfill from re-importing the thread on the next refresh (B-13).
            val telephonyIds = telephonyIdsForThread(threadId)
            smsDao.deleteThreadMessages(threadId)
            enqueueDeletes(deleted)
            try {
                context.contentResolver.delete(
                    Telephony.Sms.CONTENT_URI,
                    "${Telephony.Sms.THREAD_ID} = ?",
                    arrayOf(threadId.toString()),
                )
            } catch (e: SecurityException) {
                Log.w(TAG, "Unable to delete thread from the SMS provider", e)
            }
            recordDeletedTelephonyIds(telephonyIds)
            com.kheyr.sms.telephony.SmsPartProgress.forget(context, telephonyIds)
        }

    /** Deletes from Room and from the system SMS store. See [deleteLocalMessagesByIds] for the split halves. */
    suspend fun captureMessageIds(threads: Set<Long>): List<MessageIdentifier> = withContext(Dispatchers.IO) {
        threads.chunked(500).flatMap(smsDao::messageIdsInThreads)
    }

    suspend fun deleteMessagesByIds(ids: List<Long>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        val deleted = smsDao.messagesByIds(ids)
        smsDao.deleteMessagesByIds(ids)
        finishMessageDeletion(deleted)
    }

    suspend fun deleteSelectedConversationMessages(threadId: Long, ids: Set<Long>): Boolean = withContext(Dispatchers.IO) {
        val deleted = smsDao.deleteConfirmedMessages(threadId, ids.toList())
        if (deleted.isEmpty()) return@withContext false
        try {
            finishMessageDeletion(deleted)
        } finally {
            SmsRefreshEvents.notifyThreadChanged(threadId)
            com.kheyr.sms.widget.OtpWidgetProvider.onMessagesDeleted(context)
        }
        true
    }

    private fun finishMessageDeletion(deleted: List<SmsMessageEntity>) {
        try {
            deleteFromTelephony(deleted.mapNotNull { it.telephonyId })
        } finally {
            enqueueDeletes(deleted)
        }
    }

    /**
     * Room only, no provider write. Undo inside the snackbar window can therefore still restore
     * messages that have not left the system SMS store yet (B-14); [deleteTelephonyMessages] removes
     * them from the system store once the delete is committed.
     */
    suspend fun deleteLocalMessagesByIds(ids: List<Long>) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        val deleted = smsDao.messagesByIds(ids)
        smsDao.deleteMessagesByIds(ids)
        // Tombstone immediately, even though the provider rows survive until the undo window closes.
        // Without this the window is precisely the B-13 condition - gone from Room, still in the
        // provider - so a refresh during the snackbar, or simply the next launch if the process dies
        // before commit, re-imports the thread the user just deleted.
        recordDeletedTelephonyIds(deleted.mapNotNull { it.telephonyId })
        enqueueDeletes(deleted)
    }

    /** The system-SMS-store half of [deleteLocalMessagesByIds] (B-14). Records tombstones (B-13). */
    suspend fun deleteTelephonyMessages(telephonyIds: List<Long>) = withContext(Dispatchers.IO) {
        deleteFromTelephony(telephonyIds)
    }

    /**
     * Deletes spam messages older than [retentionDays] days, the "auto-delete spam after N days"
     * setting (B-18). Returns the number of messages deleted; 0 when [retentionDays] is 0 or less,
     * which the settings slider uses to mean "never".
     */
    suspend fun deleteSpamOlderThan(retentionDays: Int, stillEnabled: () -> Boolean = { true }): Int = withContext(Dispatchers.IO) {
        if (retentionDays <= 0) return@withContext 0
        val cutoff = Instant.now().minus(retentionDays.toLong(), ChronoUnit.DAYS)
        val boundary = smsDao.latestMessageId() ?: return@withContext 0
        var count = 0
        try {
            while (stillEnabled()) {
                currentCoroutineContext().ensureActive()
                val batch = smsDao.deleteExpiredSpamBatch(cutoff, boundary, syncEnabled())
                if (batch.isEmpty()) break
                count += batch.size
                deleteFromTelephony(batch.mapNotNull { it.telephonyId })
                batch.firstOrNull { com.kheyr.sms.receiver.ActiveConversation.isOpen(it.threadId) }?.let {
                    SmsRefreshEvents.notifyThreadChanged(it.threadId)
                }
            }
        } finally {
            if (count > 0) {
                SmsRefreshEvents.notifyThreadsChanged()
                com.kheyr.sms.widget.OtpWidgetProvider.onMessagesDeleted(context)
            }
        }
        count
    }

    private fun telephonyIdsForThread(threadId: Long): List<Long> {
        val cursor = try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms._ID),
                "${Telephony.Sms.THREAD_ID} = ?",
                arrayOf(threadId.toString()),
                null,
            )
        } catch (_: SecurityException) {
            return emptyList()
        }
        return cursor?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(Telephony.Sms._ID)
            buildList {
                while (cursor.moveToNext()) add(cursor.getLong(idCol))
            }
        }.orEmpty()
    }

    private fun deleteFromTelephony(telephonyIds: List<Long>) {
        if (telephonyIds.isEmpty()) return
        com.kheyr.sms.telephony.SmsPartProgress.forget(context, telephonyIds)
        // A non-default handler's write may be ignored. Persist tombstones before contacting the
        // provider so even a failed provider call cannot resurrect locally removed rows.
        recordDeletedTelephonyIds(telephonyIds)
        try {
            telephonyIds.chunked(500).forEach { batch ->
                val placeholders = batch.joinToString(",") { "?" }
                context.contentResolver.delete(
                    Telephony.Sms.CONTENT_URI,
                    "${Telephony.Sms._ID} IN ($placeholders)",
                    batch.map(Long::toString).toTypedArray(),
                )
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to delete messages from the SMS provider", e)
        }
    }

    private fun deletedTelephonyIds(): Set<Long> = readDeletedTelephonyIds().toSet()

    private fun readDeletedTelephonyIds(): List<Long> =
        deletedTelephonyIdPrefs.getString(KEY_DELETED_TELEPHONY_IDS, null)
            ?.splitToSequence(',')
            ?.mapNotNull(String::toLongOrNull)
            ?.toList()
            .orEmpty()

    private fun recordDeletedTelephonyIds(telephonyIds: List<Long>) {
        if (telephonyIds.isEmpty()) return
        // Read-modify-write, and this runs from the UI coroutine, the bulk-delete loop and the
        // notification-action thread, so serialise it or concurrent deletes drop each other's ids.
        synchronized(TOMBSTONE_LOCK) {
            val merged = LinkedHashSet(readDeletedTelephonyIds())
            // Re-added at the end so the newest ids are the ones that survive the bound below.
            merged.removeAll(telephonyIds.toSet())
            merged.addAll(telephonyIds)
            val bounded = merged.toList().takeLast(MAX_DELETED_TELEPHONY_IDS)
            deletedTelephonyIdPrefs.edit()
                .putString(KEY_DELETED_TELEPHONY_IDS, bounded.joinToString(","))
                .commit()
        }
    }

    /**
     * Drops tombstones for ids the provider has handed back to us as live rows again.
     *
     * The SMS provider does not use AUTOINCREMENT, so SQLite reuses the rowid of a deleted message:
     * delete the newest thread and the next SMS you send can be assigned one of the ids you just
     * tombstoned. Without this the tombstone would swallow that brand-new message - it would go out
     * over the air and never appear in the conversation.
     */
    private fun forgetDeletedTelephonyIds(telephonyIds: List<Long>) {
        if (telephonyIds.isEmpty()) return
        synchronized(TOMBSTONE_LOCK) {
            val remaining = readDeletedTelephonyIds() - telephonyIds.toSet()
            deletedTelephonyIdPrefs.edit()
                .putString(KEY_DELETED_TELEPHONY_IDS, remaining.joinToString(","))
                .commit()
        }
    }

    suspend fun loadLocalMessageEntities(threadId: Long): List<SmsMessageEntity> = withContext(Dispatchers.IO) {
        smsDao.messagesForThread(threadId)
    }

    /**
     * Undo of a delete still inside its snackbar window: puts the snapshot back, lifts the
     * tombstones so the provider rows are importable again, and - when sync is on - re-queues the
     * messages so the delete events already sitting in sync_queue do not leave other devices
     * believing the thread is gone.
     */
    suspend fun restoreThreadMessages(messages: List<SmsMessageEntity>) = withContext(Dispatchers.IO) {
        if (messages.isEmpty()) return@withContext
        // The snapshot is re-inserted with id = 0, so every row comes back under a NEW primary key.
        // The sync events have to carry those new ids: uploading the snapshot's old ids would key the
        // restored copy to rows that no longer exist locally, so the delete events already sitting in
        // sync_queue would still win and the other devices would keep believing the thread is gone.
        val reinserted = messages.map { it.copy(id = 0) }
        val newIds = smsDao.insertSmsBatch(reinserted)
        forgetDeletedTelephonyIds(messages.mapNotNull { it.telephonyId })
        enqueueForSync { store ->
            reinserted.forEachIndexed { index, message ->
                // insertSmsBatch reports -1 for a row it did not insert; only enqueue what landed.
                newIds.getOrNull(index)?.takeIf { it > 0 }?.let { id ->
                    store.enqueueMessage(message.copy(id = id).toModel())
                }
            }
        }
    }

    suspend fun recentSentAddresses(): List<String> = withContext(Dispatchers.IO) { smsDao.recentSentAddresses() }

    suspend fun loadLocalMessages(threadId: Long): List<SmsMessage> = withContext(Dispatchers.IO) {
        smsDao.messagesForThread(threadId).map { it.toModel() }
    }

    suspend fun searchLocalMessages(query: String): List<SmsMessage> = withContext(Dispatchers.IO) {
        smsDao.searchMessages(query).map { it.toModel() }
    }

    suspend fun searchHistory(threadIds: Set<Long>, query: String, before: Long, bounds: com.kheyr.sms.search.HistoryTimeBounds): HistoryPage =
        withContext(Dispatchers.IO) {
            searchHistoryPage(threadIds, query, before) { cursor, limit -> smsDao.historyBatch(cursor, limit, bounds.fromMillis, bounds.untilMillis) }
        }

    suspend fun loadFailedOutgoingMessages(): List<SmsMessage> = withContext(Dispatchers.IO) {
        smsDao.failedOutgoingMessages().map { it.toModel() }
    }

    suspend fun loadMessages(threadId: Long): List<SmsMessage> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE,
            Telephony.Sms.STATUS,
            Telephony.Sms.READ,
            SUBSCRIPTION_ID,
        )
        val cursor = try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                // Guarded like syncTelephonyMessages (B-22) and draft-free like the import (B-29).
                "${Telephony.Sms.THREAD_ID} = ? AND ${TelephonyDirectionMapper.IMPORTABLE_TYPE_SELECTION}",
                arrayOf(threadId.toString()),
                "date ASC",
            )
        } catch (_: SecurityException) {
            // READ_SMS can be withdrawn when the app is no longer the default SMS handler.
            return@withContext emptyList()
        }
        cursor?.use { cursor ->
            val id = cursor.getColumnIndexOrThrow(Telephony.Sms._ID)
            val thread = cursor.getColumnIndexOrThrow(Telephony.Sms.THREAD_ID)
            val address = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val body = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val date = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
            val type = cursor.getColumnIndexOrThrow(Telephony.Sms.TYPE)
            val status = cursor.getColumnIndexOrThrow(Telephony.Sms.STATUS)
            val read = cursor.getColumnIndexOrThrow(Telephony.Sms.READ)
            val subId = cursor.getColumnIndex(SUBSCRIPTION_ID)
            buildList {
                while (cursor.moveToNext()) {
                    val smsType = cursor.getInt(type)
                    add(
                        SmsMessage(
                            id = cursor.getLong(id),
                            threadId = cursor.getLong(thread),
                            address = cursor.getString(address).orEmpty(),
                            body = cursor.getString(body).orEmpty(),
                            timestamp = Instant.ofEpochMilli(cursor.getLong(date)),
                            direction = if (smsType == Telephony.Sms.MESSAGE_TYPE_INBOX) MessageDirection.Incoming else MessageDirection.Outgoing,
                            status = messageStatus(smsType, cursor.getInt(status)),
                            read = cursor.getInt(read) != 0,
                            simSlot = cursor.intOrNull(subId),
                        ),
                    )
                }
            }
        }.orEmpty()
    }

    suspend fun persistOutgoing(recipient: String, body: String, subscriptionId: Int?): Long = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, recipient)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
            put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_PENDING)
            subscriptionId?.let { put(SUBSCRIPTION_ID, it) }
        }
        context.contentResolver.insert(Telephony.Sms.CONTENT_URI, values)?.let(ContentUris::parseId)
            ?: error("Unable to persist outgoing SMS")
    }

    suspend fun markSending(telephonyId: Long, subscriptionId: Int? = null) = withContext(Dispatchers.IO) {
        com.kheyr.sms.telephony.SmsPartProgress.preparing(context, telephonyId)
        updateMessage(telephonyId, Telephony.Sms.MESSAGE_TYPE_OUTBOX, Telephony.Sms.STATUS_PENDING, subscriptionId)
        if (subscriptionId == null) smsDao.updateSendStatusByTelephonyId(telephonyId, MessageStatus.Sending)
        else smsDao.markSendingVia(telephonyId, subscriptionId)
        enqueueMessageChangeByTelephonyId(telephonyId)
    }

    fun markSent(telephonyId: Long) {
        updateMessage(telephonyId, Telephony.Sms.MESSAGE_TYPE_SENT, Telephony.Sms.STATUS_NONE)
        smsDao.updateSendStatusByTelephonyId(telephonyId, MessageStatus.Sent)
        enqueueMessageChangeByTelephonyId(telephonyId)
    }

    fun markDelivered(telephonyId: Long) {
        updateMessage(telephonyId, Telephony.Sms.MESSAGE_TYPE_SENT, Telephony.Sms.STATUS_COMPLETE)
        smsDao.updateSendStatusByTelephonyId(telephonyId, MessageStatus.Delivered)
        enqueueMessageChangeByTelephonyId(telephonyId)
    }

    fun markFailed(telephonyId: Long) {
        updateMessage(telephonyId, Telephony.Sms.MESSAGE_TYPE_FAILED, Telephony.Sms.STATUS_FAILED)
        smsDao.updateSendStatusByTelephonyId(telephonyId, MessageStatus.Failed)
        enqueueMessageChangeByTelephonyId(telephonyId)
    }

    fun notifyRefreshForTelephonyId(telephonyId: Long) {
        smsDao.messageByTelephonyId(telephonyId)?.threadId?.let { SmsRefreshEvents.notifyThreadChanged(it) }
    }

    private fun updateMessage(messageId: Long, type: Int, status: Int, subscriptionId: Int? = null) {
        val values = ContentValues().apply {
            put(Telephony.Sms.TYPE, type)
            put(Telephony.Sms.STATUS, status)
            subscriptionId?.let { put(Telephony.Sms.SUBSCRIPTION_ID, it) }
        }
        context.contentResolver.update(messageUri(messageId), values, null, null)
    }

    /**
     * Queues every locally stored message for upload, the initial backfill a freshly enabled sync
     * needs (B-03). Returns the number of messages queued; 0 when sync is off.
     */
    suspend fun enqueueInitialBackfill(): Int = withContext(Dispatchers.IO) {
        if (!syncEnabled()) return@withContext 0
        val messages = smsDao.allMessages().map { it.toModel() }
        syncQueueStore.enqueueInitialMessages(messages)
        messages.size
    }

    /**
     * A user who never opted into sync must not accumulate a queue (PRD 5.6), so every enqueue is
     * gated on the toggle, and a queue failure is logged rather than thrown: it must never take down
     * a send or a receive.
     */
    private fun enqueueForSync(block: (RoomSyncQueueStore) -> Unit) {
        if (!syncEnabled()) return
        runCatching { block(syncQueueStore) }
            .onFailure { Log.w(TAG, "Unable to enqueue sync event", it) }
    }

    private fun syncEnabled(): Boolean = runCatching { preferences.syncSettings().enabled }.getOrDefault(false)

    private fun enqueueMessageChange(message: SmsMessageEntity) {
        // insertMessage ignores conflicts and then returns -1; there is nothing to upload in that case.
        if (message.id <= 0) return
        enqueueForSync { store -> store.enqueueMessage(message.toModel()) }
    }

    private fun enqueueMessageChangeById(messageId: Long) {
        if (!syncEnabled()) return
        val message = runCatching { smsDao.messagesByIds(listOf(messageId)).firstOrNull() }.getOrNull() ?: return
        enqueueMessageChange(message)
    }

    private fun enqueueMessageChangeByTelephonyId(telephonyId: Long) {
        if (!syncEnabled()) return
        val message = runCatching { smsDao.messageByTelephonyId(telephonyId) }.getOrNull() ?: return
        enqueueMessageChange(message)
    }

    private fun enqueueDeletes(messages: List<SmsMessageEntity>) {
        if (messages.isEmpty()) return
        enqueueForSync { store -> store.enqueueDeletes(messages, Instant.now()) }
    }

    private fun messageStatus(type: Int, status: Int): MessageStatus = when (type) {
        Telephony.Sms.MESSAGE_TYPE_INBOX -> MessageStatus.Received
        Telephony.Sms.MESSAGE_TYPE_OUTBOX, Telephony.Sms.MESSAGE_TYPE_QUEUED -> MessageStatus.Sending
        Telephony.Sms.MESSAGE_TYPE_FAILED -> MessageStatus.Failed
        Telephony.Sms.MESSAGE_TYPE_SENT -> if (status == Telephony.Sms.STATUS_COMPLETE) MessageStatus.Delivered else MessageStatus.Sent
        else -> MessageStatus.Received
    }

    private fun messageUri(messageId: Long): Uri = ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, messageId)

    private fun android.database.Cursor.intOrNull(column: Int): Int? = if (column >= 0 && !isNull(column)) getInt(column) else null

    companion object {
        private const val SUBSCRIPTION_ID = "sub_id"
        private const val SYNC_INSERT_BATCH_SIZE = 500
        private const val RECENT_OUTGOING_REFRESH_LIMIT = 50
        private const val RECENT_OUTGOING_REFRESH_BATCH_SIZE = 25
        private const val SYNC_ID_GAP_WINDOW = 1000L
        private const val TAG = "SmsRepository"
        private const val DELETED_TELEPHONY_IDS_PREFS = "kheyr_deleted_telephony_ids"
        private const val KEY_DELETED_TELEPHONY_IDS = "telephony_ids"
        // Only ids the gap window (SYNC_ID_GAP_WINDOW) can still reach matter, so a bounded set of the
        // most recent deletions is enough and can never grow without limit.
        private const val MAX_DELETED_TELEPHONY_IDS = 2000

        /** Process-wide guard for the tombstone read-modify-write; SmsRepository is constructed per use. */
        private val TOMBSTONE_LOCK = Any()
        private val readStatusLock = Mutex()
    }
    private fun SmsMessageEntity.toModel() = SmsMessage(
        id = id,
        threadId = threadId,
        address = address,
        body = body,
        timestamp = timestamp,
        direction = direction,
        status = status,
        simSlot = simSlot,
        telephonyId = telephonyId,
        categoryId = categoryId,
        read = read,
    )

    private fun ThreadWithLatestMessage.toModel() = SmsThread(
        id = id,
        address = address,
        displayName = displayName,
        lastMessage = lastMessage,
        lastMessageAt = lastMessageAt,
        unreadCount = unreadCount,
        isPinned = isPinned,
        pinnedAt = pinnedAt,
        isMuted = isMuted,
        isSpam = isSpam,
        isArchived = isArchived,
        simSlot = simSlot,
        lastRelevantIncoming = lastRelevantIncoming,
    )
}
