package com.kheyr.sms.contacts

import android.content.ContentResolver
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone

internal fun pickContactPhoneIntent() = Intent(Intent.ACTION_PICK).apply { type = Phone.CONTENT_TYPE }

internal fun readPickedContactPhone(resolver: ContentResolver, uri: Uri?): String? {
    if (uri?.scheme != ContentResolver.SCHEME_CONTENT || uri.authority?.substringAfterLast('@') != ContactsContract.AUTHORITY ||
        uri.lastPathSegment?.toLongOrNull() == null) return null
    return try {
        resolver.query(uri, arrayOf(Phone.NUMBER), null, null, null)?.use(::singlePickedPhone)
    } catch (_: RuntimeException) {
        // The temporary read grant or the selected data row may have disappeared.
        null
    }
}

internal fun singlePickedPhone(cursor: Cursor): String? {
    if (!cursor.moveToFirst() || !cursor.isLast) return null
    val column = cursor.getColumnIndex(Phone.NUMBER)
    return if (column < 0 || cursor.isNull(column)) null else cursor.getString(column).takeIf { it.isNotBlank() }
}
