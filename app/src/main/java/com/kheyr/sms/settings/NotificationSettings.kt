package com.kheyr.sms.settings

import java.time.LocalTime

data class QuietHours(val enabled: Boolean = false, val start: Int = 22 * 60, val end: Int = 7 * 60) {
    fun contains(time: LocalTime): Boolean {
        if (!enabled) return false
        val minute = time.hour * 60 + time.minute
        return when {
            start == end -> true
            start < end -> minute in start until end
            else -> minute >= start || minute < end
        }
    }
}

data class NotificationSettings(
    val contentMode: NotificationContentMode = NotificationContentMode.ShowSenderAndPreview,
    val unknownSenderMode: UnknownSenderNotificationMode = UnknownSenderNotificationMode.Normal,
    val vibrate: Boolean = true,
    val globalRingtoneUri: String? = null,
    val quietHours: QuietHours = QuietHours(),
    val hideOnLockScreen: Boolean = false,
)

enum class NotificationContentMode {
    ShowSenderAndPreview,
    ShowSenderOnly,
    HideSenderAndPreview,
}

enum class UnknownSenderNotificationMode {
    Normal,
    Silent,
    None,
}

data class ThreadNotificationSettings(
    val threadId: Long,
    val muted: Boolean = false,
    val customRingtoneUri: String? = null,
)
