package com.kheyr.sms.bale

import org.junit.Assert.*
import org.junit.Test

class BaleRoutingTest {
    @Test fun exactSenderAndLiteralTextCanBeUsedSeparatelyOrTogether() {
        assertTrue(ForwardingCondition(sender = "MALIAT").matches("maliat", "notice"))
        assertTrue(ForwardingCondition(contains = "کد 123").matches("shop", "كد ۱۲٣"))
        val both = ForwardingCondition("MALIAT", "کد")
        assertTrue(both.matches("maliat", "کد رهگیری"))
        assertFalse(both.matches("shop", "کد رهگیری"))
        assertFalse(both.matches("MALIAT", "اعلان"))
        assertFalse(ForwardingCondition().matches("shop", "hello"))
        val phone = ForwardingCondition(sender = "۰۹۱۲۱۲۳۴۵۶۷")
        assertTrue(phone.matches("+98 912 123 4567", "hi"))
        assertTrue(phone.matches("00989121234567", "hi"))
        assertFalse(phone.matches("+1 912 123 4567", "hi"))
    }

    @Test fun referenceNumbersAreEligibleButSecretsAndUnexplainedCodesAreExcluded() {
        assertTrue(BaleRouting.allowed("کد رهگیری: ۱۲۳۴۵۶، تاریخ ۱۴۰۴/۰۲/۱۵ مبلغ ۵۰۰۰ تومان"))
        assertTrue(BaleRouting.allowed("tracking code: 12345"))
        assertTrue(BaleRouting.allowed("سال ۱۴۰۴، شناسه مالیاتی ۵۴۳۲۱"))
        listOf("123456", "رمز پویا ۱۲۳۴۵۶", "کد ورود شما ۱۲۳۴", "verification code: ABC-DEF",
            "کد رهگیری ۱۲۳۴۵؛ ۸۷۶۵۴", "tracking code: 12345 and verification code: 54321",
            "کد: ۱۲۳۴۵۶", "Login code: 123456", "OTP: 34 56 78").forEach {
            assertFalse(it, BaleRouting.allowed(it))
        }
    }

    @Test fun transactionsExportOnlyWhitelistedFieldsAndNeverAnyRawText() {
        val body = "یادداشت خصوصی: کد رهگیری ۱۲۳۴۵، تاریخ ۱۴۰۴/۰۲/۱۵ مبلغ ۵٬۰۰۰ ریال، https://example.com/private"
        assertEquals("اطلاعیهٔ تراکنش\nشناسهٔ پیگیری: 12345\nتاریخ: 1404/02/15\nمبلغ: 5000 ریال", BaleRouting.Notice.parse(body)?.text)
        assertEquals("Transaction notice", BaleRouting.Notice.parse("Order dispatched; ask for Mary")?.text)
        assertNull(BaleRouting.Notice.parse("Order dispatched; bearer token ABC-DEF"))
        assertEquals("Transaction notice\nReference: 12345", BaleRouting.Notice.parse("Tracking code: 12345, ask for Mary")?.text)
        assertNull(BaleRouting.Notice.parse("Some private message"))
        assertNull(BaleRouting.Notice.parse("Tracking code: 12345. Your login code is 789012"))
    }

    @Test fun phoneDestinationStopsEchoesAndIgnoresIncomingForwardedSummaries() {
        val destination = "۰۹۱۲۱۲۳۴۵۶۷"
        val phoneRule = BaleRule(condition = ForwardingCondition(contains = "order"), chatId = 0, phone = destination)
        val config = BaleConfig(enabled = true, rules = listOf(phoneRule))
        assertEquals("sms:+989121234567", phoneRule.targetKey)
        assertTrue(BaleRouting.matching(config, "00989121234567", "Order dispatched").isEmpty())
        assertTrue(BaleRouting.matching(config, "SHOP", " [Kheyr SMS] Order dispatched").isEmpty())
        assertEquals(listOf(phoneRule), BaleRouting.matching(config, "SHOP", "Order dispatched"))
    }
}
