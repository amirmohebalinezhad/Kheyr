package com.kheyr.sms.contacts

import android.content.Intent
import android.database.MatrixCursor
import android.provider.ContactsContract.CommonDataKinds.Phone
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PickedContactPhoneTest {
    @Test fun pickerTargetsPhoneRowsAndReadsOnlyOneChosenNumber() {
        assertEquals(Intent.ACTION_PICK, pickContactPhoneIntent().action)
        assertEquals(Phone.CONTENT_TYPE, pickContactPhoneIntent().type)
        MatrixCursor(arrayOf(Phone.NUMBER)).use { cursor ->
            assertEquals(null, singlePickedPhone(cursor))
            cursor.addRow(arrayOf("+۹۸ (۰۲۱) ۰۰۱۲"))
            assertEquals("+۹۸ (۰۲۱) ۰۰۱۲", singlePickedPhone(cursor))
            cursor.addRow(arrayOf("555"))
            assertEquals(null, singlePickedPhone(cursor))
        }
    }
}
