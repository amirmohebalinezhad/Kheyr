package com.kheyr.sms.widget

import com.kheyr.sms.util.PersianTextNormalizer

internal data class WidgetOtp(val messageId: Long, val code: String) {
    companion object {
        private val digits = Regex("""[0-9]{4,8}""")
        private val token = Regex("""(?<![\p{L}\p{N}])([0-9]{4,8})(?![\p{L}\p{N}])""")
        private const val cue = """(?:\botp\b|\bone[ -]time (?:code|password|pin)\b|\b(?:verification|security|login|sign[ -]?in|authentication) (?:code|pin)\b|\bpin\b|رمز\s*(?:پویا|یک\s*بار\s*مصرف|ورود|تأیید|تایید)|کد\s*(?:ورود|تأیید|تایید|احراز هویت|فعال\s*سازی|یک\s*بار\s*مصرف))"""
        private val labeled = Regex("""(?i)$cue(?:\s+(?:شما|is|برنامه))?\s*[:=：-]?\s*([0-9]{4,8})(?![\p{L}\p{N}])""")
        private val contextual = Regex("""(?i)$cue|\b(?:log\s?in|sign[ -]?in)\b|ورود\s+با""")
        private val simpleLabel = Regex("""(?i)(?:your\s+)?(?:code|کد|رمز)(?:\s+(?:is|شما))?\s*[:=-]?\s*([0-9]{4,8})[.!]?""")

        fun extract(body: String): String? {
            val text = PersianTextNormalizer.normalize(body).trim()
            if (digits.matches(text)) return text
            simpleLabel.matchEntire(text)?.let { return it.groupValues[1] }
            labeled.find(text)?.let { return it.groupValues[1] }
            if (!contextual.containsMatchIn(text)) return null
            return token.findAll(text).singleOrNull()?.groupValues?.get(1)
        }
    }
}
