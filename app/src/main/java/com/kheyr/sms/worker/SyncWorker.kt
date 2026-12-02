package com.kheyr.sms.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.kheyr.sms.api.KheyrApiService
import com.kheyr.sms.data.AppDatabase
import com.kheyr.sms.data.SmsRepository
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.spam.CheckSpamRules
import com.kheyr.sms.sync.RoomSyncQueueStore
import com.kheyr.sms.sync.SyncDownloader
import com.kheyr.sms.sync.SyncEncryptionKeyStore
import com.kheyr.sms.sync.SyncUploader
import com.kheyr.sms.sync.SyncApiClient
import com.kheyr.sms.sync.SyncUploadDto
import com.kheyr.sms.sync.crypto.SmsBodyEncryptor
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        BackupRuns.exclusive {
            try { runSync() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { retryOrFail() }
        }
    }

    private suspend fun runSync(): Result {
        val prefs = AppPreferences(applicationContext)
        val requestedDevice = inputData.getString("manualDevice")
        val manual = requestedDevice != null
        val initial = prefs.syncSettings()
        val device = initial.deviceId
        fun authorized(): Boolean {
            val current = prefs.syncSettings()
            return !isStopped && current.enabled && current.deviceId == device && !prefs.authTokens().first.isNullOrBlank()
        }
        fun networkAllowed(): Boolean = !prefs.backupUnmeteredOnly ||
            applicationContext.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered == false
        fun stopped() = if (manual) Result.failure() else Result.success()

        if (!authorized() || (manual && requestedDevice != device)) return stopped()
        if (!networkAllowed()) return Result.retry()
        val api = KheyrApiService.create(prefs)
        if (initial.canUpload && device != null) {
            if (!prefs.initialBackfillDone) {
                SmsRepository(applicationContext).enqueueInitialBackfill()
                if (!authorized()) return stopped()
                prefs.initialBackfillDone = true
            }
            val dao = AppDatabase.getInstance(applicationContext).syncQueueDao()
            val boundary = dao.lastPendingId()
            if (boundary != null) {
                val store = RoomSyncQueueStore(dao, boundary)
                val guardedApi = object : SyncApiClient {
                    override fun upload(payloads: List<SyncUploadDto>): Boolean =
                        authorized() && networkAllowed() && api.upload(payloads)
                }
                val encryptor = SmsBodyEncryptor(SyncEncryptionKeyStore(applicationContext).getOrCreateKey())
                val uploader = SyncUploader(prefs::syncSettings, store, guardedApi, encryptor)
                val result = BackupRuns.drain(manual, ::authorized, { dao.firstPendingId(boundary) }) {
                    uploader.uploadPending().also { outcome ->
                        if (outcome.uploaded > 0) prefs.recordUpload(device, Instant.now())
                    }
                }
                when (result) {
                    BackupResult.Stopped -> return stopped()
                    BackupResult.Retry -> return if (networkAllowed()) retryOrFail() else Result.retry()
                    BackupResult.Unreadable -> return if (manual) Result.failure() else Result.retry()
                    BackupResult.Complete -> Unit
                }
            }
        }
        if (!manual && authorized() && networkAllowed()) {
            val cursor = prefs.syncCursor()
            api.downloadSyncUpdates(cursor)?.let { response ->
                val result = SyncDownloader().parse(cursor, response.changes.length(), response.nextCursor, response.hasMore)
                if (authorized()) prefs.saveSyncCursor(result.nextCursor)
            }
        }
        return if (authorized()) Result.success() else stopped()
    }

    private fun retryOrFail(): Result = if (inputData.getString("manualDevice") != null && runAttemptCount >= 2) {
        Result.failure()
    } else Result.retry()
}

/**
 * Enforces the Spam-protection screen's "auto-delete spam after N days" slider, which was persisted
 * but never acted on (B-18). Scheduled daily; a no-op while the slider sits at 0 ("never").
 */
class SpamCleanupWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val preferences = AppPreferences(applicationContext)
        val retentionDays = preferences.spamAutoDeleteDays
        if (retentionDays <= 0) return Result.success()
        val deleted = try {
            SmsRepository(applicationContext).deleteSpamOlderThan(retentionDays) { preferences.spamAutoDeleteDays == retentionDays }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return Result.retry()
        }
        Log.i(TAG, "Auto-deleted $deleted spam message(s) older than $retentionDays day(s)")
        return Result.success()
    }

    private companion object {
        const val TAG = "SpamCleanupWorker"
    }
}

class SpamRulesWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val preferences = AppPreferences(applicationContext)
        val connectivity = applicationContext.getSystemService(android.net.ConnectivityManager::class.java)
        fun allowed() = !isStopped && preferences.spamDownloadPolicy.allowsBackground(connectivity?.isActiveNetworkMetered)
        CheckSpamRules(applicationContext).check {
            if (allowed()) KheyrApiService.create(preferences).fetchSpamRules()?.takeIf { allowed() } else null
        }
        return Result.success()
    }
}
