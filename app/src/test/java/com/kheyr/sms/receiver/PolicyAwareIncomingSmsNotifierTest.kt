package com.kheyr.sms.receiver

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kheyr.sms.contacts.ContactRepository
import com.kheyr.sms.data.AppDatabase
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.settings.NotificationContentMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class PolicyAwareIncomingSmsNotifierTest {
    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var notifier: PolicyAwareIncomingSmsNotifier
    private lateinit var notificationManager: NotificationManager

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        notifier = PolicyAwareIncomingSmsNotifier(context, AppPreferences(context), database, ContactRepository(context))
        notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    @After fun tearDown() {
        // ActiveConversation is process-wide state; leaving it set would leak into other tests.
        ActiveConversation.setOpen(null)
        database.close()
    }

    @Test fun postsHeadsUpNotificationWithFullTextAndReplyMarkReadCopyActions() {
        notifier.show(storedSms(threadId = 1, body = "Your verification code is 123456"), senderIsContact = false)

        val notification = shadowOf(notificationManager).allNotifications.single()

        // Heads-up: high-importance channel + high priority + message category.
        val channel = notificationManager.getNotificationChannel("incoming_sms_messages")
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertTrue(notification.priority >= Notification.PRIORITY_HIGH)
        assertEquals(Notification.CATEGORY_MESSAGE, notification.category)

        // Full text shown when expanded.
        assertEquals("Your verification code is 123456", notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())

        // Tapping the notification deep-links into the originating thread.
        val contentIntent = shadowOf(notification.contentIntent).savedIntent
        assertEquals(1L, contentIntent.getLongExtra(com.kheyr.sms.MainActivity.EXTRA_THREAD_ID, -1L))

        // OTP message: Copy code (primary) + Reply + Mark as read.
        assertEquals(listOf("Copy code", "Reply", "Mark as read"), notification.actions.map { it.title.toString() })

        // Reply action carries an inline text box.
        val replyInputs = notification.actions[1].remoteInputs
        assertNotNull(replyInputs)
        assertEquals(NotificationActionReceiver.KEY_REPLY_TEXT, replyInputs!!.single().resultKey)
    }

    @Test fun plainMessageHasReplyAndMarkReadButNoCopyCode() {
        notifier.show(storedSms(threadId = 2, body = "Hey, are we still on for lunch?"), senderIsContact = false)

        val notification = shadowOf(notificationManager).allNotifications.single()
        assertEquals(listOf("Reply", "Mark as read"), notification.actions.map { it.title.toString() })
    }

    @Test fun actionsFromAnOlderNotificationKeepTheirBoundaryAndCannotDismissTheNewerAlert() {
        val old = storedSms(59, "first message").copy(localMessageId = 100L)
        val current = old.copy(body = "second message", localMessageId = 101L)
        notifier.show(old, false)
        val firstActions = shadowOf(notificationManager).allNotifications.single().actions
        notifier.show(current, false)
        val latest = shadowOf(notificationManager).allNotifications.single()
        val expectedFirst = ReadHorizon(old.threadId, old.receivedAtMillis, 100L)
        val expectedLatest = expectedFirst.copy(lastId = 101L)
        for (index in firstActions.indices) {
            val first = firstActions[index].actionIntent
            val last = latest.actions[index].actionIntent
            assertTrue(first != last)
            assertEquals(expectedFirst, ReadHorizon.from(shadowOf(first).savedIntent.data))
            assertEquals(expectedLatest, ReadHorizon.from(shadowOf(last).savedIntent.data))
        }
        IncomingSmsNotifications.cancelIfCurrent(context, expectedFirst)
        notifier.show(old, false) // An older background post also cannot replace the new text.
        assertEquals("second message", shadowOf(notificationManager).allNotifications.single()
            .extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        IncomingSmsNotifications.cancelIfCurrent(context, expectedLatest)
        assertTrue(shadowOf(notificationManager).allNotifications.isEmpty())
    }

    @Test fun protectedForwardingMatchOpensOriginalThreadWithGenericTextAndNoActions() {
        notifier.show(storedSms(18L, "Login code: 738491").copy(protectedForwarding = true), false)
        val notification = shadowOf(notificationManager).allNotifications.single()
        assertEquals(context.getString(com.kheyr.sms.R.string.forward_private_title),
            notification.extras.getCharSequence(Notification.EXTRA_TITLE))
        assertEquals(context.getString(com.kheyr.sms.R.string.forward_private_body),
            notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        assertTrue(notification.actions.isNullOrEmpty())
        val intent = shadowOf(notification.contentIntent).savedIntent
        assertEquals(18L, intent.getLongExtra(com.kheyr.sms.MainActivity.EXTRA_THREAD_ID, -1))
    }

    @Test fun noNotificationForTheConversationCurrentlyOnScreen() {
        ActiveConversation.setOpen(3L)

        notifier.show(storedSms(threadId = 3, body = "Reply while you are reading"), senderIsContact = false)

        assertTrue(shadowOf(notificationManager).allNotifications.isEmpty())
    }

    @Test fun lockedPrivacySetsSecretForOrdinaryAndProtectedAlertsWithoutReplacingTheChannel() {
        val prefs = AppPreferences(context)
        assertTrue(!prefs.notificationSettings().hideOnLockScreen)
        prefs.saveNotificationSettings(prefs.notificationSettings().copy(hideOnLockScreen = true))
        notifier.show(storedSms(65, "OTP 001213"), false)
        notifier.show(storedSms(66, "Protected 012345").copy(protectedForwarding = true), false)
        val alerts = shadowOf(notificationManager).allNotifications
        assertEquals(2, alerts.size)
        assertTrue(alerts.all { it.visibility == Notification.VISIBILITY_SECRET && it.channelId == "incoming_sms_messages" })
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            assertTrue(alerts.flatMap { it.actions.orEmpty().toList() }.all { it.isAuthenticationRequired })
        }
    }

    @Test fun changingPrivacyImmediatelyRedactsExistingAlertAndFutureAlertsCannotRevealSenderOrOtp() {
        val prefs = AppPreferences(context)
        notifier.show(storedSms(67, "Your code is 009913"), false)
        val settings = prefs.notificationSettings().copy(contentMode = NotificationContentMode.HideSenderAndPreview, hideOnLockScreen = true)
        prefs.saveNotificationSettings(settings)
        IncomingSmsNotifications.updatePrivacy(context, settings)
        notifier.show(storedSms(68, "Your code is 000117"), false)
        for (notification in shadowOf(notificationManager).allNotifications) {
            assertEquals(context.getString(com.kheyr.sms.R.string.hidden_sms_title), notification.extras.getCharSequence(Notification.EXTRA_TITLE))
            assertEquals(context.getString(com.kheyr.sms.R.string.hidden_sms_body), notification.extras.getCharSequence(Notification.EXTRA_TEXT))
            assertEquals(null, notification.getLargeIcon())
            assertTrue(notification.actions.isNullOrEmpty())
            assertEquals(Notification.VISIBILITY_SECRET, notification.visibility)
            assertNotNull(notification.contentIntent)
        }
        val unlockedSettings = settings.copy(hideOnLockScreen = false)
        prefs.saveNotificationSettings(unlockedSettings)
        IncomingSmsNotifications.updatePrivacy(context, unlockedSettings)
        assertTrue(shadowOf(notificationManager).allNotifications.all { it.visibility == Notification.VISIBILITY_PRIVATE })
    }

    @Test fun stillNotifiesForOtherThreadsWhileAConversationIsOpen() {
        ActiveConversation.setOpen(3L)

        notifier.show(storedSms(threadId = 4, body = "Different conversation"), senderIsContact = false)

        assertEquals(1, shadowOf(notificationManager).allNotifications.size)
    }

    private fun storedSms(threadId: Long, body: String) = StoredIncomingSms(
        threadId = threadId,
        sender = "+15551234567",
        body = body,
        receivedAtMillis = 1_700_000_000_000L,
        sentAtMillis = null,
        simSlot = null,
        subscriptionId = null,
    )
}
