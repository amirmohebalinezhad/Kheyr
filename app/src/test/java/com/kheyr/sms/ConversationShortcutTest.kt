package com.kheyr.sms

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ConversationShortcutTest {
    @Test fun threadShortcutOnlyOpensTheOriginalConversation() {
        val identity = ConversationShortcut.identity("+۹۸ ۹۱۲ ۳۴۵")
        assertEquals(identity, ConversationShortcut.identity("+98912345"))
        assertNotEquals(identity, ConversationShortcut.identity("BANK24"))
        val input = Intent(ConversationShortcut.ACTION_OPEN)
            .putExtra(MainActivity.EXTRA_THREAD_ID, 4L)
            .putExtra(ConversationShortcut.EXTRA_IDENTITY, identity)
            .putExtra(Intent.EXTRA_TEXT, "not a draft")
        val trampoline = Robolectric.buildActivity(NewMessageShortcutActivity::class.java, input).create().get()
        val opened = shadowOf(trampoline).nextStartedActivity
        assertEquals(ConversationShortcut.ACTION_OPEN, opened.action)
        assertEquals(4L, opened.getLongExtra(MainActivity.EXTRA_THREAD_ID, -1))
        assertEquals(identity, opened.getStringExtra(ConversationShortcut.EXTRA_IDENTITY))
        assertNull(opened.getStringExtra(Intent.EXTRA_TEXT))
        assertNull(sendToRequestFrom(opened))
    }
}
