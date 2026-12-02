package com.kheyr.sms.bale

import com.kheyr.sms.util.PersianTextNormalizer
import com.kheyr.sms.widget.WidgetOtp
import java.util.UUID
import java.util.Locale

data class ForwardingCondition(val sender: String = "", val contains: String = "") {
    fun matches(address: String, body: String): Boolean {
        val exact = PersianTextNormalizer.normalize(sender.trim())
        val part = PersianTextNormalizer.normalize(contains.trim())
        if (exact.isBlank() && part.isBlank()) return false
        return (exact.isBlank() || senderKey(address) == senderKey(exact)) &&
            (part.isBlank() || PersianTextNormalizer.normalize(body).contains(part, ignoreCase = true))
    }

    private fun senderKey(input: String): String {
        val text = PersianTextNormalizer.normalize(input).trim()
        if (text.any { it.isLetter() }) return text.uppercase(Locale.ROOT)
        val number = text.filterNot { it.isWhitespace() || it in "()-" }
        return when {
            number.matches(Regex("""09[0-9]{9}""")) -> "+98" + number.drop(1)
            number.startsWith("00") -> "+" + number.drop(2)
            else -> number.ifBlank { text }
        }
    }
}

data class BaleRule(
    val id: String = UUID.randomUUID().toString(),
    val condition: ForwardingCondition,
    val chatId: Long,
    val enabled: Boolean = true,
    val phone: String? = null,
    val subscriptionId: Int? = null,
) {
    val targetKey: String get() = phone?.let { "sms:${normalizedForwardPhone(it)}" } ?: "bale:$chatId"
    fun matches(sender: String, body: String): Boolean {
        val validTarget = if (phone == null) chatId != 0L else normalizedForwardPhone(phone) != null &&
            !ForwardingCondition(sender = phone).matches(sender, body)
        return enabled && validTarget && condition.matches(sender, body)
    }
}

data class BaleConfig(
    val enabled: Boolean = false,
    val token: String = "",
    val rules: List<BaleRule> = emptyList(),
    val generation: String = UUID.randomUUID().toString(),
)

internal object BaleRouting {
    const val SMS_MARKER = "[Kheyr SMS] "
    class Notice private constructor(val text: String) {
        companion object {
            fun parse(body: String): Notice? = project(body)?.let(::Notice)
        }
    }

    private val secretCue = Regex(
        """(?i)\b(?:otp|pin|passcode|password|2fa|mfa|log[ -]?in|sign[ -]?in|verification|authentication|token|one[ -]?time)\b|(?:security|recovery|activation|access)\s+(?:code|key)|(?:do\s+not|don.t|never)\s+share\s+(?:this|your)\s+code|(?:your\s+code|کد\s+شما)\s*(?:is|[:=])|رمز|ورود|احراز\s*هویت|کد\s*(?:ت[أا]یید|احراز|فعال\s*سازی|امنیتی|بازیابی|یک\s*بار)|کلمه\s*عبور""",
    )
    private val reference = Regex("""(?i)(?:\b(?:tracking|reference)\s*(?:code|number|id|no\.?)?|\b(?:order|shipment|transaction|invoice|case|tax)\s+(?:number|id|no\.?)|(?:کد|شماره|شناسه)\s*(?:رهگیری|پیگیری)|(?:شماره|شناسه)\s*(?:مرسوله|سفارش|قبض|فاکتور|تراکنش|پرونده|ابلاغیه|مالیاتی))\s*[:=#：-]?\s*([0-9]{1,24})(?![\p{L}\p{N}])""")
    private val ambiguousNumber = Regex("""(?<![\p{L}\p{N}])[0-9]{4,8}(?![\p{L}\p{N}])""")
    private val dateOrYear = Regex("""(?<![0-9])(?:(?:13|14|19|20)[0-9]{2}[/.-](?:0?[1-9]|1[0-2])[/.-](?:0?[1-9]|[12][0-9]|3[01])|سال\s+(?:13|14)[0-9]{2})(?![0-9])""")
    private val money = Regex("""(?<![\p{L}\p{N}])[0-9]+(?:[,،٬][0-9]{3})*\s*(?:ریال|تومان|تومن)(?!\p{L})""")
    private val noticeCue = Regex("""(?i)سفارش|مرسوله|پرداخت|قبض|فاکتور|تراکنش|ابلاغ|مالیات|نوبت|رزرو|تحویل|\b(?:tracking|order|shipment|delivery|invoice|receipt|payment|appointment|reservation|tax notice)\b""")

    fun allowed(body: String): Boolean = Notice.parse(body) != null

    // Both transports accept only this fixed-format projection. Unparsed body text is always local.
    private fun project(body: String): String? {
        if (body.isBlank() || WidgetOtp.extract(body) != null) return null
        val normalized = PersianTextNormalizer.normalize(body)
        if (secretCue.containsMatchIn(normalized) || !(noticeCue.containsMatchIn(normalized) || reference.containsMatchIn(normalized))) return null
        val remaining = money.replace(dateOrYear.replace(reference.replace(normalized, " "), " "), " ")
        if (ambiguousNumber.containsMatchIn(remaining)) return null
        val persian = normalized.any { it in '\u0600'..'\u06ff' && it.isLetter() }
        val fields = mutableListOf(if (persian) "اطلاعیهٔ تراکنش" else "Transaction notice")
        reference.find(normalized)?.groupValues?.get(1)?.let {
            fields += if (persian) "شناسهٔ پیگیری: $it" else "Reference: $it"
        }
        dateOrYear.find(normalized)?.value?.filter { it.isDigit() || it in "/.-" }?.let {
            fields += if (persian) "تاریخ: $it" else "Date: $it"
        }
        money.find(normalized)?.value?.let { amount ->
            val digits = amount.filter(Char::isDigit)
            if (digits.length <= 18) {
                val currency = if (amount.endsWith("ریال")) "ریال" else "تومان"
                fields += "مبلغ: $digits $currency"
            }
        }
        return fields.joinToString("\n")
    }

    fun matching(config: BaleConfig, sender: String, body: String): List<BaleRule> {
        if (!config.enabled || body.trimStart().startsWith(SMS_MARKER.trimEnd(), ignoreCase = true)) return emptyList()
        return config.rules.filter { (it.phone != null || config.token.isNotBlank()) && it.matches(sender, body) }
    }
}

internal fun normalizedForwardPhone(value: String): String? {
    val number = PersianTextNormalizer.normalize(value).trim().filterNot { it.isWhitespace() || it in "()-" }
    if (!number.matches(Regex("""\+?[0-9]{7,15}"""))) return null
    return when {
        number.matches(Regex("""09[0-9]{9}""")) -> "+98" + number.drop(1)
        number.startsWith("00") -> "+" + number.drop(2)
        else -> number
    }
}
