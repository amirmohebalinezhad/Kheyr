package com.kheyr.sms.receiver

import android.annotation.SuppressLint
import android.Manifest
import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Telephony
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.kheyr.sms.CopyCodeActivity
import com.kheyr.sms.MainActivity
import com.kheyr.sms.R
import com.kheyr.sms.contacts.ContactRepository
import com.kheyr.sms.contacts.PhoneNumberNormalizer
import com.kheyr.sms.data.AppDatabase
import com.kheyr.sms.data.SmsRepository
import com.kheyr.sms.domain.SpamClassification
import com.kheyr.sms.domain.SpamRuleSet
import com.kheyr.sms.domain.SpamScore
import com.kheyr.sms.notifications.IncomingNotificationActions
import com.kheyr.sms.notifications.IncomingMessageChannel
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.settings.NotificationContentMode
import com.kheyr.sms.settings.NotificationPolicyResolver
import com.kheyr.sms.settings.ThreadNotificationSettings
import com.kheyr.sms.telephony.OwnNumberResolver
import com.kheyr.sms.telephony.ThreadIdResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.time.Instant

class PreferencesSpamRulesProvider(private val preferences: AppPreferences, private val defaults: SpamRuleSet) : SpamRulesProvider {
    override fun activeRuleSet(): SpamRuleSet {
        val cached = preferences.loadSpamRuleSet(defaults)
        // A bundled pack is a floor, not just a first-launch default: an install that previously
        // cached the old v1 seed must pick up the richer bundled v2 rules instead of staying on it.
        return if (cached.version >= defaults.version) cached else defaults
    }
}

class RoomIncomingSmsStore(
    private val context: Context,
    private val repository: SmsRepository,
    private val preferences: AppPreferences,
    private val markSpam: Boolean,
    private val ownNumberResolver: OwnNumberResolver,
) : SpamMessageStore, InboxMessageStore {
    override fun persistSpam(message: IncomingSms, score: SpamScore): SpamPersistOutcome {
        // Default true: if the own-number short circuit in persist() returns before classifying, the
        // message is one of our own and is suppressed anyway.
        var treatedAsSpam = true
        val stored = persist(message, score, spam = true) { treatedAsSpam = it }
        return SpamPersistOutcome(stored, treatedAsSpam)
    }

    override fun persistInbox(message: IncomingSms, score: SpamScore): StoredIncomingSms =
        persist(message, score, spam = false) {}

    private fun persist(
        message: IncomingSms,
        score: SpamScore,
        spam: Boolean,
        onSpamFlagged: (Boolean) -> Unit,
    ): StoredIncomingSms {
        if (!spam && ownNumberResolver.isOwnNumber(message.sender)) {
            runBlocking(Dispatchers.IO) {
                repository.recentOutgoingThreadId(message.sender, message.body)
            }?.let { threadId ->
                return StoredIncomingSms(
                    threadId,
                    message.sender,
                    message.body,
                    message.receivedAtMillis,
                    message.sentAtMillis,
                    message.simSlot,
                    message.subscriptionId,
                    messageCategories = score.categoryScores.keys,
                )
            }
        }
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, message.sender)
            put(Telephony.Sms.BODY, message.body)
            // DATE is the device receive time and DATE_SENT the SMSC timestamp, per the platform
            // convention; dating the row from the SMSC clock sorts delayed messages into the past.
            put(Telephony.Sms.DATE, message.receivedAtMillis)
            message.sentAtMillis?.let { put(Telephony.Sms.DATE_SENT, it) }
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            message.subscriptionId?.let { put("sub_id", it) }
        }
        // Tolerate providers that throw while inserting an alphanumeric sender ID: a failed provider
        // write must not stop us from persisting the message to the app's own store below.
        val uri = runCatching { context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values) }.getOrNull()
        val telephonyId = uri?.let(ContentUris::parseId)
        val threadId = telephonyId?.let(::threadIdForMessageRow)
            ?: ThreadIdResolver.getOrCreateThreadId(context, message.sender)

        val localId = repository.insertIncomingSms(
            threadId = threadId,
            address = message.sender,
            body = message.body,
            timestamp = Instant.ofEpochMilli(message.receivedAtMillis),
            telephonyId = telephonyId,
            read = false,
            // The simSlot column holds a subscription id everywhere else (the telephony importer fills
            // it from sub_id and every reader passes it to getSmsManagerForSubscriptionId), so writing
            // the physical slot index here would route replies out the wrong SIM.
            simSlot = message.subscriptionId,
            // The verdict is recorded per message: a commercial sender's thread mixes promotions
            // with delivery notices, so the thread-level metadata cannot stand in for it.
            categoryId = score.category,
            spamScore = score.total,
            receiptEvidence = score.evidence?.encode(),
        )
        // autoMarkSpam is a no-op once the user has restored the thread with "Not spam", so a later
        // spam-scoring message cannot hide a conversation the user explicitly corrected. It reports
        // back whether the thread really is spam now, so the caller can still notify when it is not.
        if (spam || markSpam) onSpamFlagged(repository.autoMarkSpam(threadId))
        val stored = StoredIncomingSms(
            threadId,
            message.sender,
            message.body,
            message.receivedAtMillis,
            message.sentAtMillis,
            message.simSlot,
            message.subscriptionId,
            messageCategories = score.categoryScores.keys,
            localMessageId = localId.takeIf { it > 0 },
        )
        val privateNotice = try {
            com.kheyr.sms.bale.BaleDeliveryWorker.receive(context, stored)
        } catch (_: Exception) {
            android.util.Log.w("BaleDelivery", "Unable to queue forwarding")
            false
        }
        return if (privateNotice) stored.copy(protectedForwarding = true) else stored
    }

    private fun threadIdForMessageRow(messageRowId: Long): Long? = context.contentResolver.query(
        ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, messageRowId),
        arrayOf(Telephony.Sms.THREAD_ID),
        null,
        null,
        null,
    )?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
}

