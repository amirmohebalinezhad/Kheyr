package com.kheyr.sms.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetOtpTest {
    @Test fun requiresVerificationCuesOrDigitsOnly() {
        assertNull(WidgetOtp.extract("Your order code is 123456"))
        assertNull(WidgetOtp.extract("کد رهگیری ۱۲۳۴۵۶"))
        assertEquals("001234", WidgetOtp.extract("کد تأیید شما: ۰۰۱۲۳۴"))
        assertEquals("000001", WidgetOtp.extract("٠٠٠٠٠١"))
        assertEquals("042310", WidgetOtp.extract("Use 042310 to sign in"))
        assertEquals("521934", WidgetOtp.extract("OTP: 521934, expires in 2026"))
        assertNull(WidgetOtp.extract("OTP: 1234567890"))
    }
}
