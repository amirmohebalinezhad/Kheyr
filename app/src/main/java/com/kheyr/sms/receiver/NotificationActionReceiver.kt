package com.kheyr.sms.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.app.KeyguardManager
import android.util.Log
import androidx.core.app.RemoteInput
import com.kheyr.sms.data.SmsRefreshEvents
import com.kheyr.sms.contacts.PhoneNumberNormalizer
import com.kheyr.sms.data.SmsRepository
import com.kheyr.sms.notifications.IncomingNotificationActions
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.settings.NotificationContentMode
import com.kheyr.sms.telephony.SmsSendRequest
import com.kheyr.sms.telephony.SmsSender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/** Handles the inline "Reply" and "Mark as read" actions on incoming-SMS notifications. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val threadId = intent.getLongExtra(EXTRA_THREAD_ID, -1L).takeIf { it >= 0 } ?: return
        val horizon = ReadHorizon.from(intent.data)?.takeIf { it.threadId == threadId }
        val recipient = intent.getStringExtra(EXTRA_RECIPIENT).orEmpty()
        val subscriptionId = intent.getIntExtra(EXTRA_SUBSCRIPTION_ID, -1).takeIf { it >= 0 }
        val appContext = context.applicationContext
        val reply = IncomingNotificationActions.sanitizeReply(
            RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY_TEXT),
        )
        if (action != ACTION_MARK_READ && action != ACTION_REPLY) return
        val preferences = AppPreferences(appContext)
        val privacy = preferences.notificationSettings()
        if (privacy.hideOnLockScreen && context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false) return
        if (action == ACTION_REPLY && privacy.contentMode == NotificationContentMode.HideSenderAndPreview) return
        if (action == ACTION_REPLY && (reply == null || !PhoneNumberNormalizer.supportsSmsReply(recipient))) return

        val pendingResult = goAsync()
        Thread {
            try {
                val repository = SmsRepository(appContext)
                runBlocking(Dispatchers.IO) {
                    if (action == ACTION_REPLY && reply != null) {
                        val remembered = preferences.conversationSim(recipient)
                        val route = remembered ?: subscriptionId
                        val messageId = repository.persistOutgoing(recipient, reply, route)
                        try {
                            if (remembered != null && com.kheyr.sms.telephony.SimRepository(appContext).activeSims().none { it.subscriptionId == remembered }) {
                                // The notification predates a SIM change. Preserve the typed reply for explicit retry in the chat.
                                repository.markFailed(messageId)
                                repository.syncTelephonyMessagesByIds(listOf(messageId))
                                return@runBlocking
                            }
                            repository.markSending(messageId)
                            repository.syncTelephonyMessagesByIds(listOf(messageId))
                            SmsSender(appContext).send(SmsSendRequest(recipient, reply, route, messageId))
                        } catch (failure: Exception) {
                            // No status callback follows a synchronous send failure. Keep the
                            // incoming notification and make the failed reply available to retry.
                            try {
                                repository.markFailed(messageId)
                                repository.syncTelephonyMessagesByIds(listOf(messageId))
                            } catch (recoveryFailure: Exception) {
                                failure.addSuppressed(recoveryFailure)
                            }
                            throw failure
                        }
                    }
                    // Legacy actions cannot identify the message the user actually saw. A reply
                    // still sends, but it must not clear newer messages or their notification.
                    if (horizon != null) {
                        repository.markReadThrough(threadId, horizon.at, horizon.lastId)
                        IncomingSmsNotifications.cancelIfCurrent(appContext, horizon)
                    }
                }
            } catch (t: Throwable) {
                // Sending/recording requires being the default SMS app; if the user has since changed
                // it, the provider write throws. Log instead of crashing the process from a background
                // broadcast thread.
                Log.e("NotificationAction", "Failed to handle notification action", t)
            } finally {
                SmsRefreshEvents.notifyThreadChanged(threadId)
                pendingResult.finish()
            }
        }.start()
    }

    companion object {
        const val ACTION_MARK_READ = "com.kheyr.sms.action.NOTIF_MARK_READ"
        const val ACTION_REPLY = "com.kheyr.sms.action.NOTIF_REPLY"
        const val EXTRA_THREAD_ID = "thread_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
        const val EXTRA_RECIPIENT = "recipient"
        const val EXTRA_SUBSCRIPTION_ID = "subscription_id"
        const val KEY_REPLY_TEXT = "reply_text"
    }
}
