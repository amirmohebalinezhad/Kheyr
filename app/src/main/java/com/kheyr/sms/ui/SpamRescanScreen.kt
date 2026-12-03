package com.kheyr.sms.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.spam.SpamRescanAssessment
import com.kheyr.sms.spam.SpamRescanFinding
import com.kheyr.sms.spam.SpamRescanPreview
import com.kheyr.sms.spam.SpamRescanSort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Preview-and-confirm screen for [com.kheyr.sms.spam.SpamRuleRescan].
 *
 * Every candidate starts selected, as requested: the common case is "the new rule pack found
 * exactly the spam I wanted gone", so confirming should be one tap. Tapping a row or the select-all
 * control opts individual messages out. Nothing is written until the confirm button runs, so Back
 * leaves the inbox untouched.
 */
@Composable
internal fun SpamRescanScreen(
    load: suspend () -> SpamRescanPreview,
    apply: suspend (List<SpamRescanAssessment>, Set<Long>) -> Int,
    onApplied: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val topInset = KheyrChromeInsets.shellTop()
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<SpamRescanPreview?>(null) }
    var sort by remember { mutableStateOf(SpamRescanSort.Newest) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var sortOpen by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    var applyFailed by remember { mutableStateOf(false) }

    LaunchedEffect(reload) {
        loading = true
        failed = false
        applyFailed = false
        try {
            val result = load()
            preview = result
            // Default to every candidate, as requested. A reload replaces the set so a message that
            // no longer qualifies cannot stay silently selected.
            selected = result.spam.mapTo(mutableSetOf()) { it.message.messageId }
            // There is nothing to confirm when no candidate is spam, but the rules did run: record
            // the verdicts now so the same messages are not scanned again on the next visit.
            if (result.spam.isEmpty() && result.assessments.isNotEmpty()) {
                apply(result.assessments, emptySet())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }

    val result = preview
    val ordered = remember(result, sort) { result?.ordered(sort).orEmpty() }
    val allSelected = ordered.isNotEmpty() && ordered.all { it.message.messageId in selected }

    if (sortOpen) {
        AlertDialog(
            onDismissRequest = { sortOpen = false },
            title = { Text(stringResource(R.string.spam_rescan_sort)) },
            text = {
                Column {
                    SpamRescanSort.entries.forEach { option ->
                        KheyrRadioRow(
                            title = spamRescanSortLabel(option),
                            selected = option == sort,
                            onClick = {
                                sort = option
                                sortOpen = false
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { sortOpen = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }

    if (loading) {
        Box(
            modifier = Modifier.fillMaxSize().padding(top = topInset),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                CircularProgressIndicator()
                Text(stringResource(R.string.spam_rescan_checking), style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }

    if (failed) {
        Box(
            modifier = Modifier.fillMaxSize().padding(top = topInset),
            contentAlignment = Alignment.Center,
        ) {
            KheyrEmptyState(
                icon = KheyrIcons.Shield,
                title = stringResource(R.string.spam_rescan_failed_title),
                message = stringResource(R.string.spam_rescan_load_failed),
                actionLabel = stringResource(R.string.spam_rescan_retry),
                onAction = { reload++ },
            )
        }
        return
    }

    if (result == null || result.spam.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize().padding(top = topInset),
            contentAlignment = Alignment.Center,
        ) {
            KheyrEmptyState(
                icon = KheyrIcons.Shield,
                title = stringResource(R.string.spam_rescan_empty_title),
                message = if (result?.scanned == 0) {
                    stringResource(R.string.spam_rescan_empty_nothing_to_scan)
                } else {
                    pluralStringResource(R.plurals.spam_rescan_empty_no_spam, result?.scanned ?: 0, result?.scanned ?: 0)
                },
                actionLabel = stringResource(R.string.spam_rescan_back),
                onAction = onBack,
            )
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(top = topInset + 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(key = "summary") {
                KheyrCard(Modifier.padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            stringResource(R.string.spam_rescan_active_rules, result.ruleVersion),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            pluralStringResource(R.plurals.spam_rescan_scanned, result.scanned, result.scanned),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            pluralStringResource(R.plurals.spam_rescan_found, result.spam.size, result.spam.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            stringResource(R.string.spam_rescan_thread_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item(key = "sort") {
                KheyrCard(Modifier.padding(horizontal = 16.dp)) {
                    KheyrNavRow(
                        icon = Icons.AutoMirrored.Filled.List,
                        title = stringResource(R.string.spam_rescan_sort),
                        subtitle = spamRescanSortLabel(sort),
                        onClick = { sortOpen = true },
                    )
                }
            }
            item(key = "selection") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = allSelected,
                            role = Role.Checkbox,
                            onValueChange = {
                                selected = if (it) ordered.mapTo(mutableSetOf()) { finding -> finding.message.messageId } else emptySet()
                            },
                        )
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Checkbox(checked = allSelected, onCheckedChange = null)
                    Text(
                        stringResource(R.string.spam_rescan_select_all),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        pluralStringResource(R.plurals.spam_rescan_selected, selected.size, selected.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            items(ordered, key = { it.message.messageId }) { finding ->
                SpamRescanRow(
                    finding = finding,
                    selected = finding.message.messageId in selected,
                    onToggle = {
                        val id = finding.message.messageId
                        selected = if (id in selected) selected - id else selected + id
                    },
                )
            }
        }
        SpamRescanConfirmBar(
            selectedCount = selected.size,
            applying = applying,
            failed = applyFailed,
            onConfirm = {
                if (applying) return@SpamRescanConfirmBar
                val chosen = ordered.filter { it.message.messageId in selected }
                val threads = chosen.mapTo(mutableSetOf()) { it.message.threadId }
                if (threads.isEmpty()) return@SpamRescanConfirmBar
                scope.launch {
                    applying = true
                    applyFailed = false
                    try {
                        val moved = apply(result.assessments, threads)
                        onApplied(moved)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        applyFailed = true
                    } finally {
                        applying = false
                    }
                }
            },
        )
    }
}

@Composable
private fun SpamRescanRow(
    finding: SpamRescanFinding,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    val message = finding.message
    val relativeDate = remember(message.timestamp) {
        DateUtils.getRelativeTimeSpanString(
            message.timestamp.toEpochMilli(),
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
        ).toString()
    }
    KheyrCard(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() }),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Checkbox(checked = selected, onCheckedChange = null)
            ContactAvatar(displayName = message.displayName, photoUri = null, size = 38.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    message.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    message.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Text(
                        stringResource(R.string.spam_rescan_score, finding.score.total),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    relativeDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    message.previousRuleVersion?.let { stringResource(R.string.spam_rescan_previous_rules, it) }
                        ?: stringResource(R.string.spam_rescan_never_checked),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SpamRescanConfirmBar(
    selectedCount: Int,
    applying: Boolean,
    failed: Boolean,
    onConfirm: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (failed) {
                Text(
                    stringResource(R.string.spam_rescan_apply_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                pluralStringResource(R.plurals.spam_rescan_selected, selectedCount, selectedCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            KheyrPrimaryButton(
                text = stringResource(R.string.spam_rescan_confirm),
                onClick = onConfirm,
                enabled = selectedCount > 0,
                loading = applying,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun spamRescanSortLabel(sort: SpamRescanSort): String = stringResource(
    when (sort) {
        SpamRescanSort.Newest -> R.string.spam_rescan_sort_newest
        SpamRescanSort.HighestScore -> R.string.spam_rescan_sort_highest
        SpamRescanSort.LowestScore -> R.string.spam_rescan_sort_lowest
    },
)
