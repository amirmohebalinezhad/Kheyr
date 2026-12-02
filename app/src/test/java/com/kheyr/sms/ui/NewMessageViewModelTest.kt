package com.kheyr.sms.ui

import com.kheyr.sms.contacts.DeviceContact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewMessageViewModelTest {
    @Test fun persianNameVariantsFindTheSamePersonInContactsNewMessageAndRecentRecipients() {
        val name = "عَلي‌رضا   كاظِمـي"
        val contact = DeviceContact(1, name, "۰۹۱۲-۳۴۵-۶۷۸۹", starred = true)
        val work = contact.copy(phoneNumber = "1234")
        val contacts = listOf(contact, work, DeviceContact(2, "مهدی کاظمی", "9876"))
        val manual = NewMessageViewModel(contacts)
        val recent = NewMessageViewModel(contacts, listOf("+98 912-345-6789"))
        for (query in listOf("علی رضا کاظمی", "کاظِمی عَلی", "علیرضا", "رضا   کاظ", "علی‌رضا")) {
            assertEquals(listOf(contact, work), filterContacts(contacts, query, true))
            assertEquals(listOf(contact, work), manual.stateFor(query).matches)
            assertEquals(NewMessageRecipient(name, "+989123456789"), recent.stateFor(query).recent.single())
            assertEquals(listOf(work), recent.stateFor(query).matches)
        }
        assertEquals(emptyList<DeviceContact>(), manual.stateFor("َِ").matches)
        assertEquals(emptyList<DeviceContact>(), manual.stateFor("کاظمی مینا").matches)
    }

    @Test fun aJoinedStoredNameAlsoMatchesHalfSpacesAndReorderedPartialNameTokens() {
        val contact = DeviceContact(3, "علیرضا محمدی", "0912")
        assertEquals(listOf(contact), filterContacts(listOf(contact), "علي‌رضا", false))
        assertEquals(listOf(contact), filterContacts(listOf(contact), "محم رِضا", false))
    }

    @Test fun recentRecipientsAreDeduplicatedNamedAndSearchableWithoutLosingTheirActualAddress() {
        val contact = DeviceContact(1, "Ali", "۰۹۱۲-۳۴۵-۶۷۸۹")
        val picker = NewMessageViewModel(listOf(contact), listOf("BANK", "+98 912-345-6789", "09123456789", "۱۲۳۴", "91+123456"))
        val initial = picker.stateFor("")
        assertEquals(listOf("Ali", "1234"), initial.recent.map { it.displayName })
        assertEquals("+989123456789", initial.recent.first().address)
        assertEquals(emptyList<DeviceContact>(), initial.matches)
        assertEquals(listOf("+989123456789", "1234"), picker.stateFor("٢٣").recent.map { it.address })
        assertEquals(listOf("Ali"), picker.stateFor("ali").recent.map { it.displayName })
    }

    private val contacts = listOf(
        DeviceContact(id = 1, displayName = "Alice Adams", phoneNumber = "+1 (555) 123-4567"),
        DeviceContact(id = 2, displayName = "Bob Baker", phoneNumber = "555-765-4321"),
    )

    @Test
    fun filtersContactsByNameAndPhoneNumber() {
        val viewModel = NewMessageViewModel(contacts)

        assertEquals(listOf("Alice Adams"), viewModel.stateFor("ali").matches.map { it.displayName })
        assertEquals(listOf("Bob Baker"), viewModel.stateFor("7654").matches.map { it.displayName })
    }

    @Test
    fun acceptsManualNumberWhenValidEnough() {
        val viewModel = NewMessageViewModel(contacts)

        assertEquals("+15551234567", viewModel.manualRecipient("+1 (555) 123-4567")?.address)
        assertNull(viewModel.manualRecipient("555"))
    }

    @Test
    fun localizedNumbersMatchAcrossFormatsInBothContactLists() {
        val local = DeviceContact(1, "Home", "۰۹۱۲-۳۴۵-۶۷۸۹", starred = true)
        val picker = NewMessageViewModel(listOf(local))
        assertEquals(listOf(local), picker.stateFor("+98 (912) 345-6789").matches)
        assertEquals(listOf(local), filterContacts(listOf(local), "٣٤٥٦", starredOnly = true))
        assertEquals("09123456789", picker.recipientFor(local).address)
        assertEquals("+989123456789", picker.manualRecipient("+۹۸ (٩١٢) ۳۴۵-۶۷۸۹")?.address)
    }

    @Test
    fun rejectsMalformedManualInputWithoutHidingAlphanumericSendersFromSearch() {
        val sender = DeviceContact(1, "Bank", "BANK1234567")
        val picker = NewMessageViewModel(listOf(sender))
        assertEquals(listOf(sender), picker.stateFor("bank123").matches)
        for (invalid in listOf("BANK1234567", "0912+3456789", "++989123456789", "0912/3456789", "0912(3456789")) {
            assertNull(picker.manualRecipient(invalid))
        }
    }
}
