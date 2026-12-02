package com.kheyr.sms.ui

import com.kheyr.sms.contacts.DeviceContact
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class ContactAlphabetTest {
    @Test fun groupsByContactIdPreservesEveryLineOnSearchAndPrefersTheDefaultStoredNumber() {
        val mobile = DeviceContact(1, "Ali", "+۹۸ ۹۱۲ ۱۲۳۴", defaultNumber = true)
        val work = DeviceContact(1, "Ali", "021-0007", starred = true)
        val duplicateMobile = mobile.copy(phoneNumber = "+989121234", defaultNumber = false)
        val otherAli = DeviceContact(2, "Ali", "5550007")
        val mary = DeviceContact(3, "Mary", "0111")
        val contacts = listOf(otherAli, work, duplicateMobile, mary, mobile)
        val sections = contactSections(contacts, Locale.ENGLISH)
        assertEquals(listOf(1L, 2L), sections.first().contacts.map { it.primary.id })
        assertEquals(3, sections.last().headerIndex)
        val selected = contactSections(contacts, Locale.ENGLISH, "۰۰۰۷", starredOnly = true).single().contacts.single()
        assertEquals(listOf(mobile, work), selected.numbers)
        assertEquals(work, selected.matchingNumber)
    }

    @Test fun localizedGroupsPointToVisibleStickyHeaders() {
        val names = listOf("یاس", "00912", "ياسر", "مریم", "  ", "کیانا", "كیان")
        val contacts = names.mapIndexed { i, name -> DeviceContact(i.toLong(), name, "0$i") }
        val groups = contactSections(contacts, Locale.forLanguageTag("fa"))
        assertEquals(2, groups.single { it.letter == "ی" }.contacts.size)
        assertEquals(2, groups.single { it.letter == "ک" }.contacts.size)
        assertEquals("#", groups.last().letter)
        assertEquals(contacts.size, groups.sumOf { it.contacts.size })
        groups.forEachIndexed { index, section ->
            assertEquals(groups.take(index).sumOf { it.contacts.size + 1 }, section.headerIndex)
        }
    }
}
