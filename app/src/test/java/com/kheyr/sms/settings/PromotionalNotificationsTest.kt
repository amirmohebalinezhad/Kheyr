package com.kheyr.sms.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kheyr.sms.domain.SpamScorer
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.spam.BundledSpamRuleSet
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PromotionalNotificationsTest {
    @Test
    fun oneStoreCanSilenceOffersAndStillAnnounceOrdersAndCodes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scorer = SpamScorer(BundledSpamRuleSet.load(context))
        AppPreferences(context).setSilencePromotions("Shop", true)
        val prefs = AppPreferences(context)
        fun decision(sender: String, body: String): NotificationPolicyDecision.Post {
            val score = scorer.score(sender, body, senderIsContact = true)
            return NotificationPolicyResolver().resolve(NotificationPolicyInput(
                sender = sender, displayName = sender, preview = body, senderIsContact = true,
                silencePromotions = prefs.silencesPromotions(sender),
                messageCategories = score.categoryScores.keys,
            )) as NotificationPolicyDecision.Post
        }
        val promo = decision("SHOP", "تخفیف امروز")
        assertEquals(NotificationSoundMode.Silent, promo.soundMode)
        assertEquals(false, promo.vibrate)
        assertEquals(NotificationSoundMode.Default, decision("Shop", "سفارش شما ارسال شد؛ تخفیف بعدی").soundMode)
        assertEquals(NotificationSoundMode.Default, decision("Shop", "کد تایید: 123456 تخفیف").soundMode)
        assertEquals(NotificationSoundMode.Default, decision("Shop", "سلام").soundMode)
        assertEquals(NotificationSoundMode.Default, decision("Other", "تخفیف امروز").soundMode)
        prefs.setSilencePromotions("shop", false)
        assertEquals(NotificationSoundMode.Default, decision("Shop", "تخفیف امروز").soundMode)
    }
}
