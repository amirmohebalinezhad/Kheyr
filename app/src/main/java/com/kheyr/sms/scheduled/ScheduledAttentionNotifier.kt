package com.kheyr.sms.scheduled

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.kheyr.sms.MainActivity
import com.kheyr.sms.R

internal object ScheduledAttentionNotifier {
    const val OPEN = "com.kheyr.sms.action.REVIEW_SCHEDULED_MESSAGES"
    private const val CHANNEL = "scheduled_sms_attention"
    private const val TAG = "scheduled_sms_attention"
    private const val REVIEWED = "announced"
    private var issues: Set<String>? = null
    private var viewers = 0

    @Synchronized fun queueChanged(context: Context, items: List<ScheduledMessage>) {
        issues = items.filter { !it.undoSend && it.phase in setOf(SendPhase.Unconfirmed, SendPhase.NeedsAttention, SendPhase.FailedInHistory) }
            .mapTo(mutableSetOf()) { "${it.id}:${it.revision}" }
        refresh(context)
    }

    @Synchronized fun viewing(context: Context, visible: Boolean) {
        viewers = (viewers + if (visible) 1 else -1).coerceAtLeast(0)
        refresh(context)
    }

    /** A dismissed/reviewed issue stays quiet, including after process restart. A new failure
     * updates the same private notification. Keep only opaque IDs of current issues. */
    @SuppressLint("MissingPermission")
    @Synchronized fun refresh(context: Context) {
        val affected = issues ?: return
        try {
            val manager = context.getSystemService(NotificationManager::class.java)
            val prefs = context.getSharedPreferences(TAG, Context.MODE_PRIVATE)
            val previous = prefs.getStringSet(REVIEWED, emptySet()).orEmpty()
            val retained = previous.intersect(affected)
            var next = retained
            if (affected.isEmpty() || viewers > 0) {
                manager.cancel(TAG, 1)
                next = affected
            } else if (retained.size < affected.size && canPost(context, manager)) {
                manager.notify(TAG, 1, build(context))
                next = affected
            }
            if (previous != next) prefs.edit().putStringSet(REVIEWED, next).apply()
        } catch (_: RuntimeException) {
            // Permission or channel changes never interfere with the durable schedule or its manager.
        }
    }

    private fun canPost(context: Context, manager: NotificationManager): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return false
        if (!manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.schedule_alert_channel),
            NotificationManager.IMPORTANCE_DEFAULT).apply { lockscreenVisibility = Notification.VISIBILITY_SECRET })
        return manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    internal fun build(context: Context): Notification {
        val intent = Intent(context, MainActivity::class.java).setAction(OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.schedule_alert_title))
            .setContentText(context.getString(R.string.schedule_alert_body))
            .setContentIntent(open).setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOnlyAlertOnce(true).setAutoCancel(true).build()
    }
}
