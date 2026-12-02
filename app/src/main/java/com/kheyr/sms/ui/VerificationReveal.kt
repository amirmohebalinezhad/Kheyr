package com.kheyr.sms.ui

import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.kheyr.sms.R
import kotlinx.coroutines.delay

internal fun shouldConcealVerification(direction: com.kheyr.sms.data.MessageDirection, category: ConversationCategory, body: String): Boolean =
    direction == com.kheyr.sms.data.MessageDirection.Incoming &&
        (category == ConversationCategory.Otp || com.kheyr.sms.widget.WidgetOtp.extract(body) != null)

@Composable
internal fun VerificationReveal(id: Long, concealed: Boolean, selecting: Boolean, content: @Composable () -> Unit) {
    if (!concealed) {
        content()
        return
    }
    var revealed by remember(id, selecting) { mutableStateOf(false) }
    if (!revealed) {
        if (selecting) Text(stringResource(R.string.verification_veil_hidden))
        else TextButton(onClick = { revealed = true }) { Text(stringResource(R.string.verification_veil_show)) }
    } else {
        val view = LocalView.current
        DisposableEffect(view) {
            val lifecycle = view.findViewTreeLifecycleOwner()?.lifecycle
            val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) revealed = false }
            lifecycle?.addObserver(observer)
            onDispose { lifecycle?.removeObserver(observer) }
        }
        LaunchedEffect(id) { delay(15_000); revealed = false }
        Column {
            content()
            TextButton(onClick = { revealed = false }) { Text(stringResource(R.string.verification_veil_hide)) }
        }
    }
}
