package com.kheyr.sms.ui

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.kheyr.sms.R
import com.kheyr.sms.notifications.IncomingMessageChannel

@Composable
internal fun SystemMessageNotificationRow(resumeSignal: Int) {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    val appEnabled = remember(manager, resumeSignal) { manager.areNotificationsEnabled() }
    val channelBlocked = remember(manager, resumeSignal) {
        manager.getNotificationChannel(IncomingMessageChannel.id)?.importance == NotificationManager.IMPORTANCE_NONE
    }
    KheyrNavRow(
        icon = KheyrIcons.Bell,
        title = stringResource(R.string.message_channel_settings),
        subtitle = stringResource(if (appEnabled && !channelBlocked) R.string.message_channel_controls else R.string.message_channel_blocked),
        onClick = {
            val intent = if (appEnabled) {
                IncomingMessageChannel.ensure(context)
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, IncomingMessageChannel.id)
            } else {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            }.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                try {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.message_channel_settings_unavailable, Toast.LENGTH_SHORT).show()
                }
            }
        },
    )
}
