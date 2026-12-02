package com.kheyr.sms

import android.content.Intent
import android.net.Uri
import com.kheyr.sms.contacts.PhoneNumberNormalizer

data class SendToRequest(val address: String?, val body: String?)

private const val EXTRA_SMS_BODY = "sms_body"
private const val QUERY_BODY = "body"
private val SMS_SCHEMES = setOf("sms", "smsto", "mms", "mmsto")

internal fun sendToRequestFrom(intent: Intent?): SendToRequest? {
    if (intent == null) return null
    if (intent.action == NewMessageShortcutActivity.ACTION_NEW_MESSAGE) return SendToRequest(null, null)
    if (intent.action == Intent.ACTION_SEND) {
        if (!intent.type.equals("text/plain", ignoreCase = true)) return null
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf(String::isNotBlank)
        return text?.let { SendToRequest(address = null, body = it) }
    }
    if (intent.action != Intent.ACTION_SENDTO) return null
    val data = intent.data ?: return null
    val scheme = data.scheme?.lowercase() ?: return null
    if (scheme !in SMS_SCHEMES) return null
    // "sms:+15551234?body=hi" is an opaque URI, so Uri.getQuery() is null and the query rides
    // along in the scheme-specific part; split it off by hand.
    // The ENCODED form: Uri.schemeSpecificPart is already percent-decoded, so decoding the pieces
    // again below would corrupt any body containing an escaped '&' or '%' - "%26" would become a
    // real '&' and split the query in the wrong place.
    val schemeSpecificPart = data.encodedSchemeSpecificPart.orEmpty()
    // Some senders write the hierarchical "sms://+15551234" form, which keeps the slashes here.
    val recipients = schemeSpecificPart.substringBefore('?').removePrefix("//")
    val query = schemeSpecificPart.substringAfter('?', "")
    // A multi-recipient link ("smsto:+1555,+1666") is legal; this app opens a 1:1 thread, so
    // only the first recipient is used. The part is percent-encoded ("%2B" for a leading plus).
    val address = Uri.decode(recipients.substringBefore(',')).trim().takeIf { it.isNotEmpty() }
    val body = (
        intent.getStringExtra(EXTRA_SMS_BODY)
            ?: intent.getStringExtra(Intent.EXTRA_TEXT)
            ?: bodyFromQuery(query)
        )?.takeIf { it.isNotBlank() }
    if (address == null && body == null) return null
    // Let the user pick a real destination when an external app prefilled a one-way sender ID.
    return SendToRequest(address?.takeIf { body == null || PhoneNumberNormalizer.supportsSmsReply(it) }, body)
}

private fun bodyFromQuery(query: String): String? = query
    .split('&')
    .firstOrNull { it.startsWith("$QUERY_BODY=", ignoreCase = true) }
    ?.substringAfter('=')
    ?.let { Uri.decode(it) }
