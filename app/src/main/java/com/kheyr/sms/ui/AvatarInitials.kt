package com.kheyr.sms.ui

object AvatarInitials {
    private val grapheme = Regex("""\X""")

    fun from(displayName: String): String {
        val name = displayName.trim()
        val first = grapheme.find(name)?.value ?: return "?"
        if (!Character.isLetter(first.codePointAt(0))) return first

        val lastWordStart = name.indexOfLast(Char::isWhitespace) + 1
        if (lastWordStart == 0) return first.uppercase()
        val last = grapheme.find(name, lastWordStart)?.value ?: return first.uppercase()
        if (!Character.isLetter(last.codePointAt(0))) return first.uppercase()

        // Keep Persian initials legible as two isolated letters in the small avatar.
        val separator = if (Character.getDirectionality(first.codePointAt(0)) == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC) {
            "\u200C"
        } else {
            ""
        }
        return first.uppercase() + separator + last.uppercase()
    }
}
