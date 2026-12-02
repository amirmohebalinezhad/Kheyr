package com.kheyr.sms.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kheyr.sms.contacts.DeviceContact
import com.kheyr.sms.R
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContactsScreen(
    contacts: List<DeviceContact>,
    loading: Boolean,
    hasPermission: Boolean,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onRequestPermission: () -> Unit,
    onContactClick: (DeviceContact) -> Unit,
    onCompose: () -> Unit,
    listState: LazyListState,
) {
    val topInset = KheyrChromeInsets.shellTop()
    val bottomInset = KheyrChromeInsets.bottomNav()
    var starredOnly by rememberSaveable { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val sections = remember(contacts, locale, searchQuery, starredOnly) {
        contactSections(contacts, locale, searchQuery, starredOnly)
    }
    val personCount = sections.sumOf { it.contacts.size }
    var choosingId by rememberSaveable(hasPermission, searchQuery, starredOnly) { mutableStateOf<Long?>(null) }
    choosingId?.takeIf { hasPermission }?.let { id ->
        val person = sections.asSequence().flatMap { it.contacts.asSequence() }.firstOrNull { it.primary.id == id }
        if (person != null) {
            ContactNumberChooser(person, onDismiss = { choosingId = null }) { line ->
                choosingId = null
                onContactClick(line)
            }
        } else androidx.compose.runtime.LaunchedEffect(id) { choosingId = null }
    }
    val scope = rememberCoroutineScope()
    var showLetters by rememberSaveable { mutableStateOf(false) }
    if (showLetters && sections.size > 1 && hasPermission) {
        AlertDialog(
            onDismissRequest = { showLetters = false },
            title = { Text(stringResource(R.string.contact_jump_letter)) },
            text = {
                LazyVerticalGrid(GridCells.Adaptive(60.dp), Modifier.heightIn(max = 320.dp)) {
                    items(sections, key = { it.letter }) { section ->
                        TextButton(onClick = {
                            showLetters = false
                            scope.launch { listState.scrollToItem(section.headerIndex) }
                        }) { Text(section.letter) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLetters = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }

    when {
        !hasPermission -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topInset),
                contentAlignment = Alignment.Center,
            ) {
                KheyrEmptyState(
                    icon = KheyrIcons.Contacts,
                    title = "Bring your people in",
                    message = "Allow contacts access to see who is already on this phone and start a conversation in one tap.",
                    actionLabel = "Grant contacts access",
                    onAction = onRequestPermission,
                )
            }
        }
        loading && contacts.isEmpty() -> {
            Column(Modifier.padding(top = topInset)) { KheyrSkeletonList() }
        }
        contacts.isEmpty() -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topInset),
                contentAlignment = Alignment.Center,
            ) {
                KheyrEmptyState(
                    icon = KheyrIcons.Contacts,
                    title = "No contacts found",
                    message = "Contacts with a phone number will appear here. You can still text any number directly.",
                    actionLabel = "New message",
                    onAction = onCompose,
                )
            }
        }
        else -> {
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.height(topInset))
                KheyrSearchField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = "Search contacts",
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KheyrFilterChip(stringResource(R.string.contacts_filter_all), !starredOnly, { starredOnly = false })
                    KheyrFilterChip(stringResource(R.string.contacts_filter_starred), starredOnly, { starredOnly = true })
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = androidx.compose.ui.res.pluralStringResource(R.plurals.contact_count, personCount, personCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (sections.size > 1) TextButton(onClick = { showLetters = true }) {
                        Text(stringResource(R.string.contact_jump_letter))
                    }
                }
                if (sections.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        KheyrEmptyState(
                            icon = KheyrIcons.Contacts,
                            title = if (starredOnly && searchQuery.isBlank()) stringResource(R.string.contacts_no_starred) else "No matches",
                            message = if (starredOnly && searchQuery.isBlank()) {
                                stringResource(R.string.contacts_starred_hint)
                            } else {
                                "No contacts match “$searchQuery”."
                            },
                            actionLabel = if (starredOnly) stringResource(R.string.contacts_filter_all) else null,
                            onAction = if (starredOnly) ({ starredOnly = false }) else null,
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = bottomInset),
                    ) {
                        sections.forEach { (letter, sectionContacts) ->
                            stickyHeader(key = "letter:$letter") {
                                LetterHeader(letter)
                            }
                            items(sectionContacts, key = { it.primary.id }) { person ->
                                val contact = person.primary
                                val count = person.numbers.size
                                TelegramStyleContactRow(
                                    displayName = contact.displayName,
                                    phoneNumber = if (count == 1) contact.phoneNumber else
                                        androidx.compose.ui.res.pluralStringResource(R.plurals.contact_number_summary, count, person.matchingNumber.phoneNumber, count),
                                    photoUri = contact.photoUri,
                                    onClick = { if (count == 1) onContactClick(contact) else choosingId = contact.id },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactNumberChooser(person: ContactPerson, onDismiss: () -> Unit, onSelect: (DeviceContact) -> Unit) {
    val resources = LocalContext.current.resources
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.choose_number_for_contact, person.primary.displayName)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(person.numbers, key = { it.phoneNumber }) { line ->
                    val type = line.phoneType?.let { android.provider.ContactsContract.CommonDataKinds.Phone.getTypeLabel(resources, it, line.customPhoneLabel) }
                    TextButton(onClick = { onSelect(line) }, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(line.phoneNumber, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
                            val label = listOfNotNull(type?.toString()?.takeIf(String::isNotBlank),
                                if (line.defaultNumber) stringResource(R.string.contact_default_number) else null).joinToString(" · ")
                            if (label.isNotBlank()) Text(label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun LetterHeader(letter: String) {
    Surface(
        color = MaterialTheme.colorScheme.background.copy(alpha = 0.94f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = letter,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 4.dp),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.3.sp, fontSize = 11.sp),
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun NewMessageScreen(
    contacts: List<DeviceContact>,
    loadRecentAddresses: (suspend () -> List<String>)?,
    loading: Boolean,
    hasPermission: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onRequestPermission: () -> Unit,
    onRecipientSelected: (NewMessageRecipient) -> Unit,
    onNavigateBack: () -> Unit,
) {
    val topInset = KheyrChromeInsets.shellTop()
    val bottomInset = KheyrChromeInsets.bottomNav()
    var recent by remember(loadRecentAddresses) { mutableStateOf(emptyList<String>()) }
    androidx.compose.runtime.LaunchedEffect(loadRecentAddresses) {
        if (loadRecentAddresses != null) {
            try { recent = loadRecentAddresses() }
            catch (_: android.database.sqlite.SQLiteException) { /* Manual and contact entry remain available. */ }
        }
    }
    val model = remember(contacts, recent, hasPermission, loadRecentAddresses) {
        NewMessageViewModel(if (hasPermission) contacts else emptyList(), if (loadRecentAddresses != null) recent else emptyList())
    }
    val state = remember(model, query) { model.stateFor(query) }

    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(topInset))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KheyrIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                onClick = onNavigateBack,
            )
            Spacer(Modifier.size(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "New message",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "To a contact or a phone number",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        KheyrSearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = "Name or phone number",
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        if (!hasPermission) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Search your address book by allowing contacts access, or type a number below.",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                KheyrPrimaryButton(
                    text = "Allow",
                    onClick = onRequestPermission,
                    modifier = Modifier.width(96.dp),
                )
            }
        }
        state.manualAddress?.let { address ->
            Surface(
                onClick = { model.manualRecipient(query)?.let(onRecipientSelected) },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    KheyrIconTile(icon = KheyrIcons.Chat, size = 40.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text("Send a message", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(
                        KheyrIcons.Send,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        when {
            loading && contacts.isEmpty() && state.recent.isEmpty() -> KheyrSkeletonList(modifier = Modifier.padding(top = 8.dp))
            state.matches.isEmpty() && state.recent.isEmpty() && state.manualAddress == null -> Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                KheyrEmptyState(
                    icon = KheyrIcons.Chat,
                    title = if (query.isBlank()) "Who do you want to text?" else "No matches",
                    message = if (query.isBlank()) {
                        "Type a name or a phone number to begin."
                    } else {
                        "No contact matches “$query”. Keep typing to send to a number instead."
                    },
                )
            }
            else -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(top = 6.dp, bottom = bottomInset),
            ) {
                if (state.recent.isNotEmpty()) {
                    item(key = "recents-header") { KheyrSectionHeader(stringResource(R.string.recent_recipients)) }
                    items(state.recent, key = { "recent:${it.address}" }) { recipient ->
                        TelegramStyleContactRow(
                            displayName = recipient.displayName, phoneNumber = recipient.address, photoUri = recipient.photoUri,
                            onClick = { onRecipientSelected(recipient) },
                        )
                    }
                }
                if (state.matches.isNotEmpty()) {
                    item(key = "contacts-header") {
                        KheyrSectionHeader("Contacts")
                    }
                    items(state.matches, key = { "${it.id}:${it.phoneNumber}" }) { contact ->
                        TelegramStyleContactRow(
                            displayName = contact.displayName,
                            phoneNumber = contact.phoneNumber,
                            photoUri = contact.photoUri,
                            onClick = { onRecipientSelected(model.recipientFor(contact)) },
                        )
                    }
                }
            }
        }
    }
}
