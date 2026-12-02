package com.kheyr.sms.ui

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.kheyr.sms.R
import com.kheyr.sms.settings.QuietHours
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle

@Composable
internal fun QuietHoursSetting(schedule: QuietHours, onChange: (QuietHours) -> Unit) {
    KheyrSwitchRow(
        title = stringResource(R.string.quiet_hours_enable),
        subtitle = stringResource(if (schedule.enabled && schedule.start == schedule.end) R.string.quiet_hours_all_day else R.string.quiet_hours_explanation),
        checked = schedule.enabled,
        onCheckedChange = { onChange(schedule.copy(enabled = it)) },
        icon = KheyrIcons.Mute,
    )
    if (schedule.enabled) {
        QuietTimeRow(stringResource(R.string.quiet_hours_start), schedule.start) { onChange(schedule.copy(start = it)) }
        QuietTimeRow(stringResource(R.string.quiet_hours_end), schedule.end) { onChange(schedule.copy(end = it)) }
    }
}

@Composable
private fun QuietTimeRow(label: String, minute: Int, onTime: (Int) -> Unit) {
    val context = LocalContext.current
    val locale = context.resources.configuration.locales[0]
    val pattern = DateFormat.getBestDateTimePattern(locale, if (DateFormat.is24HourFormat(context)) "Hm" else "hm")
    val formatter = DateTimeFormatter.ofPattern(pattern, locale).withDecimalStyle(DecimalStyle.of(locale))
    KheyrNavRow(
        icon = Icons.Default.Notifications,
        title = label,
        subtitle = LocalTime.of(minute / 60, minute % 60).format(formatter),
        onClick = {
            TimePickerDialog(context, { _, h, m -> onTime(h * 60 + m) },
                minute / 60, minute % 60, DateFormat.is24HourFormat(context)).show()
        },
    )
}
