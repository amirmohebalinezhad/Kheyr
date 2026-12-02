package com.kheyr.sms.auth

import com.kheyr.sms.util.DigitNormalizer

data class OtpVerificationState(
    val code: String = "",
    val resendSecondsRemaining: Int = 0,
    val verified: Boolean = false,
    val error: String? = null,
) {
    val normalizedCode: String? get() = DigitNormalizer.toAsciiDigits(code.trim()).takeIf { value ->
        value.length in 4..9 && value.all { it in '0'..'9' }
    }
    val canSubmit: Boolean get() = normalizedCode != null && error == null
}