class PolicyAwareIncomingSmsNotifier(
    private val context: Context,
    private val preferences: AppPreferences,
    private val dao: AppDatabase,
    private val contactRepository: ContactRepository,
) : IncomingSmsNotifier {
    private val resolver = NotificationPolicyResolver()

    // notify() is guarded by canPostNotifications(), which checks POST_NOTIFICATIONS on API 33+.
    @SuppressLint("MissingPermission")
    override fun show(message: StoredIncomingSms, senderIsContact: Boolean) {
        // The user is already reading this conversation; the message still lands in the open chat via
        // the persist + refresh-event path, so a heads-up notification would only be noise.
        if (ActiveConversation.isOpen(message.threadId)) return
        if (!canPostNotifications()) return
        val profile = runBlocking(Dispatchers.IO) { contactRepository.lookupProfile(message.sender) }
        val displayName = profile?.displayName?.takeIf { it.isNotBlank() } ?: message.sender
        val senderIsKnown = senderIsContact || profile != null
        val globalSettings = preferences.notificationSettings()
        val muted = dao.smsDao().isThreadMuted(message.threadId) == true || preferences.activeSnoozeUntil(message.threadId) != null
        val decision = resolver.resolve(
            com.kheyr.sms.settings.NotificationPolicyInput(
                sender = message.sender,
                displayName = displayName,
                preview = message.body,
                senderIsContact = senderIsKnown,
                senderBlocked = preferences.isBlockedSender(message.sender),
                spamClassification = SpamClassification.Normal,
                globalSettings = globalSettings,
                threadSettings = ThreadNotificationSettings(message.threadId, muted = muted),
                silencePromotions = preferences.silencesPromotions(message.sender),
                messageCategories = message.messageCategories,
                receivedLocalTime = Instant.ofEpochMilli(message.receivedAtMillis).atZone(java.time.ZoneId.systemDefault()).toLocalTime(),
            ),
        )
        if (decision is com.kheyr.sms.settings.NotificationPolicyDecision.Suppress) return
        decision as com.kheyr.sms.settings.NotificationPolicyDecision.Post
        IncomingMessageChannel.ensure(context)
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_THREAD_ID, message.threadId)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val notificationId = stableNotificationId(message.threadId)
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, IncomingMessageChannel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(when {
                message.protectedForwarding -> context.getString(R.string.forward_private_title)
                globalSettings.contentMode == NotificationContentMode.HideSenderAndPreview -> context.getString(R.string.hidden_sms_title)
                else -> decision.title
            })
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            // PRIORITY_HIGH drives heads-up (pop-up) display on pre-O; the HIGH-importance channel does it on O+.
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        val previewVisible = !message.protectedForwarding && globalSettings.contentMode == NotificationContentMode.ShowSenderAndPreview
        builder.setAllowSystemGeneratedContextualActions(previewVisible)
        (when {
            message.protectedForwarding -> context.getString(R.string.forward_private_body)
            globalSettings.contentMode == NotificationContentMode.HideSenderAndPreview -> context.getString(R.string.hidden_sms_body)
            else -> decision.body
        })?.let {
            builder.setContentText(it)
            // BigTextStyle expands to show the full message text instead of a single truncated line.
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(it))
        }
        if (decision.soundMode == com.kheyr.sms.settings.NotificationSoundMode.Silent) {
            builder.setSilent(true)
        } else if (decision.vibrate) {
            builder.setDefaults(NotificationCompat.DEFAULT_VIBRATE)
        }
        if (!message.protectedForwarding && globalSettings.contentMode != NotificationContentMode.HideSenderAndPreview) {
            profile?.photoUri?.let { loadNotificationIcon(it) }?.let(builder::setLargeIcon)
            addActions(builder, message, notificationId, previewVisible, globalSettings.hideOnLockScreen)
        }
        val notification = builder.build().apply {
            extras.putString(IncomingSmsNotifications.CONTENT_MODE, globalSettings.contentMode.name)
            extras.putBoolean(IncomingSmsNotifications.PROTECTED, message.protectedForwarding)
        }
        IncomingSmsNotifications.post(context, horizon(message), notification)
    }

    private fun addActions(
        builder: NotificationCompat.Builder,
        message: StoredIncomingSms,
        notificationId: Int,
        previewVisible: Boolean,
        hideOnLockScreen: Boolean,
    ) {
        // "Copy code" is the primary action for OTP messages, but only when previews are visible so a
        // hidden-content notification never leaks a verification code.
        val code = if (previewVisible) IncomingNotificationActions.copyableCode(message.body) else null
        if (code != null) {
            val copyIntent = Intent(context, CopyCodeActivity::class.java).setData(horizon(message).uri)
                .putExtra(CopyCodeActivity.EXTRA_CODE, code)
            val copyPending = PendingIntent.getActivity(
                context,
                notificationId * 4 + 1,
                copyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(NotificationCompat.Action.Builder(android.R.drawable.ic_menu_save,
                context.getString(R.string.notification_action_copy_code), copyPending).setAuthenticationRequired(true).build())
        }

        val savedSim = preferences.conversationSim(message.sender)
        if (PhoneNumberNormalizer.supportsSmsReply(message.sender) && (savedSim == null ||
                com.kheyr.sms.telephony.SimRepository(context).activeSims().any { it.subscriptionId == savedSim })) {
            val remoteInput = RemoteInput.Builder(NotificationActionReceiver.KEY_REPLY_TEXT)
                .setLabel(context.getString(R.string.notification_reply_hint))
                .build()
            val replyIntent = actionIntent(NotificationActionReceiver.ACTION_REPLY, message, notificationId)
            val replyPending = PendingIntent.getBroadcast(
                context,
                notificationId * 4 + 2,
                replyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            val replyAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_send,
                context.getString(R.string.notification_action_reply),
                replyPending,
            )
                .addRemoteInput(remoteInput)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .setAllowGeneratedReplies(previewVisible)
                .setAuthenticationRequired(hideOnLockScreen)
                .build()
            builder.addAction(replyAction)
        }

        val markReadIntent = actionIntent(NotificationActionReceiver.ACTION_MARK_READ, message, notificationId)
        val markReadPending = PendingIntent.getBroadcast(
            context,
            notificationId * 4 + 3,
            markReadIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        builder.addAction(NotificationCompat.Action.Builder(android.R.drawable.ic_menu_view,
            context.getString(R.string.notification_action_mark_read), markReadPending).setAuthenticationRequired(hideOnLockScreen).build())
    }

    private fun actionIntent(action: String, message: StoredIncomingSms, notificationId: Int): Intent =
        Intent(context, NotificationActionReceiver::class.java)
            .setAction(action)
            .setData(horizon(message).uri)
            .putExtra(NotificationActionReceiver.EXTRA_THREAD_ID, message.threadId)
            .putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            .putExtra(NotificationActionReceiver.EXTRA_RECIPIENT, message.sender)
            .apply { message.subscriptionId?.let { putExtra(NotificationActionReceiver.EXTRA_SUBSCRIPTION_ID, it) } }

    private fun horizon(message: StoredIncomingSms) = ReadHorizon(message.threadId, message.receivedAtMillis, message.localMessageId ?: 0L)

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun loadNotificationIcon(photoUri: Uri) = com.kheyr.sms.contacts.ContactPhotoThumbnail.decode(
        context, photoUri, (64 * context.resources.displayMetrics.density).toInt(),
    )

    private fun stableNotificationId(threadId: Long): Int = IncomingSmsNotifications.notificationId(threadId)

}

class AndroidContactLookup(private val context: Context) : SenderContactLookup {
    override fun isKnownContact(sender: String): Boolean {
        if (sender.isBlank()) return false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return false
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(sender))
        val found = context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { it.moveToFirst() } == true
        if (found) return true
        val normalized = PhoneNumberNormalizer.normalize(sender)
        if (normalized == sender) return false
        val normalizedUri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(normalized))
        return context.contentResolver.query(normalizedUri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { it.moveToFirst() } == true
    }
}
