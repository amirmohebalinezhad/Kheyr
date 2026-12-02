package com.kheyr.sms.bale

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kheyr.sms.receiver.StoredIncomingSms
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BaleDeliveryTest {
    private lateinit var store: BaleStore
    private val rule = BaleRule(condition = ForwardingCondition(sender = "MALIAT"), chatId = -12345)
    private val message = StoredIncomingSms(1,"MALIAT","کد رهگیری ۱۲۳۴۵",100,80,0,1,localMessageId = 12)
    private var calls = 0
    private val fake = BaleTransport { token, chat, notice ->
        assertEquals("fake", token)
        assertEquals(-12345L, chat)
        assertEquals("اطلاعیهٔ تراکنش\nشناسهٔ پیگیری: 12345", notice.text)
        calls++
        BaleReply(BaleStatus.Delivered)
    }
    @Before fun init() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("routing-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        store = BaleStore(prefs)
    }
    private fun enable() {
        store.edit { it.copy(enabled = true, token = "fake", rules = listOf(rule, rule.copy(id = "also-matches"))) }
    }
    private fun deliver(id: String, now: Long = 100L, body: String = message.body, api: BaleTransport = fake) =
        kotlinx.coroutines.runBlocking { deliverBaleEntry(id, store, now, { RouteSource(message.sender, body) }, api) }

    @Test fun optInAndDeduplicationAcrossRulesAndRepeatedSms() {
        assertTrue(store.enqueue(message).isEmpty())
        enable()
        assertTrue(store.enqueue(message.copy(body = "کد ورود: ۱۸۰۰")).isEmpty())
        val id = store.enqueue(message).single()
        assertEquals(id, store.enqueue(message).single())
        assertTrue(deliver(id))
        assertTrue(store.enqueue(message).isEmpty())
        assertTrue(deliver(id))
        assertEquals(1, calls)
        assertEquals(BaleStatus.Delivered, store.get(id)?.status)
    }

    @Test fun honorRateLimitAndAvoidReplayAfterAmbiguousAcceptance() {
        enable()
        val id = store.enqueue(message).single()
        assertFalse(deliver(id, api = BaleTransport { _, _, _ -> BaleReply(BaleStatus.RateLimited, 60, 429) }))
        assertFalse(deliver(id, now = 60_099))
        assertEquals(0, calls)
        assertTrue(deliver(id, now = 60_100))
        assertEquals(1, calls)
        val interrupted = store.enqueue(message.copy(sentAtMillis = 84)).single()
        assertNotNull(store.claim(interrupted, message.sender, message.body))
        assertTrue(deliver(interrupted))
        assertEquals(BaleStatus.Unknown, store.get(interrupted)?.status)
        assertEquals(1, calls)
    }

    @Test fun recheckCurrentMessageAndConfigurationAtDelivery() {
        enable()
        val sensitive = store.enqueue(message).single()
        assertTrue(deliver(sensitive, body = "your verification code is 789456"))
        assertEquals(BaleStatus.LocalOnly, store.get(sensitive)?.status)
        val removed = store.enqueue(message.copy(sentAtMillis = 81)).single()
        store.edit { it.copy(rules = emptyList()) }
        assertTrue(deliver(removed))
        assertEquals(0, calls)
    }

    @Test fun parseOnlyDefinitiveBaleResults() {
        assertEquals(BaleStatus.Delivered, BaleHttp.parse(200, """{"ok":true,"result":{"message_id":4}}""", null).status)
        assertEquals(BaleStatus.Unknown, BaleHttp.parse(200, "", null).status)
        assertEquals(95L, BaleHttp.parse(429, """{"parameters":{"retry_after":95}}""", 90).retrySeconds)
        assertEquals(BaleStatus.Rejected, BaleHttp.parse(403, """{"ok":false,"error_code":403}""", null).status)
        assertEquals(BaleStatus.Unknown, BaleHttp.parse(503, "", null).status)
    }

    @Test fun smsUsesSelectedSimAndSendsOneStructuredNoticeAcrossMatchingRules() = kotlinx.coroutines.runBlocking {
        val phone = "+989121234567"
        val smsRule = BaleRule(condition = ForwardingCondition("MALIAT", "کد"), chatId = 0, phone = phone, subscriptionId = 19)
        store.edit { it.copy(enabled = true, rules = listOf(smsRule, smsRule.copy(id = "same-destination"))) }
        val input = message.copy(body = "کد رهگیری ۱۲۳۴۵؛ توضیحات سند محرمانه")
        val id = store.enqueue(input).single()
        assertEquals(id, store.enqueue(input).single())
        val route: suspend (BaleDelivery, String, BaleRouting.Notice) -> BaleReply = { entry, sender, notice ->
            assertEquals(phone, entry.phone)
            assertEquals(19, entry.subscriptionId)
            assertEquals("MALIAT", sender)
            assertEquals("اطلاعیهٔ تراکنش\nشناسهٔ پیگیری: 12345", notice.text)
            calls++
            BaleReply(BaleStatus.SmsSubmitted)
        }
        val noBale = BaleTransport { _, _, _ -> error("Unconfigured Bale destination") }
        repeat(2) { assertTrue(deliverBaleEntry(id, store, 100, { RouteSource(input.sender, input.body) }, noBale, route)) }
        assertEquals(1, calls)
        assertEquals(BaleStatus.SmsSubmitted, store.get(id)?.status)
        assertTrue(store.enqueue(input.copy(body = BaleRouting.SMS_MARKER + input.body)).isEmpty())
    }

    @Test fun classificationChangeAndProtectedContentStayLocalForBothDestinations() = kotlinx.coroutines.runBlocking {
        val phoneRule = rule.copy(id = "phone", chatId = 0, phone = "+989121234567", subscriptionId = 2)
        store.edit { it.copy(enabled = true, token = "fake", rules = listOf(rule, phoneRule)) }
        val classified = message.copy(messageCategories = setOf("otp"))
        assertTrue(store.localNoticeOnly(classified))
        assertTrue(store.enqueue(classified).isEmpty())
        val code = message.copy(body = "کد ورود به سامانه مالیاتی شما ۷۶۵۴۳۲")
        assertTrue(store.localNoticeOnly(code))
        assertTrue(store.enqueue(code).isEmpty())
        val ids = store.enqueue(message)
        assertEquals(2, ids.size)
        ids.forEach { id ->
            assertTrue(deliverBaleEntry(id, store, 100, { RouteSource(message.sender, message.body, otpCategory = true) },
                BaleTransport { _, _, _ -> error("Protected Bale message") }, { _, _, _ -> error("Protected SMS") }))
            assertEquals(BaleStatus.LocalOnly, store.get(id)?.status)
        }
    }
}
