package com.kheyr.sms.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DeviceInboxRefreshTest {
    @Test fun overlappingAutomaticAndManualRequestsShareOneImportAndLaterRequestsCanRetry() = runBlocking {
        val coordinator = DeviceInboxRefresh(this)
        val gate = CompletableDeferred<Unit>()
        var imports = 0
        val first = coordinator.start { imports++; gate.await(); DeviceInboxRefreshResult.Unavailable }
        val manual = coordinator.start { error("duplicate provider reconciliation") }
        assertSame(first, manual)
        gate.complete(Unit)
        assertEquals(DeviceInboxRefreshResult.Unavailable, manual.await())
        val second = coordinator.start { imports++; DeviceInboxRefreshResult.Updated }
        assertEquals(DeviceInboxRefreshResult.Updated, second.await())
        assertEquals(2, imports)
    }
}
