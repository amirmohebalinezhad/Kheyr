package com.kheyr.sms.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

enum class DeviceInboxRefreshResult { Updated, PermissionRequired, Unavailable }

/** Automatic and manual callers share one reconciliation even if an individual screen stops waiting. */
internal class DeviceInboxRefresh(private val scope: CoroutineScope) {
    private var running: Deferred<DeviceInboxRefreshResult>? = null

    @Synchronized fun start(reconcile: suspend () -> DeviceInboxRefreshResult): Deferred<DeviceInboxRefreshResult> {
        return running?.takeIf { it.isActive } ?: scope.async { reconcile() }.also { running = it }
    }
}
