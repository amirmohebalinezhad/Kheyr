package com.kheyr.sms.widget

import android.Manifest
import android.app.KeyguardManager
import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.PowerManager
import android.os.UserManager
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.room.InvalidationTracker
import com.kheyr.sms.KheyrApplication
import com.kheyr.sms.MainActivity
import com.kheyr.sms.R
import com.kheyr.sms.data.AppDatabase
import java.text.NumberFormat
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*

class UnreadWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) = update(context)
    override fun onDisabled(context: Context) = update(context)
    override fun onDeleted(context: Context, appWidgetIds: IntArray) = update(context)

    private fun update(context: Context) {
        val result = goAsync()
        (context.applicationContext as KheyrApplication).unreadWidget.refresh { result?.finish() }
    }

    companion object {
        const val ACTION_OPEN = "com.kheyr.sms.action.OPEN_UNREAD_INBOX"

        internal fun homeHost(category: Int) = category == AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        internal fun openIntent(context: Context) = Intent(context, MainActivity::class.java).setAction(ACTION_OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        internal fun views(context: Context, count: Int?, canOpen: Boolean): RemoteViews {
            val visibleCount = count.takeIf { canOpen }
            val label = visibleCount?.let { context.resources.getQuantityString(R.plurals.unread_widget_count, it, it) }
                ?: context.getString(R.string.unread_widget_name)
            val number = visibleCount?.let { NumberFormat.getIntegerInstance(context.resources.configuration.locales[0]).format(it) }
                ?: context.getString(R.string.unread_widget_unavailable)
            return RemoteViews(context.packageName, R.layout.unread_widget).apply {
                setTextViewText(R.id.unread_widget_count, number)
                setContentDescription(R.id.unread_widget_count, label)
                setOnClickPendingIntent(R.id.unread_widget_count, if (canOpen) PendingIntent.getActivity(
                    context, 0, openIntent(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ) else null)
            }
        }
    }
}

internal class UnreadWidgetMonitor(private val app: KheyrApplication) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var observed: AppDatabase? = null
    private var listening = false
    private val invalidationScheduled = AtomicBoolean(false)
    private val observer = object : InvalidationTracker.Observer("messages", "thread_state") {
        override fun onInvalidated(tables: Set<String>) {
            if (invalidationScheduled.compareAndSet(false, true)) scope.launch {
                invalidationScheduled.set(false)
                refreshSafely()
            }
        }
    }
    private val lockChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val pending = goAsync()
            refresh { pending?.finish() }
        }
    }

    fun refresh(done: (() -> Unit)? = null) {
        scope.launch { try { refreshSafely() } finally { done?.invoke() } }
    }

    private fun refreshSafely() {
        try { updateHosts() } catch (_: RuntimeException) {
            // A launcher host can disappear while AppWidgetManager enumerates or updates its IDs.
        }
    }

    private fun updateHosts() {
        val manager = AppWidgetManager.getInstance(app)
        val component = ComponentName(app, UnreadWidgetProvider::class.java)
        val ids = manager.getAppWidgetIds(component)
        val home = ids.filter { id ->
            id != AppWidgetManager.INVALID_APPWIDGET_ID && manager.getAppWidgetInfo(id)?.provider == component &&
                UnreadWidgetProvider.homeHost(manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY))
        }.toSet()
        if (home.isNotEmpty() && !listening) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_USER_UNLOCKED)
                addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_LOCALE_CHANGED)
            }
            ContextCompat.registerReceiver(app, lockChanges, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            listening = true
        } else if (home.isEmpty() && listening) {
            app.unregisterReceiver(lockChanges)
            listening = false
        }
        val unlocked = home.isNotEmpty() && app.getSystemService(UserManager::class.java)?.isUserUnlocked == true &&
            app.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false &&
            app.getSystemService(PowerManager::class.java)?.isInteractive == true
        val permitted = unlocked && app.preferences.onboardingComplete &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
        val count = if (permitted) try {
            val db = AppDatabase.getInstance(app)
            if (observed !== db) {
                stopObserving()
                db.invalidationTracker.addObserver(observer)
                observed = db
            }
            db.smsDao().unreadInboxMessageCount()
        } catch (_: RuntimeException) { null } else {
            stopObserving()
            null
        }
        ids.forEach { id ->
            val visible = id in home && unlocked
            manager.updateAppWidget(id, UnreadWidgetProvider.views(app, count, visible))
        }
    }

    private fun stopObserving() {
        observed?.invalidationTracker?.removeObserver(observer)
        observed = null
    }
}
