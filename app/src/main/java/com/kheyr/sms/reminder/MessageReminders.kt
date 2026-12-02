package com.kheyr.sms.reminder

import android.annotation.SuppressLint
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import com.kheyr.sms.MainActivity
import com.kheyr.sms.R
import com.kheyr.sms.data.AppDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

internal object MessageReminders {
    const val ACTION_OPEN = "com.kheyr.sms.OPEN_REMINDER"
    const val CHANNEL = "message_reminders"
    const val MESSAGE = "original_message"
    const val THREAD = "original_thread"
    const val SENT = "original_time"
    private const val DUE = "remind-at:"
    private val lock = Mutex()

    fun name(id: Long) = "local-message-reminder-$id"
    fun due(info: WorkInfo) = info.tags.firstOrNull { it.startsWith(DUE) }?.removePrefix(DUE)?.toLongOrNull()
    fun enabled(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_DEFAULT))
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    suspend fun schedule(context: Context, id: Long, at: Long): Boolean = lock.withLock {
        val now = System.currentTimeMillis()
        if (at <= now || !enabled(context)) return@withLock false
        val target = AppDatabase.getInstance(context).smsDao().reminderTarget(id) ?: return@withLock false
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInputData(workDataOf(MESSAGE to id, THREAD to target.threadId, SENT to target.sentAt))
            .setInitialDelay(at - now, TimeUnit.MILLISECONDS).addTag(DUE + at).build()
        WorkManager.getInstance(context).enqueueUniqueWork(name(id), ExistingWorkPolicy.REPLACE, request).await()
        context.getSystemService(NotificationManager::class.java).cancel(name(id), 0)
        true
    }

    suspend fun cancel(context: Context, id: Long) = lock.withLock {
        WorkManager.getInstance(context).cancelUniqueWork(name(id)).await()
        context.getSystemService(NotificationManager::class.java).cancel(name(id), 0)
    }

    @SuppressLint("MissingPermission")
    suspend fun deliver(context: Context, target: ReminderTarget, workerId: java.util.UUID): Boolean = lock.withLock {
        val current = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(name(target.id)).first()
        if (current.none { it.id == workerId && !it.state.isFinished }) return@withLock true
        if (AppDatabase.getInstance(context).smsDao().reminderTarget(target.id) != target) return@withLock true
        if (!enabled(context)) return@withLock false
        context.getSystemService(NotificationManager::class.java).notify(name(target.id), 0, notification(context, target))
        true
    }

    internal fun notification(context: Context, target: ReminderTarget): Notification {
        val intent = Intent(context, MainActivity::class.java).setAction(ACTION_OPEN)
            .setData(Uri.Builder().scheme("kheyr-reminder").authority("message").appendPath(target.id.toString()).build())
            .putExtra(MESSAGE, target.id).putExtra(THREAD, target.threadId).putExtra(SENT, target.sentAt)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(context.getString(R.string.reminder_channel))
            .setContentText(context.getString(R.string.reminder_open))
            .setVisibility(NotificationCompat.VISIBILITY_SECRET).setOnlyAlertOnce(true)
            .setAutoCancel(true).setContentIntent(pending).build()
    }

    fun openTarget(intent: Intent?): ReminderTarget? {
        if (intent?.action != ACTION_OPEN || !intent.hasExtra(SENT)) return null
        val id = intent.getLongExtra(MESSAGE, -1)
        val thread = intent.getLongExtra(THREAD, -1)
        return if (id > 0 && thread >= 0) ReminderTarget(id, thread, intent.getLongExtra(SENT, 0)) else null
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val target = ReminderTarget(inputData.getLong(MessageReminders.MESSAGE, -1), inputData.getLong(MessageReminders.THREAD, -1),
            inputData.getLong(MessageReminders.SENT, 0))
        return try {
            if (MessageReminders.deliver(applicationContext, target, id)) Result.success() else Result.failure()
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            Result.failure()
        } catch (_: Exception) {
            if (runAttemptCount >= 2) Result.failure() else Result.retry()
        }
    }
}
