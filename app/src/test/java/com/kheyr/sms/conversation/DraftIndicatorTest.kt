package com.kheyr.sms.conversation

import org.junit.Assert.*
import org.junit.Test

class DraftIndicatorTest {
    @Test fun snippetIsSingleLineBoundedAndNeverSplitsAnEmoji() {
        assertEquals("سلام دوست", draftSnippet("سلام\nدوست"))
        assertEquals("a".repeat(119) + "…", draftSnippet("a".repeat(119) + "📨more"))
        assertNull(draftSnippet(" \n\t "))
        assertEquals(" short ".trim(), draftSnippet(" short "))
    }
}
