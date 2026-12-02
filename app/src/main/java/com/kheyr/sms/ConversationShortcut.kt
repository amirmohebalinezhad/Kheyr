package com.kheyr.sms

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import com.kheyr.sms.contacts.PhoneNumberNormalizer
import com.kheyr.sms.data.SmsThread
import java.security.MessageDigest
import java.util.Base64

internal object ConversationShortcut {
    const val ACTION_OPEN = "com.kheyr.sms.action.OPEN_PINNED_CONVERSATION"
    const val EXTRA_IDENTITY = "shortcut_conversation_identity"

    fun identity(address: String): String {
        val normalized = PhoneNumberNormalizer.normalize(address).trim().uppercase()
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun pin(context: Context, thread: SmsThread): Boolean {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!manager.isRequestPinShortcutSupported) return false
        val intent = Intent(context, NewMessageShortcutActivity::class.java)
            .setAction(ACTION_OPEN)
            .putExtra(MainActivity.EXTRA_THREAD_ID, thread.id)
            .putExtra(EXTRA_IDENTITY, identity(thread.address))
        val label = thread.displayName.ifBlank { thread.address }.ifBlank { return false }
        val shortcut = ShortcutInfo.Builder(context, "conversation-${thread.id}-${identity(thread.address)}")
            .setShortLabel(label)
            .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(intent)
            .build()
        return manager.requestPinShortcut(shortcut, null)
    }
}
