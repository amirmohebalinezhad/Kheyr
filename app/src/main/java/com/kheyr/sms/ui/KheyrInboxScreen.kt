package com.kheyr.sms.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kheyr.sms.data.SmsThread
import com.kheyr.sms.domain.ConversationOrder
import com.kheyr.sms.R
import com.kheyr.sms.search.HistoryPage
import com.kheyr.sms.telephony.SimCard

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ThreadFolderScreen(
    threads: List<SmsThread>,
    contactsAvailable: Boolean,
    folder: ThreadFolder,
    folderThreadCount: Int,
    hidePreviews: Boolean,
    unreadThreadCount: Int,
    needsReplyCount: Int,
    threadListFilter: ThreadListFilter,
    lastSim: Int?,
    onLastSimChange: (Int?) -> Unit,
    onThreadListFilterChange: (ThreadListFilter) -> Unit,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    sims: List<SimCard>,
    mapper: ThreadRowPresentationMapper,
    loading: Boolean,
    selectedThreadIds: Set<Long>,
    onThreadClick: (SmsThread) -> Unit,
    loadHistory: suspend (Set<Long>, String, Long, com.kheyr.sms.search.HistoryTimeBounds) -> HistoryPage,
    onHistoryClick: (SmsThread, Long) -> Unit,
    onThreadLongPress: (SmsThread) -> Unit,
    onSwipeArchive: (SmsThread) -> Unit,
    onCompose: () -> Unit,
    listState: LazyListState,
    searchFocusRequester: androidx.compose.ui.focus.FocusRequester,
    emptyTitle: String,
    emptyMessage: String,
    modifier: Modifier = Modifier,
    order: ConversationOrder = ConversationOrder.Latest,
    manualPinOrder: Boolean = false,
    labelFilter: @Composable () -> Unit = {},
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    showFab: Boolean = true,
    emptyActionLabel: String? = null,
    onEmptyAction: (() -> Unit)? = null,
    banner: @Composable () -> Unit = {},
    historyDates: com.kheyr.sms.search.HistoryDateRange = com.kheyr.sms.search.HistoryDateRange(),
    onHistoryDatesChange: (com.kheyr.sms.search.HistoryDateRange) -> Unit = {},
) {
    val topInset = KheyrChromeInsets.shellTop()
    val bottomInset = KheyrChromeInsets.bottomNav()
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val sections = remember(threads, folder, order, locale, manualPinOrder) {
        ThreadSectionBuilder.build(threads, folder, order = order, locale = locale, manualPinOrder = manualPinOrder)
    }
    val selectionMode = selectedThreadIds.isNotEmpty()
    val indicators = if (threads.isNotEmpty() && searchQuery.isBlank()) visibleDraftIndicators(listState, hidePreviews) else emptyMap()
    var searchFocused by remember { mutableStateOf(false) }

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(topInset))
            banner()
            KheyrSearchField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = "Search messages",
                modifier = Modifier.onFocusChanged { searchFocused = it.hasFocus }.padding(horizontal = 20.dp, vertical = 8.dp),
                focusRequester = searchFocusRequester,
            )
            if (searchQuery.isNotBlank()) HistoryDateFilter(historyDates, onHistoryDatesChange)
            val filters = remember(folder, contactsAvailable) { folder.listFilters(contactsAvailable) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                filters.forEach { filter ->
                    val count = if (folder == ThreadFolder.Spam || folder == ThreadFolder.Archived) {
                        when (filter) {
                            ThreadListFilter.All -> folderThreadCount
                            ThreadListFilter.Unread -> unreadThreadCount
                            ThreadListFilter.NeedsReply -> needsReplyCount
                            else -> null
                        }
                    } else null
                    KheyrFilterChip(
                        label = threadListFilterLabel(filter) + (count?.let { " ($it)" } ?: ""),
                        selected = threadListFilter == filter,
                        onClick = { onThreadListFilterChange(filter) },
                    )
                }
                if (sims.size > 1) {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        val chosen = sims.firstOrNull { it.subscriptionId == lastSim }
                        val value = chosen?.let { simFilterLabel(it) } ?: stringResource(R.string.last_sim_all)
                        KheyrFilterChip(stringResource(R.string.last_sim_filter, value), selected = chosen != null, onClick = { expanded = true })
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.last_sim_all)) }, onClick = {
                                onLastSimChange(null)
                                expanded = false
                            })
                            sims.forEach { sim ->
                                DropdownMenuItem(text = { Text(simFilterLabel(sim)) }, onClick = {
                                    onLastSimChange(sim.subscriptionId)
                                    expanded = false
                                })
                            }
                        }
                    }
                }
                labelFilter()
            }
            if (threadListFilter == ThreadListFilter.NeedsReply && threads.isNotEmpty()) {
                Text(
                    stringResource(R.string.needs_reply_description),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    fontSize = 13.sp,
                )
            }
            PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    when {
                        searchQuery.isNotBlank() && threads.isNotEmpty() -> InboxHistoryResults(
                            threads, searchQuery, loadHistory, selectedThreadIds, onThreadClick, onThreadLongPress, onHistoryClick,
                            hidePreviews = hidePreviews,
                            dates = historyDates,
                            onClear = { onSearchChange("") },
                        )
                        loading && threads.isEmpty() -> KheyrSkeletonList(
                            modifier = Modifier.padding(top = 10.dp),
                        )
                        threads.isEmpty() -> Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            contentAlignment = Alignment.Center,
                        ) {
                            KheyrEmptyState(
                                icon = if (folder == ThreadFolder.Spam) KheyrIcons.Shield else KheyrIcons.Chat,
                                title = emptyTitle,
                                message = emptyMessage,
                                actionLabel = emptyActionLabel,
                                onAction = onEmptyAction,
                            )
                        }
                        else -> LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(bottom = bottomInset + 84.dp),
                        ) {
                            sections.forEach { section ->
                                if (section.title.isNotEmpty()) stickyHeader(key = "section:${section.title}") {
                                    SectionLabel(section.title)
                                }
                                items(section.threads, key = { it.id }) { thread ->
                                    val row = remember(thread, folder, sims) { mapper.map(thread, folder, sims) }
                                    val timeLabel = remember(thread.lastMessageAt) { formatMessageTime(thread.lastMessageAt) }
                                    SwipeArchiveRow(
                                        enabled = !selectionMode && !searchFocused && searchQuery.isEmpty() && !thread.isSpam &&
                                            (folder == ThreadFolder.Inbox && !thread.isArchived || folder == ThreadFolder.Archived && thread.isArchived),
                                        archived = thread.isArchived,
                                        onSwipe = { onSwipeArchive(thread) },
                                        modifier = Modifier.animateItem(),
                                    ) {
                                        TelegramStyleThreadRow(
                                            title = row.title,
                                            preview = row.preview.takeUnless { hidePreviews },
                                            draft = indicators[thread.id],
                                            timeLabel = timeLabel,
                                            photoUri = thread.contactPhotoUri,
                                            unreadBadge = row.unreadBadge,
                                            showPinned = row.showPinned,
                                            showMuted = row.showMuted,
                                            simBadge = row.simBadge,
                                            showSpamBadge = row.showSpamBadge,
                                            onClick = { onThreadClick(thread) },
                                            onLongClick = { onThreadLongPress(thread) },
                                            selected = thread.id in selectedThreadIds,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (!selectionMode && folder != ThreadFolder.Archived) {
            AnimatedVisibility(
                visible = showFab,
                enter = fadeIn(tween(150)) + scaleIn(tween(170), initialScale = 0.82f),
                exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.82f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 22.dp, bottom = bottomInset + 14.dp),
            ) {
                KheyrComposeFab(onClick = onCompose)
            }
        }
    }
}

@Composable
private fun simFilterLabel(sim: SimCard): String = stringResource(R.string.last_sim_line, sim.slotIndex + 1, sim.displayName)

@Composable
private fun SectionLabel(title: String) {
    Surface(
        color = MaterialTheme.colorScheme.background.copy(alpha = 0.94f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = title.uppercase(),
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.3.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun KheyrComposeFab(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Transparent,
        contentColor = Color.White,
        modifier = modifier
            .size(58.dp)
            .shadow(elevation = 16.dp, shape = CircleShape, spotColor = MaterialTheme.colorScheme.primary),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KheyrGradients.Brand, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = KheyrIcons.Compose,
                contentDescription = "New message",
                modifier = Modifier.size(23.dp),
                tint = Color.White,
            )
        }
    }
}
