package com.kheyr.sms.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.kheyr.sms.R

internal object IncomingMessageChannel {
    const val id = "incoming_sms_messages"

    fun ensure(context: Context) {
        val channel = NotificationChannel(id, context.getString(R.string.message_channel_name), NotificationManager.IMPORTANCE_HIGH)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
}
