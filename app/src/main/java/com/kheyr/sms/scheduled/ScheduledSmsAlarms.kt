package com.kheyr.sms.scheduled

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.kheyr.sms.KheyrApplication
import com.kheyr.sms.data.SmsRefreshEvents
import com.kheyr.sms.data.SmsRepository
import com.kheyr.sms.onboarding.DefaultSmsRoleChecker
import com.kheyr.sms.telephony.SimRepository
import com.kheyr.sms.telephony.SmsSendRequest
import com.kheyr.sms.telephony.SmsSender
import kotlinx.coroutines.runBlocking

internal object ScheduledSmsAlarms {
    const val FIRE = "com.kheyr.sms.action.SCHEDULED_SMS"
    fun store(context: Context) = (context.applicationContext as KheyrApplication).conversationDrafts.scheduledOutbox
    private fun manager(context: Context) = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    fun exactAllowed(context: Context) = Build.VERSION.SDK_INT < 31 || manager(context).canScheduleExactAlarms()

    private fun intent(context: Context, item: ScheduledMessage, mode: String) = intent(context, item.id, item.revision, mode)

    private fun intent(context: Context, id: String, revision: Int, mode: String): PendingIntent {
        val uri = Uri.Builder().scheme("kheyr-schedule").authority("send").appendPath(id)
            .appendPath(revision.toString()).appendPath(mode).build()
        return PendingIntent.getBroadcast(context, 0,
            Intent(context, ScheduledSmsReceiver::class.java).setAction(FIRE).setData(uri), PendingIntent.FLAG_IMMUTABLE)
    }

    fun arm(context: Context, item: ScheduledMessage) {
        val alarms = manager(context)
        // The separate inexact alarm survives revocation of exact-alarm access. Both race for the
        // same persisted revision claim, so even simultaneous wakeups cannot submit it twice.
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.at, intent(context, item, "fallback"))
        if (exactAllowed(context)) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.at, intent(context, item, "exact"))
            } catch (_: SecurityException) {
                // Permission changed between checking and arming. The fallback is already installed.
            }
        }
    }

    fun disarm(context: Context, item: ScheduledMessage) {
        for (mode in listOf("exact", "fallback")) {
            val pending = intent(context, item, mode)
            manager(context).cancel(pending)
            pending.cancel()
        }
    }

    fun restore(context: Context) {
        val queue = store(context)
        queue.refreshAttention()
        queue.messages.value.filter { it.phase == SendPhase.Pending }.forEach { arm(context, it) }
    }

    fun cancelReview(context: Context, id: String, revision: Int) {
        val watchdog = intent(context, id, revision, "review")
        manager(context).cancel(watchdog)
        watchdog.cancel()
    }

    suspend fun dispatch(context: Context, id: String, revision: Int, now: Boolean): Boolean {
        val queue = store(context)
        val claim = queue.claim(id, revision, System.currentTimeMillis(), now) ?: return false
        var savedId: Long? = null
        val repository = SmsRepository(context)
        try {
            if (!DefaultSmsRoleChecker.isDefaultSmsApp(context) ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED ||
                SimRepository(context).activeSims().none { it.subscriptionId == claim.simId }
            ) {
                queue.finish(claim, SendPhase.NeedsAttention)
                return false
            }
            val text = if (claim.undoSend) claim.body.trim() else claim.body
            if (!claim.undoSend) {
                manager(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 10 * 60_000L,
                    intent(context, claim, "review"))
            }
            SmsSender(context).sendNew(repository, SmsSendRequest(claim.recipient, text, claim.simId,
                scheduledId = claim.id.takeUnless { claim.undoSend }, scheduledRevision = claim.revision)) { savedId = it }
        } catch (_: Exception) {
            val idInHistory = savedId
            if (idInHistory == null) {
                queue.finish(claim, SendPhase.NeedsAttention)
            } else {
                // Retry a recorded failed SMS only from its existing conversation history row.
                val recovered = runCatching {
                    repository.markFailed(idInHistory)
                    repository.syncTelephonyMessagesByIds(listOf(idInHistory))
                }.isSuccess
                queue.finish(claim, when {
                    !recovered -> SendPhase.Unconfirmed
                    claim.undoSend -> null
                    else -> SendPhase.FailedInHistory
                })
            }
            if (!claim.undoSend) runCatching { cancelReview(context, id, revision) }
            return false
        } finally {
            SmsRefreshEvents.notifyThreadChanged(claim.threadId)
            // Stale alarms are harmless after the persisted claim. Cleanup must not interfere
            // with recording a successful submission if Android drops special-alarm access.
            runCatching { disarm(context, claim) }
        }
        if (claim.undoSend) queue.finish(claim, null)
        return true
    }
}

class ScheduledSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val due = intent.action == ScheduledSmsAlarms.FIRE
        if (!due && intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) return
        val pending = goAsync()
        Thread {
            try {
                if (due) {
                    val parts = intent.data?.pathSegments.orEmpty()
                    val revision = parts.getOrNull(1)?.toIntOrNull()
                    if (parts.size == 3 && revision != null) {
                        if (parts[2] == "review") ScheduledSmsAlarms.store(context).radioResult(parts[0], revision, SendPhase.Unconfirmed)
                        else runBlocking { ScheduledSmsAlarms.dispatch(context, parts[0], revision, false) }
                    }
                } else {
                    ScheduledSmsAlarms.restore(context)
                }
            } catch (_: Exception) {
                Log.w("ScheduledSms", "Unable to process the scheduled message queue")
            } finally {
                pending.finish()
            }
        }.start()
    }
}
