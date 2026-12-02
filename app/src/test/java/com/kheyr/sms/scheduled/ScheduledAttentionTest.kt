package com.kheyr.sms.scheduled

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ScheduledAttentionTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val prefs = app.getSharedPreferences(UUID.randomUUID().toString(), Context.MODE_PRIVATE)
    private val item = ScheduledMessage(42L, "09000000000", 17, "private text 07654", 500L)
    private fun queue() = ScheduledOutbox(prefs) { ScheduledAttentionNotifier.queueChanged(app, it) }
    @Before fun reset() {
        ScheduledAttentionNotifier.queueChanged(app, emptyList())
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test fun oneGenericReviewOnlyNotificationForMultipleFailuresAndNoUndoSendAlerts() {
        val missingSim = item.copy(phase = SendPhase.NeedsAttention)
        val crashed = item.copy(id = "crash", phase = SendPhase.Unconfirmed)
        val undo = crashed.copy(id = "undo", undoSend = true)
        ScheduledAttentionNotifier.queueChanged(app, listOf(undo))
        assertTrue(manager.activeNotifications.isEmpty())
        ScheduledAttentionNotifier.queueChanged(app, listOf(undo, missingSim))
        ScheduledAttentionNotifier.queueChanged(app, listOf(missingSim, crashed, undo))
        val notification = manager.activeNotifications.single().notification
        assertEquals(Notification.VISIBILITY_SECRET, notification.visibility)
        assertTrue(notification.actions.isNullOrEmpty())
        val intent = shadowOf(notification.contentIntent).savedIntent
        assertEquals(ScheduledAttentionNotifier.OPEN, intent.action)
        assertNull(intent.extras)
        assertNull(intent.data)
        val text = notification.extras.toString()
        assertFalse(text.contains(item.recipient))
        assertFalse(text.contains(item.body))
        manager.cancelAll() // User dismissed it; resolving another entry cannot resurrect it.
        ScheduledAttentionNotifier.queueChanged(app, listOf(crashed))
        assertTrue(manager.activeNotifications.isEmpty())
        ScheduledAttentionNotifier.queueChanged(app, listOf(crashed.copy(id = "new")))
        assertEquals(1, manager.activeNotifications.size)
        ScheduledAttentionNotifier.queueChanged(app, emptyList())
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun deniedNotificationPermissionAndForegroundReviewStillLeaveIssuesInManager() {
        val q = queue()
        q.schedule(null, item, 0) {}
        val claim = q.claim(item.id, 1, 500, false)!!
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        q.finish(claim, SendPhase.NeedsAttention)
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals(SendPhase.NeedsAttention, q.messages.value.single().phase)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ScheduledAttentionNotifier.refresh(app)
        assertEquals(1, manager.activeNotifications.size)
        ScheduledAttentionNotifier.viewing(app, true)
        try {
            assertTrue(manager.activeNotifications.isEmpty())
            ScheduledAttentionNotifier.queueChanged(app, listOf(item.copy(id = "other", phase = SendPhase.Unconfirmed)))
        } finally { ScheduledAttentionNotifier.viewing(app, false) }
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun recoveryAndLateRadioAcknowledgementNeverRequeueUnknownOrFailedSms() {
        val q = queue()
        q.schedule(null, item, 0) {}
        q.claim(item.id, 1, 500, false)!!
        assertTrue(manager.activeNotifications.isEmpty())
        val restored = queue()
        restored.refreshAttention()
        assertEquals(SendPhase.Unconfirmed, restored.messages.value.single().phase)
        assertEquals(1, manager.activeNotifications.size)
        assertNull(restored.claim(item.id, 1, 501, true))
        restored.radioResult(item.id, 2, null) // stale/foreign revision
        assertEquals(1, manager.activeNotifications.size)
        restored.radioResult(item.id, 1, null)
        assertTrue(restored.messages.value.isEmpty())
        assertTrue(manager.activeNotifications.isEmpty())
        restored.schedule(null, item.copy(id = "next"), 0) {}
        restored.claim("next", 1, 500, false)
        restored.radioResult("next", 1, SendPhase.FailedInHistory)
        restored.radioResult("next", 1, null) // late sibling part cannot undo a real failure
        restored.radioResult("next", 1, SendPhase.Unconfirmed) // stale watchdog
        val failure = restored.messages.value.single()
        assertEquals(SendPhase.FailedInHistory, failure.phase)
        assertNull(restored.claim("next", 1, 600, true))
        assertFalse(restored.schedule(failure, failure.copy(at = 700), 600) {})
        assertTrue(restored.cancel(failure))
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun mutedChannelAndExpiredWatchdogKeepTheUnknownMessageAvailableUntilCarrierConfirms() {
        manager.createNotificationChannel(NotificationChannel("scheduled_sms_attention", "Schedules", NotificationManager.IMPORTANCE_NONE))
        val q = queue()
        q.schedule(null, item, 0) {}
        q.claim(item.id, 1, 500, false)
        q.radioResult(item.id, 1, SendPhase.Unconfirmed)
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals(SendPhase.Unconfirmed, q.messages.value.single().phase)
        assertNull(q.claim(item.id, 1, 50_000, false))
        q.radioResult(item.id, 1, null)
        assertTrue(q.messages.value.isEmpty())
    }
}
