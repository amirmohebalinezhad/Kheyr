package com.kheyr.sms.ui

internal enum class ConversationToolbarLayout { Full, Compact, Stacked }

internal fun conversationToolbarLayout(widthDp: Float, fontScale: Float, secondaryActions: Int): ConversationToolbarLayout {
    val titleWidth = 120f * fontScale.coerceAtLeast(1f)
    // Reserve room for Back, Search and a pending-message clock, even while the outbox loads.
    val primaryButtons = 3 * 48
    val widest = 16 + primaryButtons + secondaryActions * 48 + 50 + titleWidth
    val compact = 8 + primaryButtons + 48 + titleWidth
    return when {
        widthDp >= widest -> ConversationToolbarLayout.Full
        widthDp >= compact -> ConversationToolbarLayout.Compact
        else -> ConversationToolbarLayout.Stacked
    }
}
