package com.kheyr.sms.sync

/** Counts server-confirmed events and distinguishes a rejected request from an empty queue. */
data class SyncUploadOutcome(val uploaded: Int, val rejected: Boolean = false)
