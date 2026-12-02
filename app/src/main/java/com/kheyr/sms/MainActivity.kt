package com.kheyr.sms

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kheyr.sms.ui.KheyrAppShell

class MainActivity : ComponentActivity() {
    internal var onKeyboardNavigation: ((KeyboardNavigation) -> Boolean)? = null
    private var openThreadId by mutableStateOf<Long?>(null)
    private var reminderTarget by mutableStateOf<com.kheyr.sms.reminder.ReminderTarget?>(null)
    private var shortcutIdentity by mutableStateOf<String?>(null)
    private var openUnread by mutableStateOf(false)
    private var openScheduleReview by mutableStateOf(false)
    private var sendToRequest by mutableStateOf<SendToRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenPrivacy((application as KheyrApplication).preferences.screenPrivacy)
        enableEdgeToEdge()
        if (savedInstanceState?.getBoolean(THREAD_CONSUMED) != true) readThreadRequest(intent)
        if (savedInstanceState?.getBoolean(UNREAD_CONSUMED) != true) openUnread = intent?.action == com.kheyr.sms.widget.UnreadWidgetProvider.ACTION_OPEN
        if (savedInstanceState?.getBoolean(SCHEDULE_CONSUMED) != true) openScheduleReview = intent?.action == com.kheyr.sms.scheduled.ScheduledAttentionNotifier.OPEN
        if (savedInstanceState?.getBoolean(SHARE_CONSUMED) != true) sendToRequest = sendToRequestFrom(intent)
        setContent {
            KheyrAppShell(
                openThreadId = openThreadId,
                reminderTarget = reminderTarget,
                shortcutIdentity = shortcutIdentity,
                openUnread = openUnread,
                onUnreadConsumed = { openUnread = false },
                openScheduleReview = openScheduleReview,
                onScheduleReviewDismissed = { openScheduleReview = false },
                onThreadConsumed = { openThreadId = null; reminderTarget = null },
                sendTo = sendToRequest,
                onSendToConsumed = { sendToRequest = null },
                onScreenPrivacyChange = ::setScreenPrivacy,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readThreadRequest(intent)
        openUnread = intent.action == com.kheyr.sms.widget.UnreadWidgetProvider.ACTION_OPEN
        openScheduleReview = intent.action == com.kheyr.sms.scheduled.ScheduledAttentionNotifier.OPEN
        if (!openUnread) sendToRequest = sendToRequestFrom(intent)
    }

    override fun onResume() {
        super.onResume()
        com.kheyr.sms.scheduled.ScheduledAttentionNotifier.refresh(this)
    }

    override fun onKeyShortcut(keyCode: Int, event: android.view.KeyEvent): Boolean {
        val command = KeyboardNavigation.from(event)
        if (command != null && window.decorView.hasWindowFocus() && onKeyboardNavigation?.invoke(command) == true) return true
        return super.onKeyShortcut(keyCode, event)
    }

    override fun onProvideKeyboardShortcuts(groups: MutableList<android.view.KeyboardShortcutGroup>, menu: android.view.Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(groups, menu, deviceId)
        val entries = KeyboardNavigation.entries.map {
            android.view.KeyboardShortcutInfo(getString(it.label), it.keyCode, android.view.KeyEvent.META_CTRL_ON)
        }
        groups.add(android.view.KeyboardShortcutGroup(getString(R.string.app_name), entries))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(SHARE_CONSUMED, sendToRequest == null)
        outState.putBoolean(THREAD_CONSUMED, openThreadId == null)
        outState.putBoolean(UNREAD_CONSUMED, !openUnread)
        outState.putBoolean(SCHEDULE_CONSUMED, !openScheduleReview)
    }

    private fun setScreenPrivacy(enabled: Boolean) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        window.setFlags(if (enabled) flag else 0, flag)
    }

    private fun readThreadRequest(intent: Intent?) {
        reminderTarget = com.kheyr.sms.reminder.MessageReminders.openTarget(intent)
        shortcutIdentity = intent?.takeIf { it.action == ConversationShortcut.ACTION_OPEN }
            ?.getStringExtra(ConversationShortcut.EXTRA_IDENTITY)?.takeIf { it.isNotBlank() }
        openThreadId = reminderTarget?.threadId ?: intent?.takeIf { it.action == null || shortcutIdentity != null }
            ?.getLongExtra(EXTRA_THREAD_ID, -1L)?.takeIf { it >= 0 }
    }

    companion object {
        const val EXTRA_THREAD_ID = "open_thread_id"
        private const val SHARE_CONSUMED = "share_consumed"
        private const val THREAD_CONSUMED = "thread_consumed"
        private const val UNREAD_CONSUMED = "unread_consumed"
        private const val SCHEDULE_CONSUMED = "schedule_review_consumed"
    }
}
