package com.kheyr.sms.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.conversation.highlightRanges
import com.kheyr.sms.data.SmsThread
import com.kheyr.sms.search.HistoryMessage
import com.kheyr.sms.search.HistoryPage
import com.kheyr.sms.search.HistoryDateRange
import com.kheyr.sms.util.PersianTextNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
internal fun InboxHistoryResults(
    threads: List<SmsThread>,
    query: String,
    load: suspend (Set<Long>, String, Long, com.kheyr.sms.search.HistoryTimeBounds) -> HistoryPage,
    selectedThreadIds: Set<Long>,
    onThreadClick: (SmsThread) -> Unit,
    onLongPress: (SmsThread) -> Unit,
    onMessageClick: (SmsThread, Long) -> Unit,
    onClear: () -> Unit,
    hidePreviews: Boolean,
    dates: HistoryDateRange,
) {
    val byId = remember(threads) { threads.associateBy { it.id } }
    val zone = java.time.ZoneId.systemDefault()
    val bounds = remember(dates, zone) { dates.bounds(zone) }
    val senders = remember(threads, query, dates.active) {
        val needle = PersianTextNormalizer.normalize(query.trim())
        if (needle.isBlank() || dates.active) emptyList() else threads.filter {
            PersianTextNormalizer.normalize(it.displayName).contains(needle, ignoreCase = true) ||
                PersianTextNormalizer.normalize(it.address).contains(needle, ignoreCase = true)
        }
    }
    key(query, threads, bounds) {
        var matches by remember { mutableStateOf(emptyList<HistoryMessage>()) }
        var before by remember { mutableLongStateOf(Long.MAX_VALUE) }
        var next by remember { mutableStateOf<Long?>(null) }
        var loading by remember { mutableStateOf(true) }
        var failed by remember { mutableStateOf(false) }
        var retry by remember { mutableIntStateOf(0) }
        LaunchedEffect(before, retry) {
            loading = true
            failed = false
            if (before == Long.MAX_VALUE) delay(200)
            try {
                val page = load(byId.keys, query, before, bounds)
                matches = matches + page.messages
                next = page.beforeNext
                loading = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: android.database.sqlite.SQLiteException) {
                loading = false
                failed = true
            }
        }
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (senders.isEmpty() && matches.isEmpty() && !loading && !failed) {
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                KheyrEmptyState(
                    icon = KheyrIcons.Chat,
                    title = stringResource(R.string.history_no_matches),
                    message = stringResource(R.string.history_no_results_for, query),
                    actionLabel = stringResource(R.string.history_clear),
                    onAction = onClear,
                )
            }
        } else {
            val state = rememberLazyListState()
            val indicators = if (senders.isNotEmpty()) visibleDraftIndicators(state, hidePreviews) else emptyMap()
            LazyColumn(state = state, contentPadding = PaddingValues(bottom = KheyrChromeInsets.bottomNav() + 84.dp)) {
                if (senders.isNotEmpty()) item { KheyrSectionHeader(stringResource(R.string.history_conversations)) }
                items(senders, key = { "sender:${it.id}" }) { thread ->
                    SearchHitRow(thread, thread.lastMessage.takeUnless { hidePreviews }, formatMessageTime(thread.lastMessageAt), thread.id in selectedThreadIds,
                        { onThreadClick(thread) }, { onLongPress(thread) }, draft = indicators[thread.id])
                }
                if (matches.isNotEmpty()) item { KheyrSectionHeader(stringResource(R.string.history_messages)) }
                items(matches, key = { "hit:${it.id}" }) { hit ->
                    val thread = byId.getValue(hit.threadId)
                    val snippet = if (hidePreviews) null else remember(hit, query) { historySnippet(hit.body, query) }
                    SearchHitRow(thread, snippet, formatMessageTime(hit.timestamp), thread.id in selectedThreadIds,
                        { onMessageClick(thread, hit.id) }, { onLongPress(thread) })
                }
                if (failed || (!loading && next != null)) item {
                    if (failed) Text(stringResource(R.string.history_error), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { if (failed) retry++ else next?.let { before = it } }) {
                        Text(stringResource(if (failed) R.string.history_retry else R.string.history_more))
                    }
                }
            }
        }
    }
}

internal fun historySnippet(body: String, query: String): String {
    val start = highlightRanges(body, query).firstOrNull()?.first ?: 0
    // Keep the actual match visible in the single-line preview of a long or multi-line message.
    val previousLine = if (start > 0) body.lastIndexOf('\n', start - 1) + 1 else 0
    var from = maxOf(previousLine, start - 15, 0)
    if (from > 0 && body[from].isLowSurrogate()) from--
    return (if (from > 0) "…" else "") + body.substring(from).replace('\n', ' ')
}

@Composable
private fun SearchHitRow(thread: SmsThread, preview: String?, date: String, selected: Boolean, click: () -> Unit, longPress: () -> Unit,
                         draft: com.kheyr.sms.conversation.DraftIndicator? = null) {
    TelegramStyleThreadRow(
        title = thread.displayName.ifBlank { thread.address }, preview = preview, timeLabel = date, draft = draft,
        photoUri = thread.contactPhotoUri, unreadBadge = null, showPinned = false, showMuted = false,
        simBadge = null, showSpamBadge = false, onClick = click, onLongClick = longPress, selected = selected,
    )
}
