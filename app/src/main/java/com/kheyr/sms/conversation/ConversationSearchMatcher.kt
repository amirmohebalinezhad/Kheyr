package com.kheyr.sms.conversation

import com.kheyr.sms.util.PersianTextNormalizer

data class SearchableMessage(val id: Long, val body: String, val sender: String)

class ConversationSearchMatcher {
    fun matchingIds(messages: List<SearchableMessage>, query: String): List<Long> {
        val normalized = PersianTextNormalizer.normalize(query.trim())
        if (normalized.isBlank()) return emptyList()
        return messages.filter { message ->
            PersianTextNormalizer.normalize(message.body).contains(normalized, ignoreCase = true) ||
                PersianTextNormalizer.normalize(message.sender).contains(normalized, ignoreCase = true)
        }.map { it.id }
    }
}

internal fun highlightRanges(text: String, query: String?): List<IntRange> {
    if (query.isNullOrBlank()) return emptyList()
    val needle = PersianTextNormalizer.normalize(query.trim())
    if (needle.isBlank()) return emptyList()
    val folded = PersianTextNormalizer.normalize(text)
    var match = folded.indexOf(needle, ignoreCase = true)
    if (match < 0) return emptyList()

    // Normalization drops half-spaces. Map match boundaries back onto the original bubble,
    // retaining any half-spaces inside a highlighted word.
    val offsets = if (folded.length == text.length) null else text.indices.filter { text[it] != '\u200C' }
    return buildList {
        while (match >= 0) {
            val last = match + needle.length - 1
            add((offsets?.get(match) ?: match)..(offsets?.get(last) ?: last))
            match = folded.indexOf(needle, last + 1, ignoreCase = true)
        }
    }
}
