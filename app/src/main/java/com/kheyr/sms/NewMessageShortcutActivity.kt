package com.kheyr.sms

import android.app.Activity
import android.content.Intent
import android.os.Bundle

class NewMessageShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val source = intent
        startActivity(Intent(this, MainActivity::class.java).apply {
            if (source.action == ConversationShortcut.ACTION_OPEN) {
                action = ConversationShortcut.ACTION_OPEN
                putExtra(MainActivity.EXTRA_THREAD_ID, source.getLongExtra(MainActivity.EXTRA_THREAD_ID, -1))
                putExtra(ConversationShortcut.EXTRA_IDENTITY, source.getStringExtra(ConversationShortcut.EXTRA_IDENTITY))
            } else {
                action = ACTION_NEW_MESSAGE
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        })
        finish()
    }

    companion object {
        const val ACTION_NEW_MESSAGE = "com.kheyr.sms.action.NEW_MESSAGE"
    }
}
