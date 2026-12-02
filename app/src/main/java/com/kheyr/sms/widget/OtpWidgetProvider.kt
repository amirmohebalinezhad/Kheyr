package com.kheyr.sms.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.RemoteViews
import com.kheyr.sms.CopyCodeActivity
import com.kheyr.sms.R
import com.kheyr.sms.data.AppDatabase
import com.kheyr.sms.data.SmsDao

class OtpWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refreshAsync(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        refreshAsync(context)

    private fun refreshAsync(context: Context) {
        val pending = goAsync()
        Thread {
            try {
                refresh(context.applicationContext)
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        internal fun onMessagesDeleted(context: Context) = refresh(context.applicationContext)

        fun onIncoming(context: Context, body: String) {
            if (WidgetOtp.extract(body) != null) refresh(context.applicationContext)
        }

        // Widget creation and receipt may race. Serialize the database read and host update together.
        @Synchronized private fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, OtpWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val latest = try {
                latestFrom(AppDatabase.getInstance(context).smsDao())
            } catch (_: RuntimeException) {
                // Never log message bodies or codes. Keep the widget empty if storage is unavailable.
                Log.w("OtpWidget", "Could not read the message store")
                null
            }
            for (id in ids) {
                val category = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY)
                val lockedHost = category and AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD != 0
                manager.updateAppWidget(id, views(context, if (lockedHost) null else latest))
            }
        }

        internal fun latestFrom(dao: SmsDao): WidgetOtp? = dao.receivedWidgetCandidates().use { messages ->
            while (messages.moveToNext()) {
                val code = WidgetOtp.extract(messages.getString(1)) ?: continue
                return@use WidgetOtp(messages.getLong(0), code)
            }
            null
        }

        internal fun copyIntent(context: Context, otp: WidgetOtp): Intent =
            Intent(context, CopyCodeActivity::class.java)
                .setAction(CopyCodeActivity.ACTION_COPY_WIDGET)
                .setData(Uri.Builder().scheme("kheyr-widget").authority("message").appendPath(otp.messageId.toString()).build())
                .putExtra(CopyCodeActivity.EXTRA_CODE, otp.code)

        internal fun views(context: Context, otp: WidgetOtp?): RemoteViews =
            RemoteViews(context.packageName, R.layout.otp_widget).apply {
                setTextViewText(R.id.widget_code, otp?.code ?: context.getString(R.string.otp_widget_empty))
                val hint = context.getString(if (otp != null) R.string.otp_widget_copy else R.string.otp_widget_name)
                setTextViewText(R.id.widget_hint, hint)
                setContentDescription(R.id.widget_root, if (otp == null) context.getString(R.string.otp_widget_empty)
                    else context.getString(R.string.otp_widget_copy_named, otp.code))
                val click = otp?.let {
                    PendingIntent.getActivity(context, 0, copyIntent(context, it), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                }
                setOnClickPendingIntent(R.id.widget_root, click)
            }
    }
}
