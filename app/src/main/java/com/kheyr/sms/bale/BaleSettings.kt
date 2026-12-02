package com.kheyr.sms.bale

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kheyr.sms.KheyrApplication
import com.kheyr.sms.R
import com.kheyr.sms.telephony.SimCard
import com.kheyr.sms.util.DigitNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BaleSettings(sims: List<SimCard>) {
    val app = LocalContext.current.applicationContext as KheyrApplication
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf<BaleConfig?>(null) }
    var deliveries by remember { mutableStateOf(emptyList<BaleDelivery>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var token by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<BaleRule?>(null) }
    var ruleDialog by remember { mutableStateOf(false) }

    fun update(change: ((BaleConfig) -> BaleConfig)? = null) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    val store = app.baleStore
                    val saved = if (change == null) store.config() else {
                        if (!app.preferences.baleSettingsCreated) app.preferences.baleSettingsCreated = true
                        store.edit(change)
                    }
                    saved to store.entries().sortedByDescending { it.updated }.take(8)
                }
                config = snapshot.first
                deliveries = snapshot.second
                error = false
                if (change != null) token = ""
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }
    }
    LaunchedEffect(Unit) { update() }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.bale_disclosure), style = MaterialTheme.typography.bodyMedium)
        if (error) {
            Text(stringResource(R.string.bale_storage_error))
            TextButton(onClick = { update() }, enabled = !busy) { Text(stringResource(R.string.bale_refresh)) }
        }
        val saved = config ?: return@Column
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.bale_enable), Modifier.weight(1f))
            Switch(checked = saved.enabled, enabled = !busy && (saved.enabled || saved.rules.any { it.enabled && (it.phone != null || saved.token.isNotBlank()) }),
                onCheckedChange = { enabled -> update { it.copy(enabled = enabled) } })
        }
        OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(if (saved.token.isEmpty()) R.string.bale_token else R.string.bale_replace_token)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = !busy && token.isNotBlank() && token.none(Char::isWhitespace),
                onClick = { val value = token.trim(); update { it.copy(token = value, enabled = false) } }) {
                Text(stringResource(R.string.bale_save_token))
            }
            if (saved.token.isNotEmpty()) TextButton(enabled = !busy, onClick = { update { it.copy(token = "", enabled = false) } }) {
                Text(stringResource(R.string.bale_forget_token))
            }
        }
        Text(stringResource(R.string.bale_rules), style = MaterialTheme.typography.titleMedium)
        saved.rules.forEach { rule ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (rule.phone == null) stringResource(R.string.bale_dest, rule.chatId.toString()) else stringResource(R.string.forward_phone_dest, rule.phone))
                    if (rule.phone != null) sims.find { it.subscriptionId == rule.subscriptionId }?.let { Text(it.displayName) }
                    if (rule.condition.sender.isNotBlank()) Text(stringResource(R.string.bale_sender_value, rule.condition.sender))
                    if (rule.condition.contains.isNotBlank()) Text(stringResource(R.string.bale_text_value, rule.condition.contains))
                }
                Switch(rule.enabled, { enabled ->
                    update { old -> old.copy(rules = old.rules.map { if (it.id == rule.id) it.copy(enabled = enabled) else it }) }
                }, enabled = !busy)
            }
            Row {
                TextButton(enabled = !busy, onClick = { editing = rule; ruleDialog = true }) { Text(stringResource(R.string.bale_edit)) }
                TextButton(enabled = !busy, onClick = { update { old -> old.copy(rules = old.rules.filterNot { it.id == rule.id }) } }) {
                    Text(stringResource(R.string.bale_delete))
                }
            }
            HorizontalDivider()
        }
        TextButton(enabled = !busy, onClick = { editing = null; ruleDialog = true }) { Text(stringResource(R.string.bale_add)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.bale_recent), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(enabled = !busy, onClick = { update() }) { Text(stringResource(R.string.bale_refresh)) }
        }
        if (deliveries.isEmpty()) Text(stringResource(R.string.bale_no_deliveries))
        deliveries.forEach { entry ->
            val label = when (entry.status) {
                BaleStatus.Queued -> R.string.bale_queued
                BaleStatus.Sending -> R.string.bale_sending
                BaleStatus.Delivered -> R.string.bale_sent
                BaleStatus.RateLimited -> R.string.bale_rate
                BaleStatus.Offline -> R.string.bale_offline
                BaleStatus.Rejected -> when (entry.errorCode) {
                    401 -> R.string.bale_bad_token
                    400, 403, 404 -> R.string.bale_bad_chat
                    else -> R.string.bale_rejected
                }
                BaleStatus.Unknown -> R.string.bale_unknown
                BaleStatus.Canceled -> R.string.bale_canceled
                BaleStatus.Missing -> R.string.bale_missing
                BaleStatus.SmsSubmitted -> R.string.forward_submitted
                BaleStatus.SmsUnavailable -> R.string.forward_sms_unavailable
                BaleStatus.LocalOnly -> R.string.forward_private_body
            }
            Text("${entry.phone ?: entry.chatId} · ${stringResource(label)}" + (if (entry.errorCode > 0) " (${entry.errorCode})" else ""),
                style = MaterialTheme.typography.bodySmall)
        }
    }
    if (ruleDialog) BaleRuleEditor(editing, sims, { ruleDialog = false }) { rule ->
        val previousId = editing?.id
        ruleDialog = false
        update { old -> old.copy(rules = old.rules.filterNot { it.id == previousId } + rule) }
    }
}

