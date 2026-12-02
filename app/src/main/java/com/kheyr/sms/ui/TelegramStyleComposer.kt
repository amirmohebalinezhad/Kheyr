package com.kheyr.sms.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupProperties
import com.kheyr.sms.R
import com.kheyr.sms.conversation.MultipartSmsPlan
import com.kheyr.sms.telephony.SimCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TelegramStyleComposer(
    threadId: Long,
    body: String,
    recipient: String,
    confirmMultipart: Boolean,
    sendVia: Int?,
    sims: List<SimCard>,
    selectedSubscriptionId: Int?,
    sending: Boolean,
    error: ComposerError?,
    onBodyChange: (String) -> Unit,
    onInsertText: (String) -> Unit,
    onSimSelected: (Int) -> Unit,
    rememberedSendingSim: Int?,
    onRememberSim: (Int?) -> Unit,
    onSend: (ComposerSubmission?) -> Unit,
    onSchedule: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalKheyrDarkTheme.current
    val appLayoutDirection = LocalLayoutDirection.current
    val draftLayoutDirection = MessageTextDirection.resolveLayoutDirection(body, appLayoutDirection)
    val draftTextAlign = if (draftLayoutDirection == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
    val canSend = body.isNotBlank() && !sending
    val planState = remember(body, sendVia) { mutableStateOf<MultipartSmsPlan?>(null) }
    LaunchedEffect(body, sendVia) {
        planState.value = withContext(Dispatchers.Default) { MultipartSmsPlan.forDraft(body, sendVia) }
    }
    val smsPlan = planState.value
    val submission = ComposerSubmission(recipient, body, sendVia)
    var confirmationParts by remember(submission, sending, confirmMultipart) { mutableStateOf<Int?>(null) }
    val context = LocalContext.current
    val sendTap = {
        if (!confirmMultipart || sendVia == null) {
            onSend(if (confirmMultipart) submission else null)
        } else {
            val parts = (smsPlan ?: MultipartSmsPlan.forDraft(body, sendVia))?.segmentCount
            when {
                parts == null || parts < 1 -> android.widget.Toast.makeText(context, R.string.multipart_unavailable, android.widget.Toast.LENGTH_LONG).show()
                parts == 1 -> onSend(submission)
                else -> confirmationParts = parts
            }
        }
    }
    confirmationParts?.let { parts ->
        val sim = sims.firstOrNull { it.subscriptionId == sendVia }
        if (sim != null) {
            val simLabel = stringResource(R.string.last_sim_line, sim.slotIndex + 1, sim.displayName)
            AlertDialog(
                onDismissRequest = { confirmationParts = null },
                title = { Text(stringResource(R.string.multipart_confirm_title, parts)) },
                text = { Text(stringResource(R.string.multipart_confirm_body, recipient, simLabel, parts)) },
                dismissButton = { TextButton(onClick = { confirmationParts = null }) { Text(stringResource(R.string.multipart_return_to_edit)) } },
                confirmButton = {
                    TextButton(onClick = {
                        if (confirmationParts != null) {
                            confirmationParts = null
                            onSend(submission)
                        }
                    }) { Text(stringResource(R.string.multipart_confirm_send)) }
                },
            )
        }
    }
    val sendScale by animateFloatAsState(
        targetValue = if (canSend) 1f else 0.92f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "sendScale",
    )
    val sendColor by animateColorAsState(
        targetValue = if (canSend) scheme.primary else scheme.surfaceContainerHighest,
        label = "sendColor",
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(26.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = if (dark) 0.55f else 0.65f)),
        shadowElevation = if (dark) 0.dp else 9.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SimSelectorButton(
                    sims = sims,
                    selectedSubscriptionId = selectedSubscriptionId,
                    onSimSelected = onSimSelected,
                    rememberedSendingSim = rememberedSendingSim,
                    onRememberSim = onRememberSim,
                    enabled = !sending,
                )
                ComposerToolsButton(threadId = threadId, enabled = !sending, onInsert = onInsertText)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(scheme.surfaceContainerHigh.copy(alpha = 0.5f))
                        .padding(horizontal = 15.dp, vertical = 11.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (body.isEmpty()) {
                        Text(
                            text = "Message",
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
                        )
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides draftLayoutDirection) {
                        BasicTextField(
                            value = body,
                            onValueChange = onBodyChange,
                            modifier = Modifier.fillMaxWidth(),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = scheme.onSurface,
                                textAlign = draftTextAlign,
                                lineHeight = 22.sp,
                            ),
                            cursorBrush = SolidColor(scheme.primary),
                            maxLines = 5,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = sendColor,
                    contentColor = if (canSend) scheme.onPrimary else scheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .combinedClickable(enabled = canSend, role = Role.Button, onClick = sendTap,
                            onLongClickLabel = stringResource(R.string.schedule_sms), onLongClick = onSchedule)
                        .graphicsLayer {
                            scaleX = sendScale
                            scaleY = sendScale
                        },
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (sending) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = scheme.onPrimary,
                            )
                        } else {
                            Icon(
                                imageVector = KheyrIcons.Send,
                                contentDescription = "Send",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
            if (rememberedSendingSim != null && sims.none { it.subscriptionId == rememberedSendingSim } && sendVia == null) {
                Text(stringResource(R.string.conversation_sim_unavailable), color = scheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelSmall)
            }
            if (error != null) {
                Row(
                    modifier = Modifier.padding(start = 6.dp, top = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = null,
                        tint = scheme.error,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = stringResource(when (error) {
                            ComposerError.EmptyBody -> R.string.composer_error_empty
                            ComposerError.MissingSimSelection -> R.string.composer_error_sim
                            ComposerError.SendFailed -> R.string.composer_error_send
                        }),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.error,
                    )
                }
            } else if (smsPlan != null && smsPlan.showCounter) {
                Text(
                    text = smsPlan.unitsRemaining?.let { remaining ->
                        pluralStringResource(R.plurals.sms_part_counter_remaining, remaining, smsPlan.segmentCount, remaining)
                    } ?: stringResource(R.string.sms_part_counter, smsPlan.segmentCount),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 6.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

@Composable
private fun SimSelectorButton(
    sims: List<SimCard>,
    selectedSubscriptionId: Int?,
    onSimSelected: (Int) -> Unit,
    rememberedSendingSim: Int?,
    onRememberSim: (Int?) -> Unit,
    enabled: Boolean,
) {
    if (sims.isEmpty() && rememberedSendingSim == null) return

    var expanded by remember { mutableStateOf(false) }
    val activeLabel = if (selectedSubscriptionId == null || sims.none { it.subscriptionId == selectedSubscriptionId }) "?" else activeSimNumberLabel(sims, selectedSubscriptionId)
    val scheme = MaterialTheme.colorScheme

    Box {
        Surface(
            onClick = { expanded = true },
            enabled = enabled,
            shape = RoundedCornerShape(15.dp),
            color = scheme.primary.copy(alpha = 0.10f),
            contentColor = scheme.primary,
            modifier = Modifier.size(44.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = activeLabel,
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                    fontWeight = FontWeight.Bold,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "SIM",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.sp),
                        color = scheme.primary.copy(alpha = 0.8f),
                    )
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.conversation_sim_choose),
                        modifier = Modifier.size(9.dp), tint = scheme.primary.copy(alpha = 0.8f))
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(18.dp),
            containerColor = scheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 10.dp,
            properties = PopupProperties(focusable = true),
        ) {
            sims.forEach { sim ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                "SIM ${activeSimNumberLabel(listOf(sim), sim.subscriptionId)}",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                sim.displayName,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                            if (sim.subscriptionId == rememberedSendingSim) Text(stringResource(R.string.conversation_sim_marked),
                                style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    leadingIcon = {
                        Icon(KheyrIcons.Sim, contentDescription = null, modifier = Modifier.size(20.dp))
                    },
                    onClick = {
                        expanded = false
                        onSimSelected(sim.subscriptionId)
                    },
                )
            }
            val selected = sims.firstOrNull { it.subscriptionId == selectedSubscriptionId }
            if (selected != null && selected.subscriptionId != rememberedSendingSim) DropdownMenuItem(
                text = { Text(stringResource(R.string.conversation_sim_remember, selected.displayName)) },
                onClick = { expanded = false; onRememberSim(selected.subscriptionId) },
            )
            if (rememberedSendingSim != null) DropdownMenuItem(
                text = { Text(stringResource(R.string.conversation_sim_forget)) },
                onClick = { expanded = false; onRememberSim(null) },
            )
        }
    }
}

internal fun activeSimNumberLabel(sims: List<SimCard>, selectedSubscriptionId: Int?): String {
    val activeSim = sims.firstOrNull { it.subscriptionId == selectedSubscriptionId } ?: sims.firstOrNull()
    return activeSim?.let { (it.slotIndex + 1).toString() } ?: "SIM"
}
