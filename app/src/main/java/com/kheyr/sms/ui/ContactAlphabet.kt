package com.kheyr.sms.ui

import com.kheyr.sms.contacts.DeviceContact
import com.kheyr.sms.contacts.PhoneNumberNormalizer
import java.text.Collator
import java.util.Locale

internal data class ContactPerson(val numbers: List<DeviceContact>, val matchingNumber: DeviceContact) {
    val primary get() = numbers.first()
}

internal data class ContactSection(val letter: String, val contacts: List<ContactPerson>, val headerIndex: Int)

internal fun contactSections(contacts: List<DeviceContact>, locale: Locale, query: String = "", starredOnly: Boolean = false): List<ContactSection> {
    val collator = Collator.getInstance(locale)
    fun sectionKey(contact: ContactPerson): String {
        val name = contact.primary.displayName.trimStart()
        if (name.isEmpty()) return "#"
        val codePoint = name.codePointAt(0)
        if (!Character.isLetter(codePoint)) return "#"
        val initial = String(Character.toChars(codePoint)).uppercase(locale)
        return if (locale.language == "fa") initial.replace('ي', 'ی').replace('ك', 'ک') else initial
    }
    val matches = filterContacts(contacts, query, starredOnly = false).groupBy { it.id }
    val people = contacts.groupBy { it.id }.mapNotNull { (id, lines) ->
        val matching = matches[id] ?: return@mapNotNull null
        if (starredOnly && lines.none { it.starred }) return@mapNotNull null
        val numbers = lines.sortedByDescending { it.defaultNumber }.distinctBy {
            if (PhoneNumberNormalizer.supportsSmsReply(it.phoneNumber)) PhoneNumberNormalizer.normalize(it.phoneNumber) else it.phoneNumber
        }
        ContactPerson(numbers, if (query.isBlank()) numbers.first() else matching.first())
    }
    val sorted = people.sortedWith { a, b ->
        collator.compare(a.primary.displayName.trimStart(), b.primary.displayName.trimStart()).takeIf { it != 0 }
            ?: a.primary.id.compareTo(b.primary.id)
    }
    val groups = sorted.groupBy(::sectionKey)
    val ordered = groups.keys.filter { it != "#" }.sortedWith(collator)
    var index = 0
    return (if ("#" in groups) ordered + "#" else ordered).map { letter ->
        val rows = groups.getValue(letter)
        ContactSection(letter, rows, index).also { index += rows.size + 1 }
    }
}