@Composable
private fun BaleRuleEditor(previous: BaleRule?, sims: List<SimCard>, dismiss: () -> Unit, save: (BaleRule) -> Unit) {
    var sender by remember { mutableStateOf(previous?.condition?.sender.orEmpty()) }
    var contains by remember { mutableStateOf(previous?.condition?.contains.orEmpty()) }
    var viaSms by remember { mutableStateOf(previous?.phone != null) }
    var chat by remember { mutableStateOf(previous?.chatId?.takeIf { it != 0L }?.toString().orEmpty()) }
    var phone by remember { mutableStateOf(previous?.phone.orEmpty()) }
    var subscription by remember { mutableStateOf(previous?.subscriptionId ?: sims.singleOrNull()?.subscriptionId) }
    val id = DigitNormalizer.toAsciiDigits(chat.trim()).toLongOrNull()?.takeUnless { it == 0L }
    val number = normalizedForwardPhone(phone)
    val validTarget = if (!viaSms) id != null else number != null && sims.any { it.subscriptionId == subscription }
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(R.string.bale_rule)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.bale_condition_hint), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(sender, { sender = it }, singleLine = true, label = { Text(stringResource(R.string.bale_sender)) })
                OutlinedTextField(contains, { contains = it }, singleLine = true, label = { Text(stringResource(R.string.bale_contains)) })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!viaSms, { viaSms = false }, { Text(stringResource(R.string.forward_via_bale)) })
                    FilterChip(viaSms, { viaSms = true }, { Text(stringResource(R.string.forward_via_sms)) })
                }
                if (!viaSms) {
                    OutlinedTextField(chat, { chat = it }, singleLine = true, label = { Text(stringResource(R.string.bale_chat)) },
                        supportingText = { Text(stringResource(R.string.bale_chat_hint)) })
                } else {
                    OutlinedTextField(phone, { phone = it }, singleLine = true, label = { Text(stringResource(R.string.forward_phone)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                    Text(stringResource(R.string.forward_sms_cost), style = MaterialTheme.typography.bodySmall)
                    if (sims.isEmpty()) Text(stringResource(R.string.forward_no_sim))
                    sims.forEach { sim ->
                        FilterChip(subscription == sim.subscriptionId, { subscription = sim.subscriptionId }, { Text(sim.displayName) })
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = validTarget && (sender.isNotBlank() || contains.isNotBlank()), onClick = {
            save(BaleRule(condition = ForwardingCondition(sender.trim(), contains.trim()), chatId = if (viaSms) 0 else id ?: return@TextButton,
                enabled = previous?.enabled ?: true, phone = if (viaSms) number else null, subscriptionId = if (viaSms) subscription else null))
        }) { Text(stringResource(R.string.bale_save)) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) } })
}
