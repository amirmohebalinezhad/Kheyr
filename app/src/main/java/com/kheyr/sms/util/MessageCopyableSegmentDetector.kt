package com.kheyr.sms.util

enum class CopyableSegmentKind {
    Amount,
    Email,
    Phone,
    Iban,
    CardNumber,
}

data class CopyableSegment(
    val kind: CopyableSegmentKind,
    val raw: String,
    val normalized: String,
    val start: Int,
    val end: Int,
)

object MessageCopyableSegmentDetector {
    private val digit = """[0-9۰-۹٠-٩]"""
    private val emailPattern = Regex(
        """(?i)(?<![a-z0-9._%+@-])[a-z0-9_%+-]+(?:\.[a-z0-9_%+-]+)*@""" +
            """(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,63}(?![a-z0-9@-])""",
    )
    private val ibanPattern = Regex(
        """(?i)(?<![A-Z0-9])(?:IR(?:[\p{Zs}\t-]*$digit){24}(?![0-9A-Z۰-۹٠-٩])""" +
            """|(?!IR)[A-Z]{2}[\s\-]?$digit{2}(?:[\s\-]*[0-9A-Z۰-۹٠-٩]){11,28})""",
    )
    private val cardPattern = Regex("""(?:($digit{4}[\s\-_]?){3}$digit{4,7}|$digit{13,19})""")
    private val phonePattern = Regex("""(\+?$digit[\s\-().]*$digit(?:[\s\-().]*$digit){5,14})""")

    fun findAll(text: String): List<CopyableSegment> {
        val segments = mutableListOf<CopyableSegment>()
        if ('@' in text) {
            val links = MessageLinkDetector.findAll(text)
            emailPattern.findAll(text).forEach { match ->
                // An address in a URL's path, credentials or query is part of that link.
                if (links.none { it.start < match.range.first && it.end > match.range.first }) {
                    segments += segment(CopyableSegmentKind.Email, match.value, match.range.first, match.range.last + 1)
                }
            }
        }
        ibanPattern.findAll(text).forEach { match ->
            val raw = match.value
            if (isIban(raw) && !overlaps(segments, match.range)) {
                segments += segment(CopyableSegmentKind.Iban, raw, match.range.first, match.range.last + 1)
            }
        }
        val amounts = MessageAmountDetector.ranges(text).filterNot { overlaps(segments, it) }
        amounts.forEach { range ->
            segments += segment(CopyableSegmentKind.Amount, text.substring(range), range.first, range.last + 1)
        }
        // A phone or account on a neighboring line must not absorb part of an amount. Keep offsets
        // intact while giving the numeric patterns a boundary to stop at.
        val numberText = if (amounts.isEmpty()) text else text.toCharArray().apply {
            amounts.forEach { range -> fill('|', range.first, range.last + 1) }
        }.concatToString()
        cardPattern.findAll(numberText).forEach { match ->
            val raw = match.value
            if (isCardNumber(raw) && !overlaps(segments, match.range)) {
                segments += segment(CopyableSegmentKind.CardNumber, raw, match.range.first, match.range.last + 1)
            }
        }
        phonePattern.findAll(numberText).forEach { match ->
            val raw = match.value.trim()
            if (isPhoneNumber(raw) && !overlaps(segments, match.range)) {
                segments += segment(CopyableSegmentKind.Phone, raw, match.range.first, match.range.last + 1)
            }
        }
        return segments.sortedBy { it.start }
    }

    private fun segment(kind: CopyableSegmentKind, raw: String, start: Int, end: Int): CopyableSegment =
        CopyableSegment(
            kind = kind,
            raw = raw,
            normalized = normalizedForCopy(kind, raw),
            start = start,
            end = end,
        )

    private fun normalizedForCopy(kind: CopyableSegmentKind, raw: String): String = when (kind) {
        CopyableSegmentKind.Email, CopyableSegmentKind.Amount -> raw
        CopyableSegmentKind.Phone -> DigitNormalizer.toAsciiDigits(raw)
        CopyableSegmentKind.Iban -> {
            if (raw.startsWith("IR", ignoreCase = true)) {
                "IR" + DigitNormalizer.digitsOnly(raw)
            } else {
                DigitNormalizer.digitsOnly(raw).take(24)
            }
        }
        CopyableSegmentKind.CardNumber -> DigitNormalizer.digitsOnly(raw)
    }

    private fun overlaps(segments: List<CopyableSegment>, range: IntRange): Boolean =
        segments.any { range.first < it.end && range.last + 1 > it.start }

    private fun isIban(raw: String): Boolean {
        val compact = DigitNormalizer.toAsciiDigits(raw).filter { it.isLetterOrDigit() }.uppercase()
        if (compact.length !in 15..34) return false
        if (!compact.take(2).all { it.isLetter() }) return false
        if (!compact.substring(2, 4).all { it.isDigit() }) return false
        return compact.substring(4).all { it.isLetterOrDigit() }
    }

    private fun isCardNumber(raw: String): Boolean {
        val digits = DigitNormalizer.digitsOnly(raw)
        return digits.length in 13..19
    }

    private fun isPhoneNumber(raw: String): Boolean {
        val digits = DigitNormalizer.digitsOnly(raw)
        if (digits.length !in 7..15) return false
        val normalized = DigitNormalizer.toAsciiDigits(raw)
        if (normalized.startsWith("+") || normalized.startsWith("00") || normalized.startsWith("0")) return true
        if (digits.length in 13..19) return false
        return normalized.any { it.isWhitespace() || it == '-' || it == '.' || it == '(' || it == ')' }
    }
}
