package com.kheyr.sms.conversation

data class DraftIndicator(val snippet: String?)

internal fun draftSnippet(body: String): String? {
    val end = minOf(body.length, 120)
    val safeEnd = if (end < body.length && end > 0 && body[end - 1].isHighSurrogate()) end - 1 else end
    val snippet = body.take(safeEnd).map { if (it.isWhitespace()) ' ' else it }.joinToString("").trim()
    return snippet.takeIf { it.isNotEmpty() }?.let { if (safeEnd < body.length) "$it…" else it }
}
