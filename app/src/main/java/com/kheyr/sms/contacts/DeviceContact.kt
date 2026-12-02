package com.kheyr.sms.contacts

import android.net.Uri

/** One phone data row for an Android aggregate contact. */
data class DeviceContact(
    val id: Long,
    val displayName: String,
    val phoneNumber: String,
    val photoUri: Uri? = null,
    val starred: Boolean = false,
    val phoneType: Int? = null,
    val customPhoneLabel: String? = null,
    val defaultNumber: Boolean = false,
)
