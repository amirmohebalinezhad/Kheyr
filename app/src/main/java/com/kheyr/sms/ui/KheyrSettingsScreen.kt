package com.kheyr.sms.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.os.Build
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.kheyr.sms.settings.SettingsTopic
import com.kheyr.sms.BuildConfig
import com.kheyr.sms.R
import com.kheyr.sms.api.ApiConfig
import com.kheyr.sms.data.SpamFolderSummary
import kotlinx.coroutines.flow.Flow
import com.kheyr.sms.preferences.BlockedSenderEntry
import com.kheyr.sms.settings.NotificationContentMode
import com.kheyr.sms.settings.NotificationSettings
import com.kheyr.sms.settings.SettingsCategory
import com.kheyr.sms.settings.ThemePreference
import com.kheyr.sms.settings.UnknownSenderNotificationMode
import com.kheyr.sms.telephony.SimCard
import com.kheyr.sms.util.ChatCalendar
import kotlin.math.roundToInt

@Composable
internal fun SettingsListScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    onCategoryClick: (SettingsCategory, SettingsTopic?) -> Unit,
) {
    val topInset = KheyrChromeInsets.shellTop()
    val bottomInset = KheyrChromeInsets.bottomNav()
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val matches = remember(query) { SettingsTopic.search(query, Build.VERSION.SDK_INT >= 33) }
    val sections = listOf(
        context.getString(R.string.settings_title_alerts) to listOf(SettingsCategory.Notifications, SettingsCategory.UnknownSenders),
        context.getString(R.string.settings_section_safety) to listOf(SettingsCategory.SpamProtection, SettingsCategory.PrivacySecurity),
        context.getString(R.string.settings_section_messaging) to listOf(SettingsCategory.DualSim, SettingsCategory.BaleForwarding),
        context.getString(R.string.settings_section_cloud) to listOf(SettingsCategory.Sync, SettingsCategory.DesktopDevices),
        androidx.compose.ui.res.stringResource(R.string.app_language_personalization) to listOf(SettingsCategory.Appearance),
        context.getString(R.string.settings_section_about) to listOf(SettingsCategory.About),
    )

    LazyColumn(
        contentPadding = PaddingValues(top = topInset + 4.dp, bottom = bottomInset + 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "settings-search") {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text(context.getString(R.string.settings_search)) },
                singleLine = true,
                trailingIcon = if (query.isEmpty()) null else ({
                    TextButton(onClick = { onQueryChange("") }) { Text(context.getString(R.string.settings_search_clear)) }
                }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (query.isNotBlank()) {
            if (matches.isEmpty()) item {
                Text(context.getString(R.string.settings_search_empty),
                    Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
            }
            items(matches.size, key = { "match:" + matches[it].name }) { index ->
                val topic = matches[index]
                KheyrNavRow(
                    icon = settingsIcon(topic.category),
                    title = topic.title(locale),
                    subtitle = settingsTitle(topic.category),
                    tint = settingsTint(topic.category),
                    onClick = { onCategoryClick(topic.category, topic) },
                )
            }
            return@LazyColumn
        }
        sections.forEach { (title, categories) ->
            item(key = "section:$title") {
                KheyrSectionHeader(title)
            }
            item(key = "card:$title") {
                KheyrCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    categories.forEachIndexed { index, category ->
                        if (index > 0) KheyrMenuDivider()
                        KheyrNavRow(
                            icon = settingsIcon(category),
                            title = settingsTitle(category),
                            subtitle = settingsCategoryDescription(category),
                            tint = settingsTint(category),
                            onClick = { onCategoryClick(category, null) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingsDetailScreen(
    category: SettingsCategory,
    searchTopic: SettingsTopic?,
    onOpenStorageThread: (Long) -> Unit,
    notificationSettings: NotificationSettings,
    resumeSignal: Int,
    themePreference: ThemePreference,
    syncEnabled: Boolean,
    plaintextSyncEnabled: Boolean,
    onPlaintextSyncChange: (Boolean) -> Unit,
    backupUnmeteredOnly: Boolean,
    onBackupUnmeteredOnlyChange: (Boolean) -> Unit,
    signedIn: Boolean,
    defaultSub: Int?,
    askForSendingSim: Boolean,
    confirmMultipartSms: Boolean,
    undoSendEnabled: Boolean,
    onUndoSendChange: (Boolean) -> Unit,
    onConfirmMultipartChange: (Boolean) -> Unit,
    sims: List<SimCard>,
    directMessagesEnabled: Boolean,
    screenPrivacy: Boolean,
    reviewMessageLinks: Boolean,
    onReviewLinksChange: (Boolean) -> Unit,
    hideInboxPreviews: Boolean,
    concealVerificationBubbles: Boolean,
    onConcealVerificationChange: (Boolean) -> Unit,
    onHideInboxPreviewsChange: (Boolean) -> Unit,
    onScreenPrivacyChange: (Boolean) -> Unit,
    blockedSenders: List<BlockedSenderEntry>,
    onUnblockSender: (String) -> Unit,
    spamAutoDeleteDays: Int,
    loadCleanupPreview: (Int) -> Flow<com.kheyr.sms.data.SpamCleanupPreview>,
    loadSpamSummary: () -> Flow<SpamFolderSummary>,
    onReviewSpam: () -> Unit,
    onRescanSpam: () -> Unit,
    onNotificationChange: (NotificationSettings) -> Unit,
    onThemeChange: (ThemePreference) -> Unit,
    onMessageTextSizeChange: (Int) -> Unit,
    onCompactInboxChange: (Boolean) -> Unit,
    chatCalendar: ChatCalendar,
    onChatCalendarChange: (ChatCalendar) -> Unit,
    onSyncChange: (Boolean) -> Unit,
    onDefaultSimChange: (Int?) -> Unit,
    onDirectMessagesChange: (Boolean) -> Unit,
    onSpamAutoDeleteChange: (Int) -> Unit,
    onDeleteCloudData: () -> Unit,
    onExportCloudData: () -> Unit,
) {
    val topInset = KheyrChromeInsets.shellTop()
    val context = LocalContext.current
    val scroll = rememberScrollState()
    val jump: @Composable (SettingsTopic) -> Unit = { topic ->
        if (searchTopic == topic) key(topic) { SettingsSearchAnchor(scroll, topInset) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(top = topInset + 4.dp)
            .padding(bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DetailHeader(category = category)
        when (category) {
            SettingsCategory.BaleForwarding -> com.kheyr.sms.bale.BaleSettings(sims)
            SettingsCategory.Notifications -> {
                jump(SettingsTopic.Previews)
                SettingsGroup("Message previews") {
                    NotificationContentMode.entries.forEach { mode ->
                        KheyrRadioRow(
                            title = notificationContentLabel(mode),
                            subtitle = notificationContentDescription(mode),
                            selected = notificationSettings.contentMode == mode,
                            onClick = { onNotificationChange(notificationSettings.copy(contentMode = mode)) },
                        )
                    }
                }
                jump(SettingsTopic.Alerts)
                SettingsGroup("Alerts") {
                    KheyrSwitchRow(
                        title = context.getString(R.string.hide_sms_lock_screen),
                        subtitle = context.getString(R.string.hide_sms_lock_screen_summary),
                        checked = notificationSettings.hideOnLockScreen,
                        onCheckedChange = { onNotificationChange(notificationSettings.copy(hideOnLockScreen = it)) },
                        icon = KheyrIcons.Shield,
                    )
                    KheyrSwitchRow(
                        title = "Vibrate",
                        subtitle = "Vibrate when a message arrives",
                        checked = notificationSettings.vibrate,
                        onCheckedChange = { onNotificationChange(notificationSettings.copy(vibrate = it)) },
                        icon = KheyrIcons.Bell,
                    )
                    SystemMessageNotificationRow(resumeSignal)
                }
                jump(SettingsTopic.QuietHours)
                SettingsGroup(context.getString(R.string.quiet_hours_title)) {
                    QuietHoursSetting(notificationSettings.quietHours) {
                        onNotificationChange(notificationSettings.copy(quietHours = it))
                    }
                }
            }
            SettingsCategory.UnknownSenders -> {
                InfoNote(
                    icon = KheyrIcons.Help,
                    text = "Choose how Kheyr behaves when a number outside your contacts sends a message.",
                )
                jump(SettingsTopic.UnknownSenders)
                SettingsGroup("Unknown sender alerts") {
                    UnknownSenderNotificationMode.entries.forEach { mode ->
                        KheyrRadioRow(
                            title = unknownSenderLabel(mode),
                            subtitle = unknownSenderDescription(mode),
                            selected = notificationSettings.unknownSenderMode == mode,
                            onClick = { onNotificationChange(notificationSettings.copy(unknownSenderMode = mode)) },
                        )
                    }
                }
            }
            SettingsCategory.SpamProtection -> {
                val summary = remember(resumeSignal) { loadSpamSummary() }.collectAsState(initial = null).value
                jump(SettingsTopic.SpamReview)
                SettingsGroup(context.getString(R.string.spam_folder_summary)) {
                    KheyrNavRow(
                        icon = KheyrIcons.Shield,
                        title = context.getString(R.string.review_spam_folder),
                        subtitle = summary?.let {
                            context.getString(R.string.spam_folder_stats, it.conversations, it.received, it.lastSevenDays)
                        },
                        onClick = onReviewSpam,
                    )
                }
                InfoNote(
                    icon = KheyrIcons.Shield,
                    text = "Spam rules are downloaded from Kheyr and still protect you offline. Flagged messages move to the Spam folder.",
                )
                jump(SettingsTopic.SpamRules)
                SpamRuleUpdateSetting(resumeSignal, onRescanSpam)
                jump(SettingsTopic.SpamCleanup)
                SettingsGroup(context.getString(R.string.spam_cleanup_title)) {
                    SpamRetentionSetting(spamAutoDeleteDays, loadCleanupPreview, onSpamAutoDeleteChange, resumeSignal)
                }
            }
            SettingsCategory.DualSim -> {
                jump(SettingsTopic.SendingOptions)
                SettingsGroup(context.getString(R.string.sms_sending_options)) {
                    KheyrSwitchRow(
                        title = context.getString(R.string.undo_send_title),
                        subtitle = context.getString(R.string.undo_send_explanation),
                        checked = undoSendEnabled, onCheckedChange = onUndoSendChange, icon = KheyrIcons.Send,
                    )
                    KheyrSwitchRow(
                        title = context.getString(R.string.confirm_multipart),
                        subtitle = context.getString(R.string.confirm_multipart_explanation),
                        checked = confirmMultipartSms,
                        onCheckedChange = onConfirmMultipartChange,
                        icon = KheyrIcons.Send,
                    )
                }
                jump(SettingsTopic.SendSim)
                if (sims.isEmpty()) {
                    InfoNote(
                        icon = KheyrIcons.Sim,
                        text = "No SIM cards detected yet. Once a SIM is active you can choose which one sends new messages.",
                    )
                } else {
                    SettingsGroup("Default sending SIM") {
                        if (sims.size > 1) {
                            KheyrRadioRow(
                                title = context.getString(R.string.sim_ask_title),
                                subtitle = context.getString(R.string.sim_ask_description),
                                icon = KheyrIcons.Sim,
                                selected = askForSendingSim,
                                onClick = { onDefaultSimChange(null) },
                            )
                        }
                        sims.forEach { sim ->
                            KheyrRadioRow(
                                title = "SIM ${sim.slotIndex + 1} · ${sim.displayName}",
                                subtitle = if (!askForSendingSim && defaultSub == sim.subscriptionId) "Used for new messages" else "Tap to make default",
                                icon = KheyrIcons.Sim,
                                selected = !askForSendingSim && defaultSub == sim.subscriptionId,
                                onClick = { onDefaultSimChange(sim.subscriptionId) },
                            )
                        }
                    }
                }
            }
            SettingsCategory.Sync -> {
                jump(SettingsTopic.BackupPolicy)
                SettingsGroup("Encrypted backup") {
                    KheyrSwitchRow(
                        title = "Enable sync",
                        subtitle = "Back up messages with end-to-end encryption",
                        checked = syncEnabled && signedIn,
                        onCheckedChange = onSyncChange,
                        enabled = signedIn,
                        icon = KheyrIcons.Cloud,
                    )
                    KheyrSwitchRow(
                        title = context.getString(R.string.sync_plaintext_title),
                        subtitle = context.getString(R.string.sync_plaintext_subtitle),
                        checked = plaintextSyncEnabled,
                        onCheckedChange = onPlaintextSyncChange,
                        enabled = signedIn && syncEnabled,
                        icon = KheyrIcons.Cloud,
                    )
                    if (plaintextSyncEnabled) {
                        InfoNote(
                            icon = Icons.Default.Warning,
                            text = context.getString(R.string.sync_plaintext_warning),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                    KheyrSwitchRow(
                        title = context.getString(R.string.backup_unmetered_only),
                        subtitle = context.getString(R.string.backup_unmetered_description),
                        checked = backupUnmeteredOnly,
                        onCheckedChange = onBackupUnmeteredOnlyChange,
                        icon = KheyrIcons.Cloud,
                    )
                }
                jump(SettingsTopic.BackupProgress)
                if (!signedIn) {
                    InfoNote(
                        icon = Icons.Default.Warning,
                        text = "Sign in first — there is nowhere to upload your backup until this phone is linked to an account.",
                        tint = MaterialTheme.colorScheme.error,
                    )
                } else {
                    BackupProgress()
                    ManualBackupButton(syncEnabled, backupUnmeteredOnly)
                }
                InfoNote(
                    icon = Icons.Default.Info,
                    text = "Sync endpoint: ${ApiConfig.baseUrl}",
                )
            }
            SettingsCategory.DesktopDevices -> {
                InfoNote(
                    icon = KheyrIcons.Monitor,
                    text = "Pair a desktop from the Chats menu to read and send SMS from your computer. Each paired device can be revoked at any time.",
                )
            }
            SettingsCategory.PrivacySecurity -> {
                jump(SettingsTopic.Storage)
                MessageStorageSetting(onOpenStorageThread)
                SettingsGroup("Conversations") {
                    jump(SettingsTopic.Blocked)
                    BlockedSendersSetting(blockedSenders, onUnblockSender)
                    jump(SettingsTopic.Verification)
                    KheyrSwitchRow(
                        title = context.getString(R.string.verification_veil_title),
                        subtitle = context.getString(R.string.verification_veil_scope),
                        checked = concealVerificationBubbles,
                        onCheckedChange = onConcealVerificationChange,
                        icon = KheyrIcons.Shield,
                    )
                    jump(SettingsTopic.ReviewLinks)
                    KheyrSwitchRow(
                        title = context.getString(R.string.review_links),
                        subtitle = context.getString(R.string.review_links_explanation),
                        checked = reviewMessageLinks,
                        onCheckedChange = onReviewLinksChange,
                        icon = KheyrIcons.Shield,
                    )
                    jump(SettingsTopic.Screenshots)
                    KheyrSwitchRow(
                        title = context.getString(R.string.screen_privacy_title),
                        subtitle = context.getString(R.string.screen_privacy_description),
                        checked = screenPrivacy,
                        onCheckedChange = onScreenPrivacyChange,
                        icon = Icons.Default.Lock,
                    )
                    jump(SettingsTopic.InboxPreviews)
                    KheyrSwitchRow(
                        title = context.getString(R.string.inbox_privacy_title),
                        subtitle = context.getString(R.string.inbox_privacy_description),
                        checked = hideInboxPreviews,
                        onCheckedChange = onHideInboxPreviewsChange,
                        icon = KheyrIcons.Chat,
                    )
                    jump(SettingsTopic.DirectMessages)
                    KheyrSwitchRow(
                        title = "Direct messages",
                        subtitle = "Let Kheyr users message you without a phone number",
                        checked = directMessagesEnabled,
                        onCheckedChange = onDirectMessagesChange,
                        icon = KheyrIcons.Chat,
                    )
                }
                jump(SettingsTopic.CloudData)
                SettingsGroup("Your cloud data") {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Export or permanently erase everything Kheyr has stored for this account.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = onExportCloudData,
                            enabled = signedIn,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(KheyrIcons.Cloud, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(context.getString(if (signedIn) R.string.save_cloud_export else R.string.sign_in_for_export))
                        }
                        Button(
                            onClick = onDeleteCloudData,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Delete cloud data")
                        }
                    }
                }
            }
            SettingsCategory.Appearance -> {
                jump(SettingsTopic.Language)
                if (android.os.Build.VERSION.SDK_INT >= 33) AppLanguageSetting()
                jump(SettingsTopic.Calendar)
                SettingsGroup(context.getString(R.string.chat_calendar_title)) {
                    for (calendar in ChatCalendar.entries) {
                        val name = if (calendar == ChatCalendar.Persian) R.string.chat_calendar_persian else R.string.chat_calendar_gregorian
                        KheyrRadioRow(context.getString(name), selected = chatCalendar == calendar, onClick = { onChatCalendarChange(calendar) })
                    }
                }
                jump(SettingsTopic.Density)
                SettingsGroup(context.getString(R.string.compact_inbox_list)) {
                    KheyrSwitchRow(
                        title = context.getString(R.string.compact_inbox_title),
                        subtitle = context.getString(R.string.compact_inbox_explanation),
                        checked = LocalCompactInbox.current,
                        onCheckedChange = onCompactInboxChange,
                        icon = KheyrIcons.Chat,
                    )
                    TelegramStyleThreadRow(
                        title = context.getString(R.string.compact_inbox_sample_name),
                        preview = if (hideInboxPreviews) null else context.getString(R.string.compact_inbox_sample_message),
                        timeLabel = context.getString(R.string.compact_inbox_sample_time),
                        photoUri = null, unreadBadge = null, showPinned = false, showMuted = false,
                        simBadge = null, showSpamBadge = false, onClick = null, onLongClick = null,
                    )
                }
                InfoNote(
                    icon = KheyrIcons.Sun,
                    text = "Pick a theme. System follows your phone's light or dark setting.",
                )
                jump(SettingsTopic.Theme)
                SettingsGroup("Theme") {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ThemePreference.entries.forEach { preference ->
                            KheyrThemeOption(
                                preference = preference,
                                selected = themePreference == preference,
                                onClick = { onThemeChange(preference) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                jump(SettingsTopic.Font)
                SettingsGroup(context.getString(R.string.message_text_size_title)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(context.getString(R.string.message_text_size_sample), style = messageReadingStyle())
                        Slider(
                            value = LocalMessageTextSize.current.toFloat(),
                            onValueChange = { onMessageTextSizeChange(it.roundToInt()) },
                            valueRange = 14f..24f,
                            steps = 4,
                            modifier = Modifier.semantics {
                                contentDescription = context.getString(R.string.message_text_size_title)
                            },
                        )
                    }
                }
            }
            SettingsCategory.About -> {
                KheyrCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        KheyrMark(size = 64.dp)
                        Text(
                            text = "Kheyr",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Version ${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "A calmer inbox: modern SMS with spam filtering, encrypted sync, and desktop relay.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                SettingsGroup("Legal") {
                    KheyrNavRow(
                        icon = Icons.Default.Lock,
                        title = "Privacy policy",
                        subtitle = PRIVACY_POLICY_URL,
                        onClick = {
                            context.safeStartActivity(android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(PRIVACY_POLICY_URL),
                            ))
                        },
                    )
                }
            }
        }
    }
}

/** Capture the initial screen position once so subsequent manual scrolling remains free. */
@Composable
private fun SettingsSearchAnchor(scroll: ScrollState, topInset: Dp) {
    val insetPx = with(LocalDensity.current) { topInset.toPx() }
    var target by remember { mutableStateOf<Int?>(null) }
    Spacer(Modifier.onGloballyPositioned { position ->
        if (target == null) target = (position.positionInRoot().y + scroll.value - insetPx).roundToInt()
    })
    LaunchedEffect(target) { target?.let { scroll.scrollTo(it.coerceIn(0, scroll.maxValue)) } }
}

@Composable
private fun DetailHeader(category: SettingsCategory) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        KheyrIconTile(icon = settingsIcon(category), tint = settingsTint(category), size = 52.dp)
        Text(
            text = settingsCategoryDescription(category),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    KheyrSectionHeader(title)
    KheyrCard(modifier = Modifier.padding(horizontal = 16.dp)) {
        content()
    }
}

@Composable
private fun InfoNote(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable private fun settingsTitle(category: SettingsCategory): String = when (category) {
    SettingsCategory.BaleForwarding -> androidx.compose.ui.res.stringResource(com.kheyr.sms.R.string.bale_title)
    SettingsCategory.Notifications -> androidx.compose.ui.res.stringResource(R.string.settings_title_alerts)
    SettingsCategory.UnknownSenders -> androidx.compose.ui.res.stringResource(R.string.settings_title_unknown)
    SettingsCategory.SpamProtection -> androidx.compose.ui.res.stringResource(R.string.settings_title_spam)
    SettingsCategory.DualSim -> androidx.compose.ui.res.stringResource(R.string.settings_title_sim)
    SettingsCategory.Sync -> androidx.compose.ui.res.stringResource(R.string.settings_title_sync)
    SettingsCategory.DesktopDevices -> androidx.compose.ui.res.stringResource(R.string.settings_title_desktop)
    SettingsCategory.PrivacySecurity -> androidx.compose.ui.res.stringResource(R.string.settings_title_privacy)
    SettingsCategory.Appearance -> androidx.compose.ui.res.stringResource(R.string.app_language_appearance)
    SettingsCategory.About -> androidx.compose.ui.res.stringResource(R.string.settings_title_about)
}

@Composable internal fun settingsDisplayTitle(category: SettingsCategory): String = settingsTitle(category)

@Composable private fun settingsCategoryDescription(category: SettingsCategory): String = when (category) {
    SettingsCategory.BaleForwarding -> androidx.compose.ui.res.stringResource(com.kheyr.sms.R.string.bale_description)
    SettingsCategory.Notifications -> androidx.compose.ui.res.stringResource(R.string.settings_detail_alerts)
    SettingsCategory.UnknownSenders -> androidx.compose.ui.res.stringResource(R.string.settings_detail_unknown)
    SettingsCategory.SpamProtection -> androidx.compose.ui.res.stringResource(R.string.settings_detail_spam)
    SettingsCategory.DualSim -> androidx.compose.ui.res.stringResource(R.string.settings_detail_sim)
    SettingsCategory.Sync -> androidx.compose.ui.res.stringResource(R.string.settings_detail_sync)
    SettingsCategory.DesktopDevices -> androidx.compose.ui.res.stringResource(R.string.settings_detail_desktop)
    SettingsCategory.PrivacySecurity -> androidx.compose.ui.res.stringResource(R.string.settings_detail_privacy)
    SettingsCategory.Appearance -> androidx.compose.ui.res.stringResource(R.string.app_language_appearance_detail)
    SettingsCategory.About -> androidx.compose.ui.res.stringResource(R.string.settings_detail_about)
}

private fun settingsIcon(category: SettingsCategory) = when (category) {
    SettingsCategory.BaleForwarding -> KheyrIcons.Send
    SettingsCategory.Notifications -> KheyrIcons.Bell
    SettingsCategory.UnknownSenders -> KheyrIcons.Help
    SettingsCategory.SpamProtection -> KheyrIcons.Shield
    SettingsCategory.DualSim -> KheyrIcons.Sim
    SettingsCategory.Sync -> KheyrIcons.Cloud
    SettingsCategory.DesktopDevices -> KheyrIcons.Monitor
    SettingsCategory.PrivacySecurity -> Icons.Default.Lock
    SettingsCategory.Appearance -> KheyrIcons.Sun
    SettingsCategory.About -> Icons.Default.Info
}

@Composable
private fun settingsTint(category: SettingsCategory) = when (category) {
    SettingsCategory.BaleForwarding -> MaterialTheme.colorScheme.primary
    SettingsCategory.Notifications -> KheyrColors.Violet
    SettingsCategory.UnknownSenders -> KheyrColors.Blue
    SettingsCategory.SpamProtection -> KheyrColors.Coral
    SettingsCategory.DualSim -> MaterialTheme.colorScheme.primary
    SettingsCategory.Sync -> MaterialTheme.colorScheme.primary
    SettingsCategory.DesktopDevices -> KheyrColors.Blue
    SettingsCategory.PrivacySecurity -> KheyrColors.Amber
    SettingsCategory.Appearance -> KheyrColors.Amber
    SettingsCategory.About -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun notificationContentLabel(mode: NotificationContentMode): String = when (mode) {
    NotificationContentMode.ShowSenderAndPreview -> "Sender and message"
    NotificationContentMode.ShowSenderOnly -> "Sender only"
    NotificationContentMode.HideSenderAndPreview -> "Hide everything"
}

private fun notificationContentDescription(mode: NotificationContentMode): String = when (mode) {
    NotificationContentMode.ShowSenderAndPreview -> "Show who wrote and what they said"
    NotificationContentMode.ShowSenderOnly -> "Keep the message body private"
    NotificationContentMode.HideSenderAndPreview -> "Only show that a new message arrived"
}

private fun unknownSenderLabel(mode: UnknownSenderNotificationMode): String = when (mode) {
    UnknownSenderNotificationMode.Normal -> "Notify normally"
    UnknownSenderNotificationMode.Silent -> "Silent notification"
    UnknownSenderNotificationMode.None -> "Don't notify"
}

private fun unknownSenderDescription(mode: UnknownSenderNotificationMode): String = when (mode) {
    UnknownSenderNotificationMode.Normal -> "Sound and vibrate like any other message"
    UnknownSenderNotificationMode.Silent -> "Delivered quietly to your inbox"
    UnknownSenderNotificationMode.None -> "Only visible when you open Kheyr"
}

private const val PRIVACY_POLICY_URL = "https://kheyr.app/privacy"
