package com.kheyr.sms

import com.kheyr.sms.auth.OtpVerificationState
import com.kheyr.sms.auth.PhoneLoginRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class AccountSignInInputTest {
    @Test fun localizedIranianAndExplicitInternationalNumbersProduceCanonicalDestinations() {
        assertEquals("+989120000000", PhoneLoginRequest("۰۹۱۲ ۰۰۰ ۰۰۰۰").normalized)
        assertEquals("+989120000000", PhoneLoginRequest("٠٠٩٨ ٩١٢ ٠٠٠ ٠٠٠٠").normalized)
        assertEquals("+989120000000", PhoneLoginRequest("989120000000").normalized)
        assertEquals("+442071234567", PhoneLoginRequest("+44 (20) 7123-4567").normalized)
        listOf("099", "+00 1234567", "0912-abc-000", "06 1234 5678", "++980000000").forEach {
            assertNull(PhoneLoginRequest(it).normalized)
        }
    }

    @Test fun typedCodeKeepsLeadingZeroesAndRequiresDecimalDigits() {
        assertEquals("001234", OtpVerificationState(" ۰۰١٢۳۴ ").normalizedCode)
        listOf("000", "12a456", "123 456", "##1234", "1234567890").forEach {
            assertFalse(OtpVerificationState(it).canSubmit)
        }
    }
}
