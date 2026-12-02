package com.kheyr.sms

import android.app.Activity
import android.app.KeyguardManager
import android.os.Bundle
import android.widget.Toast
import com.kheyr.sms.util.copySensitiveText
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.settings.NotificationContentMode

/**
 * Invisible activity used by the "Copy code" notification action. Activities (unlike background
 * broadcast receivers) are allowed to write to the clipboard on Android 10+, so the copy happens
 * here and the activity finishes immediately.
 */
class CopyCodeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false ||
            (intent.action != ACTION_COPY_WIDGET && AppPreferences(this).notificationSettings().contentMode != NotificationContentMode.ShowSenderAndPreview)) {
            finish()
            return
        }
        val code = intent.getStringExtra(EXTRA_CODE)
        if (!code.isNullOrBlank()) {
            copySensitiveText(this, code)
            Toast.makeText(this, getString(R.string.notification_code_copied), Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    companion object {
        const val EXTRA_CODE = "code"
        const val ACTION_COPY_WIDGET = "com.kheyr.sms.action.COPY_WIDGET_OTP"
    }
}
