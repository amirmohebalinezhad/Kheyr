package com.kheyr.sms.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.kheyr.sms.util.ChatCalendar
import com.kheyr.sms.util.ConversationDates
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun rememberConversationDates(calendar: ChatCalendar, resumeSignal: Int): ConversationDates {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    fun localDay() = ZoneId.systemDefault().let { it to LocalDate.now(it) }
    var clock by remember(resumeSignal) { mutableStateOf(localDay()) }
    DisposableEffect(context, resumeSignal) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { clock = localDay() }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return remember(calendar, locale, clock) { ConversationDates(calendar, locale, clock.first, clock.second) }
}
