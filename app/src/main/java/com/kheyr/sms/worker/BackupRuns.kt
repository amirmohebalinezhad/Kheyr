package com.kheyr.sms.worker

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.kheyr.sms.sync.SyncUploadOutcome

internal enum class BackupResult { Complete, Retry, Stopped, Unreadable }

internal object BackupRuns {
    private val lock = Mutex()
    suspend fun <T> exclusive(block: suspend () -> T): T = lock.withLock { block() }

    fun drain(all: Boolean, eligible: () -> Boolean, head: () -> Long?, upload: () -> SyncUploadOutcome): BackupResult {
        while (eligible()) {
            val before = head() ?: return BackupResult.Complete
            val result = upload()
            if (!eligible()) return BackupResult.Stopped
            if (result.rejected) return BackupResult.Retry
            if (head() == before) return BackupResult.Unreadable
            if (!all) return BackupResult.Complete
        }
        return BackupResult.Stopped
    }
}
