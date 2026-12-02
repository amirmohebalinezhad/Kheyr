package com.kheyr.sms.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AvatarInitialsTest {
    @Test
    fun latinNameUsesFirstLetter() {
        assertEquals("A", AvatarInitials.from("Alice"))
    }

    @Test
    fun emojiNameUsesEmojiGrapheme() {
        assertEquals("😀", AvatarInitials.from("😀 Alice"))
    }

    @Test
    fun persianNameUsesFirstGrapheme() {
        assertEquals("ع", AvatarInitials.from("علی"))
    }

    @Test
    fun compoundPersianFirstNameAndSurnameUseSeparateInitials() {
        assertEquals("ع\u200Cر", AvatarInitials.from(" علی‌رضا  احمدی رضایی "))
    }

    @Test
    fun keepsEmojiFamiliesFlagsAndSkinTonesIntact() {
        for (emoji in listOf("👨‍👩‍👧‍👦", "🇮🇷", "👩🏽‍💻")) {
            assertEquals(emoji, AvatarInitials.from("$emoji دفتر"))
        }
    }

    @Test
    fun preservesCombiningMarksAndHandlesWhitespace() {
        assertEquals("E\u0301N", AvatarInitials.from("e\u0301va\u00a0Ng"))
        assertEquals("?", AvatarInitials.from("  "))
    }
}
