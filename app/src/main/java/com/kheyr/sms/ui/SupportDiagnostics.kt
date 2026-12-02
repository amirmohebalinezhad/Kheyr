package com.kheyr.sms.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kheyr.sms.BuildConfig
import com.kheyr.sms.R
import com.kheyr.sms.onboarding.DefaultSmsRoleChecker
import com.kheyr.sms.util.copySensitiveText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@android.annotation.SuppressLint("MissingPermission") // The SIM count is read only after checking READ_PHONE_STATE.
internal fun supportDiagnostics(context: Context): String {
    fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    fun yesNo(value: Boolean) = context.getString(if (value) R.string.support_diag_yes else R.string.support_diag_no)
    val sims = if (granted(Manifest.permission.READ_PHONE_STATE)) {
        try {
            context.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoCount
        } catch (_: SecurityException) { null }
        catch (_: UnsupportedOperationException) { null }
    } else null
    return context.getString(R.string.support_diag_report,
        BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT, yesNo(DefaultSmsRoleChecker.isDefaultSmsApp(context)),
        yesNo(granted(Manifest.permission.READ_SMS)), yesNo(granted(Manifest.permission.RECEIVE_SMS)),
        yesNo(granted(Manifest.permission.SEND_SMS)), yesNo(NotificationManagerCompat.from(context).areNotificationsEnabled()),
        sims?.takeIf { it >= 0 }?.let { java.text.NumberFormat.getIntegerInstance(context.resources.configuration.locales[0]).format(it) }
            ?: context.getString(R.string.support_diag_unknown))
}

@Composable
internal fun SupportDiagnosticsSetting() {
    val context = LocalContext.current
    var showing by remember { mutableStateOf(false) }
    KheyrNavRow(KheyrIcons.Help, stringResource(R.string.support_diag_title),
        subtitle = stringResource(R.string.support_diag_summary), onClick = { showing = true })
    if (!showing) return
    var report by remember { mutableStateOf<String?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    LaunchedEffect(context) {
        try { report = withContext(Dispatchers.IO) { supportDiagnostics(context) } }
        catch (_: SecurityException) { unavailable = true }
    }
    AlertDialog(
        onDismissRequest = { showing = false },
        title = { Text(stringResource(R.string.support_diag_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(report ?: stringResource(if (unavailable) R.string.support_diag_unavailable else R.string.support_diag_loading))
            }
        },
        confirmButton = {
            TextButton(enabled = report != null, onClick = {
                report?.let { copySensitiveText(context, it, context.getString(R.string.support_diag_title)) }
                showing = false
            }) { Text(stringResource(R.string.support_diag_copy)) }
        },
        dismissButton = { TextButton(onClick = { showing = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}
