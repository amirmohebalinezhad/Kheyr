package com.kheyr.sms.ui

import com.kheyr.sms.R

enum class ConversationCategory(val id: String?, val label: Int) {
    Financial("financial", R.string.category_financial),
    Otp("otp", R.string.category_otp),
    Delivery("delivery", R.string.category_delivery),
    Booking("booking", R.string.category_booking),
    Official("official", R.string.category_official),
    Security("security", R.string.category_security),
    Service("service", R.string.category_service),
    Offers("offers", R.string.category_offers),
    Advertising("advertising", R.string.category_ads),
    Scam("scam", R.string.category_scam),
    Other(null, R.string.category_other),
    Uncategorized(null, R.string.category_uncategorized);

    companion object {
        private val byId = entries.filter { it.id != null }.associateBy { it.id }
        fun from(id: String?): ConversationCategory = if (id.isNullOrBlank()) Uncategorized else byId[id] ?: Other
    }
}

internal fun filterConversationRows(
    rows: List<ConversationMessageRow>,
    category: ConversationCategory?,
    matchingIds: Set<Long>?,
): List<ConversationMessageRow> {
    if (category == null && matchingIds == null) return rows
    return rows.filter { (category == null || it.category == category) && (matchingIds == null || it.id in matchingIds) }
}
