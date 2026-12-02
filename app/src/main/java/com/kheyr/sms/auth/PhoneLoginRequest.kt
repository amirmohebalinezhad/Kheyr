package com.kheyr.sms.auth

import com.kheyr.sms.contacts.PhoneNumberNormalizer
import com.kheyr.sms.util.DigitNormalizer

data class PhoneLoginRequest(val rawNumber: String) {
    val normalized: String? get() {
        val ascii = DigitNormalizer.toAsciiDigits(rawNumber.trim())
        val international = if (ascii.startsWith("00")) "+" + ascii.drop(2).trimStart() else ascii
        val number = PhoneNumberNormalizer.dialableAddress(international) ?: return null
        return when {
            number.startsWith("+") && number[1] != '0' -> number
            number.startsWith("09") && number.length == 11 -> "+98" + number.drop(1)
            number.startsWith("989") && number.length == 12 -> "+$number"
            else -> null
        }
    }

    val isValid: Boolean get() = normalized != null
}
