package com.kheyr.sms.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kheyr.sms.R
import com.kheyr.sms.telephony.SimCard
import com.kheyr.sms.util.copySensitiveText
import kotlinx.coroutines.launch

@Composable
fun ConversationScreenContent(
    toolbarHeight: androidx.compose.ui.unit.Dp,
    concealVerificationBubbles: Boolean,
    screen: ConversationScreenModel,
    chatDates: com.kheyr.sms.util.ConversationDates,
    selectedMessageIds: Set<Long>,
    onMessageSelectionChange: (Set<Long>) -> Unit,
    onDeleteSelected: (Set<Long>) -> Unit,
    recipient: String,
    confirmMultipart: Boolean,
    sendVia: Int?,
    sims: List<SimCard>,
    darkTheme: Boolean,
    searchActive: Boolean,
    historyTargetId: Long?,
    firstUnreadAtOpen: Long?,
    datePickerOpen: Boolean,
    onDatePickerDismiss: () -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    matchingIds: List<Long>,
    onBodyChange: (String) -> Unit,
    onInsertText: (String) -> Unit,
    onSimSelected: (Int) -> Unit,
    rememberedSendingSim: Int?,
    onRememberSim: (Int?) -> Unit,
    onSend: (ComposerSubmission?) -> Unit,
    onSchedule: () -> Unit,
    onRetry: (Long) -> Unit,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val searchFocusRequester = remember { FocusRequester() }
    val highlightQuery = searchQuery.takeIf { searchActive && it.isNotBlank() }
    val categories = remember(screen.messages) { screen.messages.mapTo(linkedSetOf()) { it.category }.sorted() }
    var chosen by rememberSaveable(screen.threadId, historyTargetId) { mutableStateOf<ConversationCategory?>(null) }
    val category = chosen?.takeIf { categories.size > 1 && it in categories }
    val visibleMessages = remember(highlightQuery, matchingIds, screen.messages, category) {
        filterConversationRows(screen.messages, category, if (highlightQuery == null) null else matchingIds.toHashSet())
    }
    val timeline = remember(visibleMessages, chatDates) { ConversationTimeline.build(visibleMessages, chatDates) }
    val context = LocalContext.current
    val selectedRows = remember(visibleMessages, selectedMessageIds) { ConversationTimeline.selectedRows(visibleMessages, selectedMessageIds) }
    val selecting = selectedRows.isNotEmpty()
    var pendingDelete by remember(screen.threadId) { mutableStateOf<Set<Long>?>(null) }
    pendingDelete?.let { captured ->
        val stillSelected = captured == selectedMessageIds && selectedRows.size == captured.size
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(pluralStringResource(R.plurals.delete_selected_sms_count, captured.size, captured.size)) },
            text = { Text(stringResource(if (stillSelected) R.string.delete_selected_sms_explanation else R.string.delete_selected_sms_changed)) },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text(stringResource(android.R.string.cancel)) } },
            confirmButton = {
                TextButton(enabled = stillSelected, onClick = {
                    if (pendingDelete == captured && stillSelected) {
                        pendingDelete = null
                        onDeleteSelected(captured)
                    }
                }) { Text(stringResource(R.string.bulk_delete_forever), color = MaterialTheme.colorScheme.error) }
            },
        )
    }
    LaunchedEffect(selectedRows, selectedMessageIds) {
        if (selectedRows.size != selectedMessageIds.size) onMessageSelectionChange(selectedRows.mapTo(mutableSetOf()) { it.id })
    }
    val openingTarget = historyTargetId ?: firstUnreadAtOpen
    var pendingDateId by remember(screen.threadId) { mutableStateOf<Long?>(null) }
    var openingJumpDone by rememberSaveable(screen.threadId, openingTarget) { mutableStateOf(false) }
    var followLatest by rememberSaveable(screen.threadId, openingTarget) { mutableStateOf(openingTarget == null) }
    val visibleTail = ConversationTail.of(visibleMessages.lastOrNull())
    var seenThrough by rememberSaveable(screen.threadId, category) { mutableStateOf(ConversationTail.of(screen.messages.lastOrNull())) }
    val arrivals = remember(seenThrough, visibleMessages) { seenThrough?.arrivals(visibleMessages) ?: 0 }
    var selectedId by rememberSaveable(highlightQuery, category) { mutableStateOf<Long?>(null) }
    val matchIndex = remember(visibleMessages, selectedId) {
        if (selectedId == null) 0 else visibleMessages.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
    }
    val activeId = if (highlightQuery == null) null else visibleMessages.getOrNull(matchIndex)?.id
    val timelineIndex = remember(timeline, activeId) {
        if (activeId == null) -1 else ConversationTimeline.messageIndex(timeline, activeId)
    }
    val topInset = KheyrChromeInsets.shellTop(toolbarHeight)
    val canScrollForward by remember { derivedStateOf { listState.canScrollForward } }

    suspend fun moveToEnd(animate: Boolean) {
        if (timeline.isEmpty()) return
        if (animate) listState.animateScrollToItem(timeline.lastIndex) else listState.scrollToItem(timeline.lastIndex)
        // A single long SMS may be taller than the viewport.
        val lastSize = listState.layoutInfo.visibleItemsInfo.lastOrNull { it.index == timeline.lastIndex }?.size
        if (lastSize != null && listState.canScrollForward) listState.scrollBy(lastSize.toFloat())
    }

    LaunchedEffect(listState, searchActive, datePickerOpen, openingJumpDone, openingTarget, pendingDateId) {
        if (searchActive || datePickerOpen || pendingDateId != null || (openingTarget != null && !openingJumpDone)) return@LaunchedEffect
        var wasScrolling = false
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }.collect { (scrolling, moreBelow) ->
            // A layout pass after an append also sets canScrollForward. Only a scroll should detach the reader.
            if (scrolling || wasScrolling) followLatest = !moreBelow
            wasScrolling = scrolling
        }
    }

    LaunchedEffect(visibleTail, searchActive, datePickerOpen, openingJumpDone, openingTarget, pendingDateId) {
        if (visibleTail == null || searchActive || datePickerOpen || pendingDateId != null || (openingTarget != null && !openingJumpDone)) return@LaunchedEffect
        snapshotFlow {
            !listState.canScrollForward && listState.layoutInfo.visibleItemsInfo.lastOrNull()?.key == "msg:${visibleTail.id}"
        }.collect { reached ->
            if (reached) {
                followLatest = true
                seenThrough = visibleTail
            }
        }
    }

    LaunchedEffect(searchActive) {
        if (searchActive) searchFocusRequester.requestFocus()
    }

    LaunchedEffect(visibleTail, searchActive, datePickerOpen, openingTarget, pendingDateId, selecting) {
        if (timeline.isEmpty()) return@LaunchedEffect
        val targetId = pendingDateId ?: openingTarget?.takeUnless { openingJumpDone }
        when (arrivalScroll(selecting || searchActive || datePickerOpen, targetId != null, followLatest, listState.isScrollInProgress)) {
            ArrivalScroll.OpenTarget -> {
                val target = ConversationTimeline.messageIndex(timeline, checkNotNull(targetId))
                listState.scrollToItem(if (target >= 0) target else timeline.lastIndex)
                openingJumpDone = true
                pendingDateId = null
            }
            ArrivalScroll.FollowLatest -> moveToEnd(false)
            ArrivalScroll.KeepPosition -> Unit
        }
    }

    LaunchedEffect(highlightQuery, activeId, timelineIndex) {
        if (timelineIndex >= 0) listState.scrollToItem(timelineIndex)
    }

    if (datePickerOpen) {
        val dates = remember(timeline) { ConversationTimeline.dates(timeline) }
        ConversationDatePicker(dates, chatDates, onDatePickerDismiss) { target ->
            onDatePickerDismiss()
            followLatest = false
            if (searchActive) {
                if (highlightQuery != null) selectedId = target.messageId
                scope.launch { listState.scrollToItem(target.index) }
            } else pendingDateId = target.messageId
        }
    }

    KheyrScreenBackground {
        // One inset application for the whole pane: bottom = max(IME, navigation bar). The composer
        // used to apply its own imePadding while the window was in adjustPan, so the system panned
        // the screen and the composer lifted itself a second time (the empty band above the keyboard).
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
        ) {
            if (searchActive) {
                KheyrSearchField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = stringResource(R.string.conversation_search_action),
                    modifier = Modifier.padding(top = topInset, start = 12.dp, end = 12.dp, bottom = 8.dp),
                    focusRequester = searchFocusRequester,
                )
                if (activeId != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.search_match_position, matchIndex + 1, visibleMessages.size),
                            style = MaterialTheme.typography.labelMedium,
                        )
                        IconButton(
                            onClick = { selectedId = visibleMessages[matchIndex - 1].id },
                            enabled = matchIndex > 0,
                        ) {
                            Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.search_previous_match))
                        }
                        IconButton(
                            onClick = { selectedId = visibleMessages[matchIndex + 1].id },
                            enabled = matchIndex < visibleMessages.lastIndex,
                        ) {
                            Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.search_next_match))
                        }
                    }
                }
            }
            if (categories.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(top = if (searchActive) 0.dp else topInset)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KheyrFilterChip(stringResource(R.string.category_all), category == null, { chosen = null })
                    categories.forEach { option ->
                        KheyrFilterChip(stringResource(option.label), category == option, { chosen = option })
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                if (timeline.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        KheyrEmptyState(
                            icon = KheyrIcons.Chat,
                            title = if (searchActive && searchQuery.isNotBlank()) "No matches" else "Start the conversation",
                            message = if (searchActive && searchQuery.isNotBlank()) {
                                "No messages contain “$searchQuery”."
                            } else {
                                stringResource(R.string.conversation_empty_caption, screen.header.title)
                            },
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 14.dp,
                            end = 14.dp,
                            top = if (searchActive || categories.size > 1) 6.dp else topInset + 4.dp,
                            bottom = 10.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        items(
                            items = timeline,
                            key = { item ->
                                when (item) {
                                    is ConversationTimelineItem.Day -> "day:${item.date}"
                                    is ConversationTimelineItem.Message -> "msg:${item.row.id}"
                                }
                            },
                        ) { item ->
                            when (item) {
                                is ConversationTimelineItem.Day -> DaySeparator(item.label)
                                is ConversationTimelineItem.Message -> {
                                    if (item.row.id == firstUnreadAtOpen && highlightQuery == null) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            HorizontalDivider(Modifier.weight(1f))
                                            Text(stringResource(R.string.new_messages_separator), style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary)
                                            HorizontalDivider(Modifier.weight(1f))
                                        }
                                    }
                                    val activeMatch = item.row.id == activeId || (!searchActive && item.row.id == historyTargetId)
                                    Box(
                                        if (activeMatch && !selecting) Modifier
                                            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                            .semantics { selected = true }
                                        else Modifier,
                                    ) {
                                        ConversationBubbleRow(
                                            row = item.row,
                                            concealVerificationBubbles = concealVerificationBubbles,
                                            darkTheme = darkTheme,
                                            highlight = highlightQuery,
                                            onRetry = { onRetry(item.row.id) },
                                            selected = if (selecting) item.row.id in selectedMessageIds else null,
                                            onToggle = {
                                                val id = item.row.id
                                                onMessageSelectionChange(if (id in selectedMessageIds) selectedMessageIds - id else selectedMessageIds + id)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (canScrollForward && !searchActive) {
                    val latestLabel = if (arrivals == 0) stringResource(R.string.conversation_to_latest)
                        else androidx.compose.ui.res.pluralStringResource(R.plurals.conversation_new_arrivals, arrivals, arrivals)
                    Surface(
                        onClick = {
                            followLatest = true
                            scope.launch {
                                moveToEnd(true)
                            }
                        },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 18.dp, bottom = 12.dp)
                            .semantics(mergeDescendants = true) { contentDescription = latestLabel },
                    ) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (arrivals > 0) Text(java.text.NumberFormat.getIntegerInstance().format(arrivals), style = MaterialTheme.typography.labelLarge)
                            androidx.compose.material3.Icon(
                                imageVector = KheyrIcons.ArrowDown,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            if (selecting) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val count = selectedRows.size
                    Text(pluralStringResource(R.plurals.selected_message_count, count, count), Modifier.weight(1f))
                    TextButton(onClick = { onMessageSelectionChange(emptySet()) }) {
                        Text(stringResource(R.string.clear_selected_messages))
                    }
                    TextButton(onClick = {
                        copySensitiveText(context, selectedRows.joinToString("\n\n") { it.body }, context.getString(R.string.selected_message_clip))
                        onMessageSelectionChange(emptySet())
                    }) { Text(stringResource(R.string.copy_value)) }
                    IconButton(onClick = { pendingDelete = selectedRows.mapTo(mutableSetOf()) { it.id } }) {
                        Icon(Icons.Default.Delete, stringResource(R.string.delete_selected_sms), tint = MaterialTheme.colorScheme.error)
                    }
                }
            } else if (screen.header.hasDialableAddress) {
                TelegramStyleComposer(
                    threadId = screen.threadId,
                    onInsertText = onInsertText,
                    recipient = recipient,
                    confirmMultipart = confirmMultipart,
                    sendVia = sendVia,
                    body = screen.composer.body,
                    sims = sims,
                    selectedSubscriptionId = screen.composer.selectedSubscriptionId,
                    sending = screen.composer.sending,
                    error = screen.composer.error,
                    onBodyChange = onBodyChange,
                    onSimSelected = onSimSelected,
                    rememberedSendingSim = rememberedSendingSim,
                    onRememberSim = onRememberSim,
                    onSend = onSend,
                    onSchedule = onSchedule,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text(
                    text = stringResource(R.string.sender_read_only),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DaySeparator(label: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            ),
            modifier = Modifier.padding(vertical = 8.dp),
        ) {
            Text(
                text = label,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.3.sp),
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
