package com.kheyr.sms.ui

import com.kheyr.sms.contacts.DeviceContact
import com.kheyr.sms.contacts.ContactSearchQuery
import com.kheyr.sms.contacts.PhoneNumberNormalizer

internal fun filterContacts(contacts: List<DeviceContact>, searchQuery: String, starredOnly: Boolean): List<DeviceContact> {
    return filterContacts(contacts, ContactSearchQuery(searchQuery), starredOnly)
}

private fun filterContacts(contacts: List<DeviceContact>, query: ContactSearchQuery, starredOnly: Boolean): List<DeviceContact> {
    if (!starredOnly && query.text.isEmpty()) return contacts
    return contacts.filter { contact ->
        (!starredOnly || contact.starred) && query.matches(contact.displayName, contact.phoneNumber)
    }
}

data class NewMessageRecipient(
    val displayName: String,
    val address: String,
    val photoUri: android.net.Uri? = null,
)

data class NewMessageUiState(
    val query: String = "",
    val matches: List<DeviceContact> = emptyList(),
    val manualAddress: String? = null,
    val recent: List<NewMessageRecipient> = emptyList(),
)

class NewMessageViewModel(
    private val allContacts: List<DeviceContact> = emptyList(),
    recentSentAddresses: List<String> = emptyList(),
) {
    private val recent = recentSentAddresses.asSequence()
        .filter(PhoneNumberNormalizer::supportsSmsReply)
        .map(PhoneNumberNormalizer::normalize)
        .distinctBy(PhoneNumberNormalizer::matchKey)
        .take(5)
        .map { address ->
            val contact = allContacts.firstOrNull { PhoneNumberNormalizer.matches(it.phoneNumber, address) }
            NewMessageRecipient(contact?.displayName ?: address, address, contact?.photoUri)
        }.toList()

    fun stateFor(query: String): NewMessageUiState {
        val search = ContactSearchQuery(query)
        val shown = recent.filter { search.matches(it.displayName, it.address) }
        val shownKeys = shown.mapTo(mutableSetOf()) { PhoneNumberNormalizer.matchKey(it.address) }
        return NewMessageUiState(
            query = query,
            matches = filterContacts(allContacts, search, starredOnly = false).filterNot {
                PhoneNumberNormalizer.matchKey(it.phoneNumber) in shownKeys
            },
            manualAddress = PhoneNumberNormalizer.dialableAddress(search.text),
            recent = shown,
        )
    }

    fun recipientFor(contact: DeviceContact): NewMessageRecipient = NewMessageRecipient(
        displayName = contact.displayName,
        address = PhoneNumberNormalizer.normalize(contact.phoneNumber).ifBlank { contact.phoneNumber.trim() },
        photoUri = contact.photoUri,
    )

    fun manualRecipient(query: String): NewMessageRecipient? = PhoneNumberNormalizer.dialableAddress(query)?.let { address ->
        NewMessageRecipient(displayName = address, address = address)
    }
}
