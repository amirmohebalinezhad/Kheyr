package com.kheyr.sms.ui

import com.kheyr.sms.contacts.DeviceContact
import org.junit.Assert.assertEquals
import org.junit.Test

class StarredContactsTest {
    @Test
    fun keepsEveryFavoriteNumberAndSearchesWithinFavorites() {
        val work = DeviceContact(1, "Ali", "5551111", starred = true)
        val home = work.copy(phoneNumber = "5552222")
        val colleague = DeviceContact(2, "Alice", "5553333")
        val contacts = listOf(work, home, colleague)
        assertEquals(listOf(work, home), filterContacts(contacts, " ali ", starredOnly = true))
        assertEquals(listOf(home), filterContacts(contacts, "222", starredOnly = true))
        assertEquals(emptyList<DeviceContact>(), filterContacts(contacts, "333", starredOnly = true))
        assertEquals(contacts, filterContacts(contacts, "ali", starredOnly = false))
    }
}
