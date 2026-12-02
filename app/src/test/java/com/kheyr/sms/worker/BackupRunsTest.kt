package com.kheyr.sms.worker

import com.kheyr.sms.sync.SyncUploadOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class BackupRunsTest {
    @Test fun overlappingPeriodicAndManualWorkersDoNotResubmitBatches() = runBlocking {
        val queue = mutableListOf(1L, 2L, 3L)
        val uploads = mutableListOf<Long>()
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        fun run(all: Boolean) = BackupRuns.drain(all, { true }, queue::firstOrNull) {
            uploads += queue.removeAt(0)
            SyncUploadOutcome(1)
        }
        val periodic = async {
            BackupRuns.exclusive { started.complete(Unit); resume.await(); run(false) }
        }
        started.await()
        val manual = async { BackupRuns.exclusive { run(true) } }
        yield()
        assertTrue(uploads.isEmpty())
        resume.complete(Unit)
        assertEquals(BackupResult.Complete, periodic.await())
        assertEquals(BackupResult.Complete, manual.await())
        assertEquals(listOf(1L, 2L, 3L), uploads)
    }

    @Test fun stoppedAuthorizationOrRejectedUploadCannotBecomeSuccessAndQueueStaysPending() {
        assertEquals(BackupResult.Stopped, BackupRuns.drain(true, { false }, { 7L }) { error("must stay local") })
        assertEquals(BackupResult.Retry, BackupRuns.drain(true, { true }, { 7L }) { SyncUploadOutcome(0, rejected = true) })
        assertEquals(BackupResult.Unreadable, BackupRuns.drain(true, { true }, { 7L }) { SyncUploadOutcome(0) })
        assertEquals(BackupResult.Complete, BackupRuns.drain(true, { true }, { null }) { error("empty") })
        var active = true
        var calls = 0
        assertEquals(BackupResult.Stopped, BackupRuns.drain(true, { active }, { 7L }) {
            calls++; active = false; SyncUploadOutcome(1)
        })
        assertEquals(1, calls)
    }
}
