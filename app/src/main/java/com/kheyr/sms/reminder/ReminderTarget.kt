package com.kheyr.sms.reminder

/** Revalidates the original row even if a database is recreated and its IDs are reused. */
data class ReminderTarget(val id: Long, val threadId: Long, val sentAt: Long)
