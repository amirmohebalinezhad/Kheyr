package com.kheyr.sms.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.workDataOf
import kotlinx.coroutines.flow.first
import java.util.UUID
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.reliability.BackgroundSyncScheduler
import java.util.concurrent.TimeUnit

object KheyrWorkerScheduler {
    internal const val MANUAL = "kheyr_manual_backup"
    internal const val STARTED = "backup-start:"
    internal const val DEVICE = "backup-device:"
    private const val SYNC_WORK = "kheyr_sync"
    private const val SPAM_RULES_WORK = "kheyr_spam_rules"
    private const val SPAM_CLEANUP_WORK = "kheyr_spam_cleanup"

    fun scheduleAll(context: Context, syncEnabled: Boolean) {
        val workManager = WorkManager.getInstance(context)
        scheduleSync(context, syncEnabled)
        scheduleSpamRules(context)
        // Spam retention is a per-day setting, so a daily pass is enough; the worker itself is a no-op
        // while "auto-delete spam" is 0 ("never"), which keeps the schedule independent of the slider (B-18).
        val spamCleanupRequest = PeriodicWorkRequestBuilder<SpamCleanupWorker>(1, TimeUnit.DAYS).build()
        workManager.enqueueUniquePeriodicWork(SPAM_CLEANUP_WORK, ExistingPeriodicWorkPolicy.UPDATE, spamCleanupRequest)
    }

    fun scheduleSpamRules(context: Context) {
        val manager = WorkManager.getInstance(context)
        val mode = AppPreferences(context).spamDownloadPolicy
        val network = when (mode) {
            com.kheyr.sms.spam.SpamDownloadPolicy.Manual -> {
                manager.cancelUniqueWork(SPAM_RULES_WORK)
                return
            }
            com.kheyr.sms.spam.SpamDownloadPolicy.Unmetered -> NetworkType.UNMETERED
            com.kheyr.sms.spam.SpamDownloadPolicy.AnyConnection -> NetworkType.CONNECTED
        }
        val request = PeriodicWorkRequestBuilder<SpamRulesWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .build()
        manager.enqueueUniquePeriodicWork(SPAM_RULES_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun scheduleSync(context: Context, syncEnabled: Boolean) {
        val workManager = WorkManager.getInstance(context)
        if (!BackgroundSyncScheduler.shouldSchedule(syncEnabled)) {
            workManager.cancelUniqueWork(SYNC_WORK)
            workManager.cancelUniqueWork(MANUAL)
            return
        }
        val network = if (AppPreferences(context).backupUnmeteredOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = PeriodicWorkRequestBuilder<SyncWorker>(BackgroundSyncScheduler.PERIODIC_INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .build()
        workManager.enqueueUniquePeriodicWork(SYNC_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    internal fun requestBackup(context: Context): androidx.work.Operation? {
        val prefs = AppPreferences(context)
        val settings = prefs.syncSettings()
        val device = settings.deviceId ?: return null
        if (!settings.canUpload || prefs.authTokens().first.isNullOrBlank()) return null
        val request = manualRequest(device, prefs.backupUnmeteredOnly, System.currentTimeMillis())
        return WorkManager.getInstance(context).enqueueUniqueWork(MANUAL, ExistingWorkPolicy.KEEP, request)
    }

    private fun manualRequest(device: String, unmetered: Boolean, time: Long, id: UUID = UUID.randomUUID()): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<SyncWorker>().setId(id)
            .setInputData(workDataOf("manualDevice" to device)).addTag(STARTED + time).addTag(DEVICE + device)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (unmetered) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .build()

    internal fun newestManual(infos: List<WorkInfo>): WorkInfo? = infos.maxWithOrNull(
        compareBy<WorkInfo> { !it.state.isFinished }.thenBy { startedAt(it) },
    )

    private fun startedAt(info: WorkInfo) = info.tags.firstOrNull { it.startsWith(STARTED) }?.removePrefix(STARTED)?.toLongOrNull() ?: 0L

    internal suspend fun updateManualConstraints(context: Context) {
        val manager = WorkManager.getInstance(context)
        val info = newestManual(manager.getWorkInfosForUniqueWorkFlow(MANUAL).first())?.takeUnless { it.state.isFinished } ?: return
        val device = info.tags.firstOrNull { it.startsWith(DEVICE) }?.removePrefix(DEVICE) ?: return
        val prefs = AppPreferences(context)
        if (prefs.syncSettings().deviceId == device && prefs.syncSettings().enabled) {
            manager.updateWork(manualRequest(device, prefs.backupUnmeteredOnly, startedAt(info), info.id))
        }
    }
}
