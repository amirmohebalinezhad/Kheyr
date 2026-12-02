package com.kheyr.sms.settings

import com.kheyr.sms.domain.SpamClassification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPolicyResolverTest {
    private val resolver = NotificationPolicyResolver()

    @Test fun quietHoursIncludeStartExcludeEndAndWrapAtMidnight() {
        val overnight = QuietHours(true, 22 * 60, 7 * 60)
        fun quiet(hours: QuietHours, at: String) = hours.contains(java.time.LocalTime.parse(at))
        assertEquals(false, quiet(overnight, "21:59"))
        assertEquals(true, quiet(overnight, "22:00"))
        assertEquals(true, quiet(overnight, "00:00"))
        assertEquals(true, quiet(overnight, "06:59"))
        assertEquals(false, quiet(overnight, "07:00"))
        assertEquals(false, quiet(overnight.copy(enabled = false), "00:01"))
        assertEquals(true, quiet(QuietHours(true, 100, 100), "12:00"))
        assertEquals(true, quiet(QuietHours(true, 600, 660), "10:00"))
        assertEquals(false, quiet(QuietHours(true, 600, 660), "11:00"))
    }

    @Test fun quietHoursPreserveSuppressionAndHiddenContent() {
        val silent = input(globalSettings = NotificationSettings(quietHours = QuietHours(true),
            contentMode = NotificationContentMode.HideSenderAndPreview)).copy(receivedLocalTime = java.time.LocalTime.MIDNIGHT)
        val posted = resolver.resolve(silent) as NotificationPolicyDecision.Post
        assertEquals(NotificationSoundMode.Silent, posted.soundMode)
        assertEquals(false, posted.vibrate)
        assertEquals("New message", posted.title)
        assertEquals("Open Kheyr to read it", posted.body)
        assertEquals(NotificationPolicyDecision.Suppress, resolver.resolve(silent.copy(senderBlocked = true)))
    }

    @Test fun spamAndBlockedSendersAreSuppressed() {
        assertEquals(NotificationPolicyDecision.Suppress, resolver.resolve(input(spamClassification = SpamClassification.Spam)))
        assertEquals(NotificationPolicyDecision.Suppress, resolver.resolve(input(senderBlocked = true)))
    }

    @Test fun unknownSenderNoneSuppressesBeforeSoundSelection() {
        val decision = resolver.resolve(input(
            senderIsContact = false,
            globalSettings = NotificationSettings(unknownSenderMode = UnknownSenderNotificationMode.None),
            threadSettings = ThreadNotificationSettings(threadId = 7, customRingtoneUri = "content://ringtone"),
        ))

        assertEquals(NotificationPolicyDecision.Suppress, decision)
    }

    @Test fun threadMuteAndUnknownSilentForceSilentWithoutVibration() {
        val muted = resolver.resolve(input(threadSettings = ThreadNotificationSettings(threadId = 7, muted = true)))
        val unknownSilent = resolver.resolve(input(
            senderIsContact = false,
            globalSettings = NotificationSettings(unknownSenderMode = UnknownSenderNotificationMode.Silent),
        ))

        assertTrue(muted is NotificationPolicyDecision.Post)
        assertEquals(NotificationSoundMode.Silent, (muted as NotificationPolicyDecision.Post).soundMode)
        assertEquals(false, muted.vibrate)
        assertTrue(unknownSilent is NotificationPolicyDecision.Post)
        assertEquals(NotificationSoundMode.Silent, (unknownSilent as NotificationPolicyDecision.Post).soundMode)
    }

    @Test fun threadRingtoneOverridesGlobalRingtone() {
        val decision = resolver.resolve(input(
            globalSettings = NotificationSettings(globalRingtoneUri = "content://global"),
            threadSettings = ThreadNotificationSettings(threadId = 7, customRingtoneUri = "content://thread"),
        )) as NotificationPolicyDecision.Post

        assertEquals(NotificationSoundMode.Custom("content://thread"), decision.soundMode)
    }

    @Test fun contentPrivacyModesHidePreviewOrSender() {
        val senderOnly = resolver.resolve(input(
            globalSettings = NotificationSettings(contentMode = NotificationContentMode.ShowSenderOnly),
        )) as NotificationPolicyDecision.Post
        val hidden = resolver.resolve(input(
            globalSettings = NotificationSettings(contentMode = NotificationContentMode.HideSenderAndPreview),
        )) as NotificationPolicyDecision.Post

        assertEquals("Mom", senderOnly.title)
        assertNull(senderOnly.body)
        assertEquals("New message", hidden.title)
        assertEquals("Open Kheyr to read it", hidden.body)
    }

    private fun input(
        senderIsContact: Boolean = true,
        senderBlocked: Boolean = false,
        spamClassification: SpamClassification = SpamClassification.Normal,
        globalSettings: NotificationSettings = NotificationSettings(),
        threadSettings: ThreadNotificationSettings? = null,
    ) = NotificationPolicyInput(
        sender = "+15551234567",
        displayName = "Mom",
        preview = "Dinner?",
        senderIsContact = senderIsContact,
        senderBlocked = senderBlocked,
        spamClassification = spamClassification,
        globalSettings = globalSettings,
        threadSettings = threadSettings,
    )
}
