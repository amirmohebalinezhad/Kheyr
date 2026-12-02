package com.kheyr.sms.receiver

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import androidx.core.app.NotificationCompat
import com.kheyr.sms.R
import com.kheyr.sms.notifications.IncomingMessageChannel
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.settings.NotificationContentMode
import com.kheyr.sms.settings.NotificationSettings

/**
 * The conversation the user currently has on screen, if any.
 *
 * The receive pipeline runs on a background broadcast thread while the UI writes this from the main
 * thread, so the field is @Volatile: a plain field could leave the receiver reading a stale thread id
 * and posting a notification for the chat the user is already looking at.
 */
object ActiveConversation {
    @Volatile
    private var openThreadId: Long? = null

    fun setOpen(threadId: Long?) {
        openThreadId = threadId
    }

    fun isOpen(threadId: Long): Boolean = openThreadId == threadId
}

/** Shared derivation of a thread's notification id, so the UI can dismiss what the receiver posted. */
object IncomingSmsNotifications {
    internal const val CONTENT_MODE = "kheyr_content_mode"
    internal const val PROTECTED = "kheyr_protected_forward"
    private const val HORIZON = "kheyr_read_horizon"
    fun notificationId(threadId: Long): Int = (threadId xor (threadId ushr 32)).toInt()

    // Keep an immediately visible version while the system notification service processes notify().
    // After process death the same marker is read from the active system notification.
    private val posted = object : LinkedHashMap<Int, ReadHorizon>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ReadHorizon>?) = size > 256
    }

    @SuppressLint("MissingPermission") // The incoming notifier checks POST_NOTIFICATIONS before building the alert.
    @Synchronized internal fun post(context: Context, horizon: ReadHorizon, notification: Notification) {
        if (ActiveConversation.isOpen(horizon.threadId)) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val id = notificationId(horizon.threadId)
        val previous = posted[id] ?: active(manager, id)
        if (previous != null && previous.threadId == horizon.threadId &&
            (previous.at > horizon.at || previous.at == horizon.at && previous.lastId > horizon.lastId)) return
        notification.extras.putString(HORIZON, horizon.uri.toString())
        manager.notify(id, applyPrivacy(context, notification, AppPreferences(context).notificationSettings()))
        posted[id] = horizon
    }

    @SuppressLint("MissingPermission") // Only existing notifications from this channel are updated.
    @Synchronized internal fun updatePrivacy(context: Context, settings: NotificationSettings) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.activeNotifications.filter { it.notification.channelId == IncomingMessageChannel.id }.forEach { entry ->
            val horizon = entry.notification.extras.getString(HORIZON)?.let { ReadHorizon.from(Uri.parse(it)) }
            if (posted[entry.id]?.let { it != horizon } == true) return@forEach
            val updated = applyPrivacy(context, entry.notification.clone(), settings)
            updated.flags = updated.flags or Notification.FLAG_ONLY_ALERT_ONCE
            manager.notify(entry.tag, entry.id, updated)
        }
    }

    private fun applyPrivacy(context: Context, original: Notification, settings: NotificationSettings): Notification {
        val previous = original.extras.getString(CONTENT_MODE)?.let { value ->
            NotificationContentMode.entries.firstOrNull { it.name == value }
        } ?: NotificationContentMode.ShowSenderAndPreview
        val redact = !original.extras.getBoolean(PROTECTED) && (
            settings.contentMode == NotificationContentMode.HideSenderAndPreview && previous != settings.contentMode ||
                settings.contentMode == NotificationContentMode.ShowSenderOnly && previous == NotificationContentMode.ShowSenderAndPreview)
        // A newly tightened preview setting also applies to an existing alert. Build fresh to
        // discard all old expanded text, contact photos, smart replies, actions and public versions.
        val result = if (redact) {
            val hidden = settings.contentMode == NotificationContentMode.HideSenderAndPreview
            val redacted = NotificationCompat.Builder(context, IncomingMessageChannel.id)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentIntent(original.contentIntent)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(original.priority)
                .setGroup(original.group)
                .setGroupAlertBehavior(original.groupAlertBehavior)
                .setDefaults(original.defaults)
                .setAutoCancel(true)
                .setWhen(original.`when`)
                .setAllowSystemGeneratedContextualActions(false)
                .setContentTitle(if (hidden) context.getString(R.string.hidden_sms_title) else original.extras.getCharSequence(Notification.EXTRA_TITLE))
            if (hidden) redacted.setContentText(context.getString(R.string.hidden_sms_body))
            redacted.build().apply {
                extras.putString(CONTENT_MODE, settings.contentMode.name)
                extras.putString(HORIZON, original.extras.getString(HORIZON))
            }
        } else original
        // Keep the user's existing channel (including system-level blocks, sounds and importance).
        result.visibility = if (settings.hideOnLockScreen) Notification.VISIBILITY_SECRET else Notification.VISIBILITY_PRIVATE
        return result
    }

    @Synchronized internal fun cancelIfCurrent(context: Context, horizon: ReadHorizon) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val id = notificationId(horizon.threadId)
        if ((posted[id] ?: active(manager, id)) == horizon) {
            manager.cancel(id)
            posted.remove(id)
        }
    }

    @Synchronized fun dismissOpenedThread(context: Context, threadId: Long) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val id = notificationId(threadId)
        val current = posted[id] ?: active(manager, id)
        if (current != null && current.threadId != threadId) return
        manager.cancel(id)
        posted.remove(id)
    }

    private fun active(manager: NotificationManager, id: Int): ReadHorizon? {
        val value = manager.activeNotifications.firstOrNull { it.id == id && it.tag == null }
            ?.notification?.extras?.getString(HORIZON) ?: return null
        return ReadHorizon.from(Uri.parse(value))
    }
}

internal data class ReadHorizon(val threadId: Long, val at: Long, val lastId: Long) {
    val uri: Uri get() = Uri.Builder().scheme("kheyr-notification").authority("message")
        .appendPath(threadId.toString()).appendPath(at.toString()).appendPath(lastId.toString()).build()

    companion object {
        fun from(uri: Uri?): ReadHorizon? {
            if (uri?.scheme != "kheyr-notification" || uri.authority != "message") return null
            val parts = uri.pathSegments
            if (parts.size != 3) return null
            return ReadHorizon(parts[0].toLongOrNull() ?: return null, parts[1].toLongOrNull() ?: return null,
                parts[2].toLongOrNull() ?: return null)
        }
    }
}
