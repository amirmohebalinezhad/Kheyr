package com.kheyr.sms.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ConversationToolbarLayoutTest {
    @Test fun keepsCoreActionsBesideReadableTitleOrGivesThemASeparateRow() {
        assertEquals(ConversationToolbarLayout.Full, conversationToolbarLayout(600f, 1f, 2))
        assertEquals(ConversationToolbarLayout.Compact, conversationToolbarLayout(360f, 1f, 2))
        assertEquals(ConversationToolbarLayout.Stacked, conversationToolbarLayout(280f, 1f, 2))
        assertEquals(ConversationToolbarLayout.Stacked, conversationToolbarLayout(360f, 2f, 2))
        assertEquals(ConversationToolbarLayout.Full, conversationToolbarLayout(900f, 2f, 2))
    }

    @Test fun readOnlySenderWithoutSecondaryActionsCanUseFullLayoutSooner() {
        assertEquals(ConversationToolbarLayout.Full, conversationToolbarLayout(360f, 1f, 0))
        assertEquals(ConversationToolbarLayout.Compact, conversationToolbarLayout(360f, 1f, 2))
    }
}
