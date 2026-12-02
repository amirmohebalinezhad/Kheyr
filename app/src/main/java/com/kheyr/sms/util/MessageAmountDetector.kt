package com.kheyr.sms.util

/** Identifies labeled monetary text for local display/copy without interpreting its value. */
internal object MessageAmountDetector {
    private const val digit = "[0-9۰-۹٠-٩]"
    private const val unit = "(?:ر[یي]ال|﷼|تومان|تومن|IRR|IRT|rials?|tomans?)"
    private const val gap = """[\p{Zs}\t]*"""
    private const val quantity = """[+−-]?(?:${digit}{1,3}(?:[,،٬.\p{Zs}]${digit}{3})+|$digit+)(?:[.٫]$digit+)?"""
    private val unitHint = Regex(unit, RegexOption.IGNORE_CASE)
    private val amount = Regex(
        """(?<![\p{L}\p{N}_@/.,،٬٫+−-])$quantity$gap$unit(?![\p{L}\p{N}_])""" +
            """|(?<![\p{L}\p{N}_@/])$unit$gap(?::$gap)?$quantity(?![\p{L}\p{N}_@/]|[.,،٬٫-]$digit)""",
        RegexOption.IGNORE_CASE,
    )
    private val identifierLabel = Regex(
        """(?:\b(?:otp|pin|phone|mobile|card|iban|ref(?:erence)?|tracking|code)|رمز(?:\s*پویا)?|کد(?:\s*(?:پیگیری|تأیید|تایید|ورود))?|پیگیری|تلفن|موبایل|کارت|شبا)\s*[:=#-]?\s*$""",
        RegexOption.IGNORE_CASE,
    )

    fun ranges(body: String): List<IntRange> {
        if (!unitHint.containsMatchIn(body)) return emptyList()
        val links = MessageLinkDetector.findAll(body)
        return amount.findAll(body).filter { candidate ->
            val start = candidate.range.first
            val before = body.substring((start - 48).coerceAtLeast(0), start)
            val after = body.substring(candidate.range.last + 1, (candidate.range.last + 49).coerceAtMost(body.length))
            val tailOfNumber = candidate.value.first().isDigit() && before.trimEnd(::horizontalSpace).lastOrNull()?.isDigit() == true
            val startOfNumber = candidate.value.last().isDigit() && after.trimStart(::horizontalSpace).firstOrNull()?.isDigit() == true
            !tailOfNumber && !startOfNumber && !identifierLabel.containsMatchIn(before) &&
                links.none { it.start <= candidate.range.last && it.end > start }
        }.map { it.range }.toList()
    }

    private fun horizontalSpace(char: Char) = char == '\t' || char.category == CharCategory.SPACE_SEPARATOR
}
