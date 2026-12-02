package com.kheyr.sms.contacts

import com.kheyr.sms.util.PersianTextNormalizer
import java.text.Normalizer
import java.util.Locale

/** Search keys are used only for matching. A result always keeps the original name and address. */
internal class ContactSearchQuery(input: String) {
    val text = input.trim()
    private val addressKey = if (PhoneNumberNormalizer.isAlphanumericSender(text)) "" else PhoneNumberNormalizer.normalize(text)
    private val nameKey = foldedName(text)
    private val words = nameKey.split(' ').filter(String::isNotEmpty)
    private val joinedPersianName = nameKey.takeIf { key -> key.any { it in '\u0600'..'\u06ff' } }?.replace(" ", "")

    fun matches(displayName: String, address: String): Boolean {
        if (text.isEmpty()) return true
        if (address.contains(text, ignoreCase = true)) return true
        if (addressKey.isNotEmpty() && (PhoneNumberNormalizer.normalize(address).contains(addressKey, ignoreCase = true) ||
                PhoneNumberNormalizer.matches(address, text))) return true
        if (words.isEmpty()) return false
        val name = foldedName(displayName)
        if (name.contains(nameKey)) return true
        // Persian compound names can be written joined, with a half-space, or as separate words.
        if (joinedPersianName != null && name.replace(" ", "").contains(joinedPersianName)) return true
        return words.size > 1 && words.all { word -> name.contains(word) }
    }

    private fun foldedName(value: String): String {
        val letters = PersianTextNormalizer.normalize(Normalizer.normalize(value, Normalizer.Form.NFC).replace('\u200C', ' '))
        return buildString(letters.length) {
            for (letter in letters) {
                when {
                    letter == '\u0640' -> Unit // Tatweel is visual elongation.
                    letter in '\u0600'..'\u08ff' && letter.category == CharCategory.NON_SPACING_MARK -> Unit
                    letter.isWhitespace() -> if (isNotEmpty() && last() != ' ') append(' ')
                    letter == 'ى' -> append('ی')
                    else -> append(letter)
                }
            }
        }.trimEnd().lowercase(Locale.ROOT)
    }
}
