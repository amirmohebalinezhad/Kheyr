package com.kheyr.sms.contacts

import com.kheyr.sms.util.DigitNormalizer

object PhoneNumberNormalizer {
    private val dialablePattern = Regex("""\+?(?:[0-9]|\([0-9]+\))(?:[\p{Zs}.-]?(?:[0-9]|\([0-9]+\)))*""")

    // Carrier short codes and bulk messaging lines can be shorter or longer than a local mobile number.
    fun supportsSmsReply(address: String): Boolean = dialablePattern.matches(DigitNormalizer.toAsciiDigits(address.trim()))

    fun dialableAddress(input: String, minDigits: Int = 7): String? {
        val ascii = DigitNormalizer.toAsciiDigits(input.trim())
        val digits = ascii.filter(Char::isDigit)
        if (digits.length !in minDigits..15 || !dialablePattern.matches(ascii)) return null
        return if (ascii.startsWith('+')) "+$digits" else digits
    }

    /**
     * Alphanumeric sender IDs (e.g. "VERIFY", "Chase", "ICICIB") are used by banks/OTP services and
     * are not phone numbers. Digit-stripping them collapses every one to "" and makes unrelated
     * senders collide, so they are treated as opaque identifiers instead.
     */
    fun isAlphanumericSender(address: String): Boolean = address.any { it.isLetter() }

    fun normalize(phone: String): String {
        if (isAlphanumericSender(phone)) return phone.trim()
        return DigitNormalizer.toAsciiDigits(phone).filter { it.isDigit() || it == '+' }
    }

    fun matchKey(phone: String): String {
        if (isAlphanumericSender(phone)) return phone.trim().uppercase()
        val normalized = normalize(phone)
        return if (normalized.length >= 10) normalized.takeLast(10) else normalized
    }

    fun matches(first: String, second: String): Boolean {
        if (isAlphanumericSender(first) || isAlphanumericSender(second)) {
            // An alphanumeric sender ID only ever matches an identical (case-insensitive) sender ID;
            // it must never match a phone number or another, different sender ID.
            return isAlphanumericSender(first) && isAlphanumericSender(second) &&
                first.trim().equals(second.trim(), ignoreCase = true)
        }
        val a = normalize(first)
        val b = normalize(second)
        // Two blank/undialable addresses are not "the same sender" — never collapse them together.
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        if (a.length >= 10 && b.length >= 10 && a.takeLast(10) == b.takeLast(10)) return true
        return false
    }
}
