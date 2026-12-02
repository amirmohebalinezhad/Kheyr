package com.kheyr.sms.bale

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kheyr.sms.MainActivity
import com.kheyr.sms.R

internal object ForwardingNotifications {
    @SuppressLint("MissingPermission")
    fun result(context: Context, entry: BaleDelivery) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = "sms_forwarding_results"
        manager.createNotificationChannel(NotificationChannel(channel, context.getString(R.string.forward_results_channel), NotificationManager.IMPORTANCE_LOW))
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_THREAD_ID, entry.threadId)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val content = PendingIntent.getActivity(context, entry.threadId.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val label = when (entry.status) {
            BaleStatus.Delivered -> R.string.forward_delivered
            BaleStatus.SmsSubmitted -> R.string.forward_submitted
            BaleStatus.LocalOnly -> R.string.forward_private_body
            else -> R.string.forward_problem
        }
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(context.getString(R.string.forward_results_channel))
            .setContentText(context.getString(label)).setContentIntent(content).setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).build()
        NotificationManagerCompat.from(context).notify("forwarding", entry.id.hashCode(), notification)
    }
}
