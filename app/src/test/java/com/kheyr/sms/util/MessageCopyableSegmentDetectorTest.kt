package com.kheyr.sms.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageCopyableSegmentDetectorTest {
    @Test fun labeledAmountsKeepTheirExactQuantityFormattingUnitAndSourceOrder() {
        val amounts = listOf("−۲٬۰۰۰٫۵۰ ریال", "١،٢٥٠ تومان", "iRr: 12,300", "005000 TOmAnS", "1\u202f250 ﷼", "۹.۱۲۳.۴۵۶ ريال")
        val body = amounts.joinToString("\n")
        val segments = MessageCopyableSegmentDetector.findAll(body)
        assertEquals(amounts, segments.map { it.raw })
        assertTrue(segments.all { it.kind == CopyableSegmentKind.Amount && it.normalized == body.substring(it.start, it.end) })
    }

    @Test fun leavesIdentifiersAloneAndDoesNotOfferPhoneActionsForCurrency() {
        val iban = "IR12 3456 7890 1234 5678 9012 34"
        val text = "شبا: $iban\nتلفن: ۰۹۱۲-۳۴۵-۶۷۸۹\nمبلغ: ۰۱۲۳۴۵۶۷۸۹ ریال\nکد ورود: 003211\nشناسه پیگیری: 456789"
        val matches = MessageCopyableSegmentDetector.findAll(text)
        assertEquals(listOf("۰۱۲۳۴۵۶۷۸۹ ریال"), matches.filter { it.kind == CopyableSegmentKind.Amount }.map { it.raw })
        assertEquals(listOf(iban), matches.filter { it.kind == CopyableSegmentKind.Iban }.map { it.raw })
        assertEquals(listOf("۰۹۱۲-۳۴۵-۶۷۸۹"), matches.filter { it.kind == CopyableSegmentKind.Phone }.map { it.raw })
        for (invalid in listOf("https://bank.example/rate/3000IRR", "reference: 10000 IRR", "کد: 12345 تومان",
            "1,23,45 تومان", "2000 تومانی", "IRR 12,34", "تریال 1234", "123 ریالتی",
            "کارت: 6037 9912 3456 7890 تومان", "IRR 6037 9912 3456 7890")) {
            assertTrue(invalid, MessageCopyableSegmentDetector.findAll(invalid).none { it.kind == CopyableSegmentKind.Amount })
        }
    }

    @Test
    fun keepsCompleteEmailAddressesAndOmitsPhoneMatchesInsideThem() {
        val text = "ایمیل: Help.Desk+09121231234@company.example، یا admin@sub.example.ir."
        val segments = MessageCopyableSegmentDetector.findAll(text)
        assertEquals(listOf("Help.Desk+09121231234@company.example", "admin@sub.example.ir"), segments.map { it.normalized })
        assertTrue(segments.all { it.kind == CopyableSegmentKind.Email && text.substring(it.start, it.end) == it.raw })
    }

    @Test
    fun emailInsideWebLinkDoesNotOfferASeparateComposeAction() {
        val text = "https://service.test/login?contact=help@example.test"
        assertTrue(MessageCopyableSegmentDetector.findAll(text).none { it.kind == CopyableSegmentKind.Email })
    }

    @Test
    fun findsPersianPhoneWithSeparators() {
        val segments = MessageCopyableSegmentDetector.findAll("تماس: ۰۹۱۲-۳۴۵-۶۷۸۹")
        assertEquals(1, segments.size)
        assertEquals(CopyableSegmentKind.Phone, segments.first().kind)
        assertEquals("0912-345-6789", segments.first().normalized)
    }

    @Test
    fun findsIbanWithSpaces() {
        val segments = MessageCopyableSegmentDetector.findAll("شبا: IR12 3456 7890 1234 5678 9012 34")
        assertEquals(1, segments.size)
        assertEquals(CopyableSegmentKind.Iban, segments.first().kind)
        assertEquals("IR123456789012345678901234", segments.first().normalized)
    }

    @Test
    fun preservesShebaPrefixAndNormalizesMixedDigitsWithoutConsumingTheFollowingWord() {
        val raw = "ir۱۲-٣٤٥٦ ۷۸۹۰ ۱۲۳۴ 5678 9012 34"
        val body = "شبا: $raw verified"
        val segment = MessageCopyableSegmentDetector.findAll(body).single()
        assertEquals(CopyableSegmentKind.Iban, segment.kind)
        assertEquals("IR123456789012345678901234", segment.normalized)
        assertEquals(raw, body.substring(segment.start, segment.end))
    }

    @Test
    fun doesNotOfferTruncatedOrOverlongShebaForCopy() {
        for (length in listOf(23, 25)) {
            val segments = MessageCopyableSegmentDetector.findAll("IR" + "0".repeat(length))
            assertTrue(segments.none { it.kind == CopyableSegmentKind.Iban })
        }
    }

    @Test
    fun findsCardNumberWithDashes() {
        val segments = MessageCopyableSegmentDetector.findAll("کارت: ۶۰۳۷-۹۹۱۲-۳۴۵۶-۷۸۹۰")
        assertEquals(1, segments.size)
        assertEquals(CopyableSegmentKind.CardNumber, segments.first().kind)
        assertEquals("6037991234567890", segments.first().normalized)
    }

    @Test
    fun findsCardNumberWithUnderscores() {
        val segments = MessageCopyableSegmentDetector.findAll("کارت: 6037_9912_3456_7890")
        assertEquals(1, segments.size)
        assertEquals(CopyableSegmentKind.CardNumber, segments.first().kind)
        assertEquals("6037991234567890", segments.first().normalized)
    }

    @Test
    fun findsMultipleDistinctNumbers() {
        val body = "تلفن 0912 345 6789 و شبا IR12 3456 7890 1234 5678 9012 34"
        val segments = MessageCopyableSegmentDetector.findAll(body)
        assertEquals(2, segments.size)
        assertTrue(segments.any { it.kind == CopyableSegmentKind.Phone })
        assertTrue(segments.any { it.kind == CopyableSegmentKind.Iban })
        assertEquals("IR123456789012345678901234", segments.single { it.kind == CopyableSegmentKind.Iban }.normalized)
    }
}
