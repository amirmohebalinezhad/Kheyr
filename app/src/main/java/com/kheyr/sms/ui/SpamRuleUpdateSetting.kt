package com.kheyr.sms.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kheyr.sms.R
import com.kheyr.sms.domain.SpamRuleSet
import com.kheyr.sms.spam.CheckSpamRules
import com.kheyr.sms.spam.RuleCheckOutcome
import com.kheyr.sms.spam.SpamDownloadPolicy
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.worker.KheyrWorkerScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SpamRuleUpdateSetting(resumeSignal: Int, onRescan: () -> Unit) {
    val context = LocalContext.current
    val updater = remember(context) { CheckSpamRules(context) }
    val preferences = remember(context) { AppPreferences(context) }
    var policy by remember(preferences) { mutableStateOf(preferences.spamDownloadPolicy) }
    var choosePolicy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var pack by remember { mutableStateOf<SpamRuleSet?>(null) }
    var outcome by remember { mutableStateOf<RuleCheckOutcome?>(null) }
    var checking by remember { mutableStateOf(false) }
    LaunchedEffect(updater, resumeSignal) { pack = withContext(Dispatchers.IO) { updater.active() } }
    KheyrNavRow(
        icon = KheyrIcons.Shield,
        title = stringResource(R.string.spam_rescan_title),
        subtitle = stringResource(R.string.spam_rescan_subtitle),
        onClick = onRescan,
    )
    KheyrNavRow(KheyrIcons.Shield, stringResource(R.string.rule_download_policy),
        subtitle = stringResource(policy.label), onClick = { choosePolicy = true })
    if (choosePolicy) androidx.compose.material3.AlertDialog(
        onDismissRequest = { choosePolicy = false },
        title = { Text(stringResource(R.string.rule_download_policy)) },
        text = {
            Column {
                SpamDownloadPolicy.entries.forEach { option ->
                    KheyrRadioRow(stringResource(option.label), option == policy, onClick = {
                        preferences.spamDownloadPolicy = option
                        policy = option
                        KheyrWorkerScheduler.scheduleSpamRules(context)
                        choosePolicy = false
                    })
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosePolicy = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        pack?.let {
            Text(stringResource(R.string.rule_pack_version, it.version, it.rules.count { rule -> rule.enabled }),
                style = MaterialTheme.typography.bodyMedium)
        }
        TextButton(enabled = !checking, onClick = {
            checking = true
            outcome = null
            scope.launch {
                try {
                    outcome = withContext(Dispatchers.IO) { updater.check() }
                    pack = withContext(Dispatchers.IO) { updater.active() }
                } catch (_: java.io.IOException) {
                    outcome = RuleCheckOutcome.Unavailable
                } finally {
                    checking = false
                }
            }
        }) {
            Text(stringResource(if (checking) R.string.rule_pack_checking else R.string.rule_pack_check))
        }
        outcome?.let {
            val label = when (it) {
                RuleCheckOutcome.Updated -> R.string.rule_pack_updated
                RuleCheckOutcome.Current -> R.string.rule_pack_current
                RuleCheckOutcome.Unavailable -> R.string.rule_pack_unavailable
                RuleCheckOutcome.Invalid -> R.string.rule_pack_invalid
            }
            Text(stringResource(label), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

private val SpamDownloadPolicy.label: Int get() = when (this) {
    SpamDownloadPolicy.AnyConnection -> R.string.rule_download_connected
    SpamDownloadPolicy.Unmetered -> R.string.rule_download_unmetered
    SpamDownloadPolicy.Manual -> R.string.rule_download_manual
}
