package com.kheyr.sms.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.provider.ContactsContract
import android.provider.Telephony
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.kheyr.sms.KheyrApplication
import com.kheyr.sms.R
import com.kheyr.sms.SendToRequest
import com.kheyr.sms.scheduled.ScheduledMessage
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.kheyr.sms.api.ApiConfig
import com.kheyr.sms.api.KheyrApiService
import com.kheyr.sms.api.RemoteDevice
import com.kheyr.sms.desktop.DesktopRelayExecutor
import com.kheyr.sms.desktop.DesktopRelayResolver
import com.kheyr.sms.desktop.PairingQrCodec
import com.kheyr.sms.desktop.PairingQrResult
import com.kheyr.sms.desktop.PairingQrValidator
import com.kheyr.sms.realtime.KheyrRealtimeClient
import com.kheyr.sms.sync.SyncEncryptionKeyStore
import com.kheyr.sms.sync.crypto.EncryptedSmsBody
import com.kheyr.sms.sync.crypto.SmsBodyEncryptor
import com.kheyr.sms.conversation.ConversationSearchMatcher
import com.kheyr.sms.conversation.ConversationDraftStore
import com.kheyr.sms.contacts.ContactRepository
import com.kheyr.sms.contacts.PhoneNumberNormalizer
import com.kheyr.sms.contacts.DeviceContact
import com.kheyr.sms.conversation.SearchableMessage
import com.kheyr.sms.data.AppDatabase
import com.kheyr.sms.data.DeviceInboxRefresh
import com.kheyr.sms.data.DeviceInboxRefreshResult
import com.kheyr.sms.data.SmsMessage
import com.kheyr.sms.data.SmsRefreshEvents
import com.kheyr.sms.data.SmsRepository
import com.kheyr.sms.data.SmsThread
import com.kheyr.sms.domain.ThreadSorter
import com.kheyr.sms.onboarding.DefaultRoleMonitorState
import com.kheyr.sms.onboarding.DefaultSmsRoleChecker
import com.kheyr.sms.onboarding.OnboardingGateState
import com.kheyr.sms.onboarding.OnboardingCopy
import com.kheyr.sms.preferences.AppPreferences
import com.kheyr.sms.receiver.ActiveConversation
import com.kheyr.sms.receiver.IncomingSmsNotifications
import com.kheyr.sms.spam.CheckSpamRules
import com.kheyr.sms.spam.SpamRuleRescan
import com.kheyr.sms.settings.HelpFeedbackModel
import com.kheyr.sms.settings.NotificationSettings
import com.kheyr.sms.settings.SettingsCategory
import com.kheyr.sms.settings.SettingsCategoryOrder
import com.kheyr.sms.settings.ThemePreference
import com.kheyr.sms.settings.UnknownSenderNotificationMode
import com.kheyr.sms.settings.NotificationContentMode
import com.kheyr.sms.telephony.ComposerSimResolver
import com.kheyr.sms.telephony.SimCard
import com.kheyr.sms.telephony.SimRepository
import com.kheyr.sms.telephony.SmsSendRequest
import com.kheyr.sms.telephony.SmsSender
import com.kheyr.sms.telephony.ThreadIdResolver
import com.kheyr.sms.thread.ThreadBulkAction
import com.kheyr.sms.worker.KheyrWorkerScheduler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.kheyr.sms.util.JalaliDateFormatter
import java.time.Instant
import kotlin.math.roundToInt

enum class AppScreen { Onboarding, Main, NewMessage, Conversation, SettingsDetail, SpamRescan, DesktopSync, Help }

private sealed interface InboxPane {
    data object List : InboxPane
    data class Chat(val threadId: Long) : InboxPane
}

// Captures exactly which messages a deferred delete should remove. Deleting by the snapshot's ids
// (instead of the whole thread) means messages that arrive while the undo snackbar is visible survive.
private data class PendingThreadDelete(
    val threadId: Long,
    // Captured up front: once the Room rows are gone there is no way to look these up again, and they
    // are what the deferred system-SMS-store delete needs.
    val telephonyIds: List<Long>,
    val draftAtDeletion: String?,
)

// The Scaffold's content padding is deliberately ignored: this screen is edge-to-edge and places its
// own chrome (top bar, bottom nav, conversation bar) as overlays inside a Box, insetting each one via
// KheyrChromeInsets / statusBarsPadding / navigationBarsPadding. Consuming the Scaffold padding as well
// would inset the same system bars twice.
@Suppress("UnusedMaterial3ScaffoldPaddingParameter")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun KheyrAppShell(
    openThreadId: Long? = null,
    shortcutIdentity: String? = null,
    openUnread: Boolean = false,
    onUnreadConsumed: () -> Unit = {},
    onThreadConsumed: () -> Unit = {},
    sendTo: SendToRequest? = null,
    onSendToConsumed: () -> Unit = {},
    onScreenPrivacyChange: (Boolean) -> Unit = {},
    reminderTarget: com.kheyr.sms.reminder.ReminderTarget? = null,
    openScheduleReview: Boolean = false,
    onScheduleReviewDismissed: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as KheyrApplication
    val preferences = app.preferences
    val repository = remember { SmsRepository(context) }
    val labelDao = remember { AppDatabase.getInstance(context).senderLabelDao() }
    val labelBindings by remember(labelDao) { labelDao.observe() }.collectAsState(initial = null)
    val labels = remember(labelBindings) { com.kheyr.sms.data.SenderLabels(labelBindings.orEmpty()) }
    var labelsOpen by remember { mutableStateOf(false) }
    var labelAddress by remember { mutableStateOf<String?>(null) }
    val contactRepository = remember { ContactRepository(context) }
    val simRepository = remember { SimRepository(context) }
    val sender = remember { SmsSender(context) }
    // create() wires the refresh-token retry and token persistence, so every screen here survives
    // the 60-minute access-token lifetime instead of silently failing after an hour (B-04).
    val api = remember { KheyrApiService.create(preferences) }
    val screenMapper = remember { ConversationScreenMapper() }
    val composerReducer = remember { SmsComposerStateReducer() }
    val threadRowMapper = remember { ThreadRowPresentationMapper() }
    val conversationSearchMatcher = remember { ConversationSearchMatcher() }
    val scope = rememberCoroutineScope()
    val deviceRefresh = remember(scope) { DeviceInboxRefresh(scope) }
    var manualRefreshing by remember { mutableStateOf(false) }
    // All thread-list reloads run through this single job; starting a new one cancels the previous
    // so concurrent loads can't land out of order or clobber an optimistic update.
    val reloadJob = remember { mutableStateOf<Job?>(null) }

    // Real-time backend channel: receives desktop-SMS relay requests and runs them through the
    // decrypt -> persist -> send -> report-status pipeline. Null until a backend URL is configured.
    val realtimeClient = remember {
        if (!ApiConfig.isConfigured) {
            null
        } else {
            KheyrRealtimeClient(
                baseUrl = ApiConfig.baseUrl,
                accessTokenProvider = { preferences.authTokens().first },
                onDesktopSmsRequest = { payload ->
                    val encryptor = SmsBodyEncryptor(SyncEncryptionKeyStore(context).getOrCreateKey())
                    val resolver = DesktopRelayResolver(
                        // Relayed body/number arrive encrypted with the shared sync key; fall back to
                        // treating the value as plaintext if it isn't in encrypted wire form.
                        decrypt = { value -> EncryptedSmsBody.parse(value)?.let(encryptor::decryptBody) ?: value },
                        resolveSubscriptionId = { simId -> simId?.toIntOrNull() ?: preferences.defaultSubscriptionId },
                    )
                    val executor = DesktopRelayExecutor(resolver, sender, repository, api)
                    scope.launch { executor.handle(payload) }
                },
            )
        }
    }
    val signedIn by remember(preferences) { preferences.signedInState() }
        .collectAsState(initial = preferences.authTokens().first != null)
    DisposableEffect(signedIn) {
        if (signedIn) realtimeClient?.start()
        onDispose { realtimeClient?.stop() }
    }

    var pendingSharedBody by rememberSaveable { mutableStateOf<String?>(null) }
    var screen by remember {
        mutableStateOf(when {
            !preferences.onboardingComplete -> AppScreen.Onboarding
            pendingSharedBody != null -> AppScreen.NewMessage
            else -> AppScreen.Main
        })
    }
    var selectedTab by remember { mutableStateOf(MainTab.Chats) }
    var chatFolder by rememberSaveable { mutableStateOf(ChatFolder.All) }
    var settingsCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    var settingsSearchTopic by remember { mutableStateOf<com.kheyr.sms.settings.SettingsTopic?>(null) }
    var settingsQuery by remember { mutableStateOf("") }
    var threads by remember { mutableStateOf<List<SmsThread>>(emptyList()) }
    var threadsLoading by remember { mutableStateOf(false) }
    var contacts by remember { mutableStateOf<List<DeviceContact>>(emptyList()) }
    var contactsLoading by remember { mutableStateOf(false) }
    var contactsSearchQuery by remember { mutableStateOf("") }
    var newMessageQuery by remember { mutableStateOf("") }
    var selectedThread by remember { mutableStateOf<SmsThread?>(null) }
    var selectedMessageIds by remember(selectedThread?.id) { mutableStateOf(emptySet<Long>()) }
    // Retains the open thread while the back/close slide is running. navigateBack() clears
    // selectedThread synchronously, so the outgoing Chat pane is rendered from this snapshot
    // (resolved by pane.threadId) instead of going blank mid-animation.
    var lastOpenedThread by remember { mutableStateOf<SmsThread?>(null) }
    var messages by remember { mutableStateOf<List<SmsMessage>>(emptyList()) }
    var composerState by remember { mutableStateOf(SmsComposerState()) }
    var schedulingDraft by remember { mutableStateOf<ScheduledMessage?>(null) }
    var showDrafts by rememberSaveable { mutableStateOf(false) }
    var messageCollection by rememberSaveable { mutableStateOf<MessageCollection?>(null) }
    var chooseDraftRecipient by rememberSaveable { mutableStateOf<Long?>(null) }
    var draftStore by remember { mutableStateOf<ConversationDraftStore?>(null) }
    var openingChat by remember { mutableStateOf<Any?>(null) }
    var searchQuery by rememberSaveable(chatFolder) { mutableStateOf("") }
    var historyDates by rememberSaveable(chatFolder, searchQuery.isNotBlank()) { mutableStateOf(com.kheyr.sms.search.HistoryDateRange()) }
    var threadListFilter by rememberSaveable(chatFolder) { mutableStateOf(ThreadListFilter.All) }
    var chosenLabelIds by rememberSaveable(chatFolder) { mutableStateOf(emptySet<String>()) }
    val activeLabelIds = remember(chosenLabelIds, labels, labelBindings) {
        if (labelBindings == null) chosenLabelIds else chosenLabelIds.intersect(labels.available.mapTo(mutableSetOf()) { it.id })
    }
    LaunchedEffect(activeLabelIds) { if (chosenLabelIds != activeLabelIds) chosenLabelIds = activeLabelIds }
    var conversationOrder by remember { mutableStateOf(preferences.conversationOrder) }
    var manualPinOrder by remember { mutableStateOf(preferences.manualPinOrder) }
    var arrangingPins by rememberSaveable(chatFolder) { mutableStateOf(false) }
    var chooseOrder by rememberSaveable { mutableStateOf(false) }
    var requestedLastSim by rememberSaveable(chatFolder) { mutableStateOf<Int?>(null) }
    var conversationSearchQuery by remember { mutableStateOf("") }
    var historyTargetId by remember { mutableStateOf<Long?>(null) }
    var firstUnreadAtOpen by remember { mutableStateOf<Long?>(null) }
    var refreshAfterOpening by remember { mutableStateOf(false) }
    var conversationDatePickerOpen by remember(selectedThread?.id) { mutableStateOf(false) }
    var conversationSearchActive by remember { mutableStateOf(false) }
    val toolbarDensity = LocalDensity.current
    var chatToolbarHeight by remember { mutableStateOf(64.dp) }
    var showThreadMenu by remember { mutableStateOf<SmsThread?>(null) }
    var chatsOverflowExpanded by remember { mutableStateOf(false) }
    var threadSelectionOverflowExpanded by remember { mutableStateOf(false) }
    var isDefaultSms by remember { mutableStateOf(DefaultSmsRoleChecker.isDefaultSmsApp(context)) }
    var smsPermissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED)
    }
    var contactsPermissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED)
    }
    var sims by remember { mutableStateOf<List<SimCard>>(emptyList()) }
    var simListLoaded by remember { mutableStateOf(false) }
    var resumeNonce by remember { mutableIntStateOf(0) }
    // Losing the default-SMS role or READ_SMS after onboarding used to leave the inbox with bare
    // text and no way back (B-16); these drive a dismissible recovery banner above the thread list.
    var accessBannerDismissed by remember { mutableStateOf(false) }
    var roleMonitor by remember { mutableStateOf(DefaultRoleMonitorState(isDefaultSms, isDefaultSms)) }
    val activity = context as? ComponentActivity
    DisposableEffect(activity) {
        val lifecycle = activity?.lifecycle ?: return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    val nowDefaultSms = DefaultSmsRoleChecker.isDefaultSmsApp(context)
                    val monitor = DefaultRoleMonitorState(wasDefaultSmsApp = isDefaultSms, isDefaultSmsApp = nowDefaultSms)
                    roleMonitor = monitor
                    isDefaultSms = nowDefaultSms
                    smsPermissionGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
                    contactsPermissionGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                    // A role that disappeared while we were in the background is new information, and
                    // once everything is granted again the next loss has to be able to warn afresh —
                    // in both cases an earlier dismissal is stale.
                    if (monitor.shouldWarnRoleRemoved || (isDefaultSms && smsPermissionGranted)) accessBannerDismissed = false
                    // The receive pipeline reads this from a broadcast thread; restore it on resume so
                    // the conversation on screen keeps suppressing its own notifications (B-33).
                    ActiveConversation.setOpen(selectedThread?.id)
                    if (smsPermissionGranted) {
                        sims = simRepository.activeSims()
                        simListLoaded = true
                        resumeNonce++
                    }
                }
                // Backgrounded means nothing is on screen, so every incoming message may notify again.
                Lifecycle.Event.ON_STOP -> ActiveConversation.setOpen(null)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            ActiveConversation.setOpen(null)
        }
    }
    var notificationSettings by remember { mutableStateOf(preferences.notificationSettings()) }
    var spamRetentionDays by remember { mutableIntStateOf(preferences.spamAutoDeleteDays) }
    var themePreference by remember { mutableStateOf(preferences.themePreference) }
    var messageTextSize by remember { mutableIntStateOf(preferences.messageTextSize) }
    var compactInbox by remember { mutableStateOf(preferences.compactInbox) }
    var chatCalendar by remember { mutableStateOf(preferences.chatCalendar) }
    var screenPrivacy by remember { mutableStateOf(preferences.screenPrivacy) }
    var reviewMessageLinks by remember { mutableStateOf(preferences.reviewMessageLinks) }
    var hideInboxPreviews by remember { mutableStateOf(preferences.hideInboxPreviews) }
    var concealVerificationBubbles by remember { mutableStateOf(preferences.concealVerificationBubbles) }
    var blockedSenders by remember(preferences) { mutableStateOf(preferences.blockedSenders()) }
    var defaultSendingSim by remember { mutableStateOf(preferences.defaultSubscriptionId) }
    var askForSendingSim by remember { mutableStateOf(preferences.askSimForNewConversations) }
    var rememberedSendingSim by remember { mutableStateOf<Int?>(null) }
    var chosenSendingSim by remember { mutableStateOf<Int?>(null) }
    var confirmMultipartSms by remember { mutableStateOf(preferences.confirmMultipartSms) }
    var undoSendEnabled by remember { mutableStateOf(preferences.undoSendEnabled) }
    var syncEnabled by remember { mutableStateOf(preferences.syncSettings().enabled) }
    var plaintextSyncEnabled by remember { mutableStateOf(preferences.plaintextUploads) }
    var backupUnmeteredOnly by remember { mutableStateOf(preferences.backupUnmeteredOnly) }
    var onboardingStep by remember { mutableIntStateOf(0) }
    var showAccountSignIn by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    val exportConversation = rememberConversationExport(repository) { statusMessage = it }
    val exportCloudData = rememberCloudDataExport(api) { statusMessage = it }
    val snackbarHostState = remember { SnackbarHostState() }
    val archiveUndoTickets = remember { mutableMapOf<Long, Any>() }
    var inboxNavForward by remember { mutableStateOf(true) }
    var pendingDelete by remember { mutableStateOf<PendingThreadDelete?>(null) }
    var bulkDeleteCandidates by remember { mutableStateOf<Set<Long>?>(null) }
    var threadSelection by remember { mutableStateOf(ThreadSelectionState()) }
    LaunchedEffect(contactsPermissionGranted) {
        if (!contactsPermissionGranted && threadListFilter == ThreadListFilter.UnknownSenders) {
            threadListFilter = ThreadListFilter.All
            threadSelection = threadSelection.clear()
        }
    }
    val lastSim = if (simListLoaded) activeLastSimFilter(requestedLastSim, sims) else requestedLastSim
    LaunchedEffect(lastSim, requestedLastSim) {
        if (requestedLastSim != lastSim) {
            requestedLastSim = null
            threadSelection = threadSelection.clear()
        }
    }
    val scopedFolderThreads = remember(threads, chatFolder, lastSim, activeLabelIds, labels) {
        threads.filter { ThreadListOptimisticUpdate.visibleInFolder(it, chatFolder.toThreadFolder()) && it.matchesLastSim(lastSim) &&
            (activeLabelIds.isEmpty() || labels.assignedId(it.address) in activeLabelIds) }
    }
    val visibleThreads = remember(scopedFolderThreads, threadListFilter) { scopedFolderThreads.filter(threadListFilter::matches) }
    val visibleThreadIds = remember(visibleThreads) { visibleThreads.mapTo(mutableSetOf()) { it.id } }
    LaunchedEffect(visibleThreadIds) {
        if (!visibleThreadIds.containsAll(threadSelection.selectedThreadIds)) {
            threadSelection = ThreadSelectionState(threadSelection.selectedThreadIds.intersect(visibleThreadIds))
        }
    }
    val threadListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val contactsListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val inboxSearchFocusRequester = remember { FocusRequester() }

    val darkTheme = isKheyrDarkTheme(themePreference)

    fun resolvedComposerSim(thread: SmsThread? = selectedThread, available: List<SimCard> = sims): Int? =
        ComposerSimResolver.resolve(available, thread?.simSlot, defaultSendingSim, askForSendingSim, rememberedSendingSim, chosenSendingSim)

    fun submissionSim(thread: SmsThread): Int? {
        val active = simRepository.activeSims()
        sims = active
        val current = resolvedComposerSim(thread, active)
        // A tap on a displayed route must never submit on another SIM after a hot swap.
        return current.takeIf { it == composerState.selectedSubscriptionId }
    }

    fun composerStateForThread(thread: SmsThread): SmsComposerState = SmsComposerState(
        selectedSubscriptionId = resolvedComposerSim(thread),
        requiresSimSelection = sims.size > 1,
    )

    fun completeSubmittedDraft(store: ConversationDraftStore?, threadId: Long, submitted: String) {
        try {
            store?.clearSubmitted(threadId, submitted)
        } catch (e: SecurityException) {
            statusMessage = context.getString(R.string.draft_storage_unavailable)
        }
        if (selectedThread?.id == threadId) {
            composerState = if (composerState.body == submitted) {
                composerReducer.reduce(composerState, SmsComposerEvent.SendCompleted)
            } else composerState.copy(sending = false)
        }
    }

    fun openConversation(thread: SmsThread, initialBody: String? = null, messageId: Long? = null, assignDraft: Long? = null) {
        val request = Any()
        openingChat = request
        refreshAfterOpening = false
        firstUnreadAtOpen = null
        historyTargetId = messageId
        pendingSharedBody = null
        threadSelection = threadSelection.clear()
        inboxNavForward = true
        selectedThread = thread
        rememberedSendingSim = preferences.conversationSim(thread.address)
        chosenSendingSim = null
        lastOpenedThread = thread
        conversationSearchActive = false
        conversationSearchQuery = ""
        composerState = composerStateForThread(thread)
        // Tell the receive pipeline which chat is on screen so it skips notifying for it, and clear
        // any notification already posted for this thread. Suppressing new ones is only half of
        // B-33: without the cancel, a notification raised a moment earlier stays on screen for a
        // conversation the user is now reading, and suppression means nothing will ever replace it.
        ActiveConversation.setOpen(thread.id)
        IncomingSmsNotifications.dismissOpenedThread(context, thread.id)
        scope.launch {
            // Load the messages before switching screens so the conversation slides in already
            // populated, instead of sliding in empty and popping the bubbles in a frame later.
            val store = withContext(Dispatchers.IO) {
                try { app.conversationDrafts } catch (e: Exception) { null }
            }
            val loaded = repository.loadLocalMessages(thread.id)
            if (selectedThread?.id != thread.id || openingChat !== request) return@launch
            if (messageId != null && loaded.none { it.id == messageId }) {
                historyTargetId = null
                statusMessage = context.getString(R.string.saved_message_no_longer_exists)
            }
            val restored = try {
                if (assignDraft != null) store?.assignRecipient(assignDraft, thread.id, thread.address, thread.displayName)
                else store?.openBody(thread.id, initialBody, thread.address, thread.displayName)
            } catch (e: SecurityException) {
                null
            }
            draftStore = if (restored != null) store else null
            if (restored == null) statusMessage = context.getString(R.string.draft_storage_unavailable)
            composerState = composerStateForThread(thread).copy(body = restored ?: initialBody.orEmpty())
            openingChat = null
            firstUnreadAtOpen = ConversationTimeline.firstUnreadId(loaded)
            messages = loaded
            screen = AppScreen.Conversation
            val shouldReload = refreshAfterOpening
            repository.markThreadRead(thread.id)
            if (shouldReload) {
                val latest = repository.loadLocalMessages(thread.id)
                if (selectedThread?.id == thread.id && openingChat == null) messages = latest
            }
        }
    }

    fun openConversationForRecipient(recipient: NewMessageRecipient, initialBody: String? = null, assignDraft: Long? = null) {
        val existing = threads.firstOrNull { contactRepository.matchesAddress(it.address, recipient.address) }
        val target = if (existing != null) {
            existing.copy(
                displayName = recipient.displayName.ifBlank { existing.displayName },
                contactPhotoUri = recipient.photoUri ?: existing.contactPhotoUri,
            )
        } else {
            SmsThread(
                id = ThreadIdResolver.getOrCreateThreadId(context, recipient.address),
                address = recipient.address,
                displayName = recipient.displayName.ifBlank { recipient.address },
                lastMessage = "",
                lastMessageAt = Instant.now(),
                contactPhotoUri = recipient.photoUri,
            )
        }
        openConversation(target, initialBody, assignDraft = assignDraft)
    }

    fun openConversationForContact(contact: DeviceContact) {
        openConversationForRecipient(NewMessageViewModel().recipientFor(contact))
    }

    fun navigateBack() {
        when {
            screen == AppScreen.Conversation && selectedMessageIds.isNotEmpty() -> selectedMessageIds = emptySet()
            screen == AppScreen.Conversation -> {
                inboxNavForward = false
                // Flip state synchronously so the slide-out starts on this frame; the exiting Chat
                // pane keeps rendering from lastOpenedThread. mark-read is a DB write, so push it to
                // the background instead of letting it stall the back animation.
                val closing = selectedThread
                selectedThread = null
                ActiveConversation.setOpen(null)
                screen = AppScreen.Main
                conversationSearchActive = false
                conversationSearchQuery = ""
                closing?.id?.let { id -> scope.launch { repository.markThreadRead(id) } }
            }
            screen == AppScreen.NewMessage -> {
                pendingSharedBody = null
                if (chooseDraftRecipient != null) showDrafts = true
                chooseDraftRecipient = null
                screen = AppScreen.Main
                selectedTab = MainTab.Chats
                newMessageQuery = ""
            }
            screen == AppScreen.SettingsDetail -> {
                screen = AppScreen.Main
                selectedTab = MainTab.Settings
            }
            screen == AppScreen.SpamRescan -> {
                screen = AppScreen.SettingsDetail
                selectedTab = MainTab.Settings
            }
            screen in listOf(AppScreen.DesktopSync, AppScreen.Help) -> {
                screen = AppScreen.Main
                selectedTab = MainTab.Chats
            }
        }
    }

    val handleSystemBack = threadSelection.isSelectionMode || (screen != AppScreen.Onboarding && (
        screen == AppScreen.Conversation ||
            screen == AppScreen.NewMessage ||
            screen == AppScreen.SettingsDetail ||
            screen == AppScreen.SpamRescan ||
            screen in listOf(AppScreen.DesktopSync, AppScreen.Help)
        ))

    BackHandler(enabled = handleSystemBack) {
        if (threadSelection.isSelectionMode) threadSelection = threadSelection.clear() else navigateBack()
    }

    val keyboardNavigation by androidx.compose.runtime.rememberUpdatedState<(com.kheyr.sms.KeyboardNavigation) -> Boolean> { command ->
        val available = openingChat == null && !threadSelection.isSelectionMode && selectedMessageIds.isEmpty() && sendTo == null
        when {
            !available -> false
            command == com.kheyr.sms.KeyboardNavigation.Find && screen == AppScreen.Main && selectedTab == MainTab.Chats ->
                runCatching { inboxSearchFocusRequester.requestFocus(); true }.getOrDefault(false)
            command == com.kheyr.sms.KeyboardNavigation.Find && screen == AppScreen.Conversation -> {
                conversationSearchActive = true
                true
            }
            command == com.kheyr.sms.KeyboardNavigation.NewMessage && screen == AppScreen.Main &&
                (selectedTab == MainTab.Chats || selectedTab == MainTab.Contacts) -> {
                newMessageQuery = ""
                screen = AppScreen.NewMessage
                true
            }
            else -> false
        }
    }
    DisposableEffect(activity) {
        val host = activity as? com.kheyr.sms.MainActivity
        host?.onKeyboardNavigation = { keyboardNavigation(it) }
        onDispose { host?.onKeyboardNavigation = null }
    }

    fun hasPermission(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    fun gateState() = OnboardingGateState(isDefaultSms, smsPermissionGranted, contactsPermissionGranted, hasPermission(Manifest.permission.POST_NOTIFICATIONS) || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU)

    suspend fun reloadCurrentFolder() {
        val folder = chatFolder
        val loaded = when (folder) {
            ChatFolder.All -> repository.loadLocalThreads().let(ThreadSorter::inboxThreads)
            ChatFolder.Spam -> repository.loadSpamThreads()
            ChatFolder.Archived -> repository.loadArchivedThreads()
            ChatFolder.Pinned -> repository.loadPinnedThreads()
        }
        val enriched = contactRepository.enrichThreads(loaded)
        if (chatFolder == folder) threads = enriched
    }

    fun refreshContacts() {
        if (!contactsPermissionGranted) {
            contacts = emptyList()
            return
        }
        scope.launch {
            contactsLoading = true
            try {
                contacts = contactRepository.loadContacts()
            } finally {
                contactsLoading = false
            }
        }
    }

    // Serializes thread reloads: cancels any in-flight reload before launching the next, so the
    // last requested reload is the one that writes `threads`.
    fun launchThreadReload(block: suspend () -> Unit): Job {
        reloadJob.value?.cancel()
        return scope.launch { block() }.also { reloadJob.value = it }
    }

    fun refreshThreadsLocal() {
        if (!smsPermissionGranted) return
        launchThreadReload {
            reloadCurrentFolder()
        }
    }

    suspend fun draftAtDeletion(id: Long): String? = withContext(Dispatchers.IO) {
        runCatching { app.conversationDrafts.read(id) }.getOrNull()?.takeIf(String::isNotEmpty)
    }

    suspend fun commitPendingDelete() {
        val pending = pendingDelete ?: return
        pendingDelete = null
        // The Room rows already went at delete time so the list updated immediately. The system SMS
        // store is only touched here, once the undo window has closed - that split is what makes Undo
        // able to give the messages back at all (B-14).
        repository.deleteTelephonyMessages(pending.telephonyIds)
        pending.draftAtDeletion?.let { app.conversationDrafts.clearSubmitted(pending.threadId, it) }
    }

    fun deleteThreadWithUndo(thread: SmsThread) {
        scope.launch {
            commitPendingDelete()
            val folder = chatFolder.toThreadFolder()
            val snapshot = repository.loadLocalMessageEntities(thread.id)
            val snapshotIds = snapshot.map { it.id }
            pendingDelete = PendingThreadDelete(thread.id, snapshot.mapNotNull { it.telephonyId }, draftAtDeletion(thread.id))
            // Room only, so the optimistic removal matches persisted state while the system SMS rows
            // stay put until the undo window closes. Only these ids are removed, so messages that
            // arrive during the window survive; Undo re-inserts the snapshot as the sole copies
            // instead of duplicating still-present rows.
            repository.deleteLocalMessagesByIds(snapshotIds)
            threads = ThreadListOptimisticUpdate.applyAction(threads, thread, ThreadBulkAction.Delete)
            threads = ThreadListOptimisticUpdate.filterForFolder(threads, folder)
            if (selectedThread?.id == thread.id) {
                navigateBack()
            }
            val result = snackbarHostState.showSnackbar(
                message = context.getString(R.string.thread_deleted),
                actionLabel = context.getString(R.string.undo),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                // Only clear the pending slot if it still belongs to THIS thread; a later overlapping
                // delete may have taken the slot, and clearing it would drop that thread's deletion.
                if (pendingDelete?.threadId == thread.id) pendingDelete = null
                repository.restoreThreadMessages(snapshot)
                refreshThreadsLocal()
            } else if (pendingDelete?.threadId == thread.id) {
                commitPendingDelete()
            }
        }
    }


    fun selectedThreadsForAction(): List<SmsThread> = visibleThreads.filter { it.id in threadSelection.selectedThreadIds }

    fun swipeConversation(thread: SmsThread) {
        val source = if (thread.isArchived) ChatFolder.Archived else ChatFolder.All
        if (chatFolder != source || screen != AppScreen.Main || selectedTab != MainTab.Chats ||
            threadSelection.isSelectionMode || searchQuery.isNotEmpty() || thread.isSpam || thread.id !in visibleThreadIds) return
        scope.launch {
            val ticket = Any()
            try {
                if (!repository.swipeArchive(thread.id, thread.isArchived)) {
                    refreshThreadsLocal()
                    return@launch
                }
                archiveUndoTickets[thread.id] = ticket
                if (chatFolder == source) threads = threads.filterNot { it.id == thread.id }
                refreshThreadsLocal()
                val feedback = if (thread.isArchived) R.string.swipe_restored_feedback else R.string.swipe_archived_feedback
                val result = snackbarHostState.showSnackbar(
                    message = context.getString(feedback, thread.displayName.ifBlank { thread.address }),
                    actionLabel = context.getString(R.string.undo),
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed && archiveUndoTickets[thread.id] === ticket) {
                    repository.swipeArchive(thread.id, !thread.isArchived)
                    refreshThreadsLocal()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) {
                statusMessage = context.getString(R.string.swipe_archive_failed)
                refreshThreadsLocal()
            } finally {
                if (archiveUndoTickets[thread.id] === ticket) archiveUndoTickets.remove(thread.id)
            }
        }
    }

    fun runThreadSelectionAction(action: ThreadBulkAction) {
        val selectedThreads = selectedThreadsForAction()
        if (selectedThreads.isEmpty()) return
        if (action == ThreadBulkAction.Archive || action == ThreadBulkAction.MarkSpam) {
            selectedThreads.forEach { archiveUndoTickets.remove(it.id) }
        }
        if (action == ThreadBulkAction.Delete) {
            bulkDeleteCandidates = selectedThreads.mapTo(linkedSetOf()) { it.id }
            return
        }
        val folder = chatFolder.toThreadFolder()
        // Bulk Archive/Mark spam/Mute apply one consistent target state across the whole selection
        // (mirroring bulk pin) instead of flipping each thread from its own state, which would do the
        // opposite for some rows in a mixed selection. Only turn the state off when every selected
        // thread already has it on.
        val target: Boolean? = when (action) {
            ThreadBulkAction.Archive -> !selectedThreads.all { it.isArchived }
            ThreadBulkAction.MarkSpam -> !selectedThreads.all { it.isSpam }
            ThreadBulkAction.Mute -> !selectedThreads.all { it.isMuted }
            else -> null
        }
        threads = ThreadListOptimisticUpdate.applyAction(threads, selectedThreads.mapTo(mutableSetOf()) { it.id }, action, target ?: false)
        threads = ThreadListOptimisticUpdate.filterForFolder(threads, folder)
        threadSelection = threadSelection.clear()
        scope.launch {
            var unreadChanged = false
            selectedThreads.forEach { thread ->
                when (action) {
                    ThreadBulkAction.MarkRead -> repository.markThreadRead(thread.id)
                    ThreadBulkAction.MarkUnread -> unreadChanged = repository.markThreadUnread(thread.id) || unreadChanged
                    ThreadBulkAction.Archive -> repository.updateArchived(thread.id, target ?: !thread.isArchived)
                    ThreadBulkAction.MarkSpam -> repository.updateSpam(thread.id, target ?: !thread.isSpam)
                    ThreadBulkAction.Mute -> repository.updateMuted(thread.id, target ?: !thread.isMuted)
                    ThreadBulkAction.Delete -> Unit
                }
            }
            if (action == ThreadBulkAction.MarkUnread && !unreadChanged) statusMessage = context.getString(R.string.thread_unread_no_change)
            refreshThreadsLocal()
        }
    }

    fun runThreadSelectionPin(pinned: Boolean) {
        val selectedThreads = selectedThreadsForAction()
        if (selectedThreads.isEmpty()) return
        val folder = chatFolder.toThreadFolder()
        threads = ThreadListOptimisticUpdate.applyPin(threads, selectedThreads.mapTo(mutableSetOf()) { it.id }, pinned)
        threads = ThreadListOptimisticUpdate.filterForFolder(threads, folder)
        threadSelection = threadSelection.clear()
        scope.launch {
            selectedThreads.forEach { thread -> repository.updatePinned(thread.id, pinned) }
            refreshThreadsLocal()
        }
    }

    fun syncDeviceInbox(manual: Boolean) {
        if (manual && manualRefreshing) return
        val granted = hasPermission(Manifest.permission.READ_SMS)
        smsPermissionGranted = granted
        if (!granted) {
            if (manual) statusMessage = context.getString(R.string.inbox_refresh_permission)
            return
        }
        val pending = deviceRefresh.start {
            var result = repository.syncTelephonyMessages()
            if (result == DeviceInboxRefreshResult.Updated) {
                launchThreadReload {
                    try {
                        reloadCurrentFolder()
                        selectedThread?.let { current ->
                            val loaded = repository.loadLocalMessages(current.id)
                            if (selectedThread?.id == current.id && openingChat == null) {
                                messages = loaded
                                selectedThread = threads.firstOrNull { it.id == current.id } ?: current
                            }
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { result = DeviceInboxRefreshResult.Unavailable }
                }.join()
            }
            if (result == DeviceInboxRefreshResult.PermissionRequired) smsPermissionGranted = false
            result
        }
        if (manual) {
            manualRefreshing = true
            scope.launch {
                try {
                    val notice = when (pending.await()) {
                        DeviceInboxRefreshResult.Updated -> R.string.inbox_refresh_done
                        DeviceInboxRefreshResult.PermissionRequired -> R.string.inbox_refresh_permission
                        DeviceInboxRefreshResult.Unavailable -> R.string.inbox_refresh_error
                    }
                    statusMessage = context.getString(notice)
                } finally { manualRefreshing = false }
            }
        }
    }

    fun refreshThreads() {
        launchThreadReload {
            threadsLoading = threads.isEmpty()
            try { reloadCurrentFolder() } finally { threadsLoading = false }
        }
        syncDeviceInbox(false)
    }
    fun List<SmsThread>.filterOrFind(id: Long) = firstOrNull { it.id == id }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        smsPermissionGranted = results[Manifest.permission.READ_SMS] == true || hasPermission(Manifest.permission.READ_SMS)
        contactsPermissionGranted = results[Manifest.permission.READ_CONTACTS] == true || hasPermission(Manifest.permission.READ_CONTACTS)
        contactRepository.invalidateCache()
        sims = simRepository.activeSims()
        simListLoaded = true
        composerState = composerState.copy(
            requiresSimSelection = sims.size > 1,
            selectedSubscriptionId = resolvedComposerSim(),
        )
        refreshThreads()
        refreshContacts()
    }
    fun openAppPermissionSettings() {
        val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            if (activity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(settingsIntent)
            statusMessage = "If the default SMS prompt is unavailable, enable SMS permissions and default app access for Kheyr in Android settings."
        } catch (_: ActivityNotFoundException) {
            statusMessage = "Open Android settings manually and enable SMS permissions/default app access for Kheyr."
        }
    }

    val addContactLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        contactRepository.invalidateCache()
        refreshContacts()
        refreshThreadsLocal()
    }

    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isDefaultSms = DefaultSmsRoleChecker.isDefaultSmsApp(context)
        if (isDefaultSms) {
            permissionLauncher.launch(requiredPermissions())
        } else {
            openAppPermissionSettings()
        }
    }

    // Shared by onboarding step 1 and the post-onboarding recovery banner (B-16), so both offer the
    // same route back to the default-SMS role.
    fun requestDefaultSmsRole() {
        val roleManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.getSystemService(RoleManager::class.java)
        } else {
            null
        }
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && roleManager?.isRoleAvailable(RoleManager.ROLE_SMS) == true) {
            roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS)
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
        } else {
            null
        }
        if (intent == null) {
            openAppPermissionSettings()
        } else {
            try {
                roleLauncher.launch(intent)
            } catch (_: ActivityNotFoundException) {
                openAppPermissionSettings()
            }
        }
    }

    LaunchedEffect(chatFolder, screen, selectedTab) {
        if (screen == AppScreen.Main && selectedTab == MainTab.Chats) {
            refreshThreads()
        }
    }

    LaunchedEffect(resumeNonce) {
        if (resumeNonce > 0 && screen == AppScreen.Main && selectedTab == MainTab.Chats) {
            refreshThreadsLocal()
        }
    }

    LaunchedEffect(Unit) {
        SmsRefreshEvents.events.collect { event ->
            when (event) {
                SmsRefreshEvents.RefreshKind.Threads -> {
                    if (screen == AppScreen.Main && selectedTab == MainTab.Chats) {
                        refreshThreadsLocal()
                    }
                }
                is SmsRefreshEvents.RefreshKind.ThreadMessages -> {
                    if (screen == AppScreen.Main && selectedTab == MainTab.Chats) {
                        refreshThreadsLocal()
                    }
                    if (selectedThread?.id == event.threadId && openingChat != null) {
                        // The opening read captures the unread boundary before marking. An event
                        // arriving in this window must not mark the thread ahead of that snapshot.
                        refreshAfterOpening = true
                    } else if (selectedThread?.id == event.threadId) {
                        // Only mark read when the conversation is genuinely ON SCREEN. selectedThread
                        // survives backgrounding - the composition is not destroyed by ON_STOP - so
                        // keying this off it alone marked messages that arrived while the user was in
                        // another app as read, in Room and in the system store, before they had seen
                        // them. ActiveConversation is cleared on ON_STOP, which is exactly the
                        // distinction needed here.
                        if (ActiveConversation.isOpen(event.threadId)) {
                            repository.markThreadRead(event.threadId)
                        }
                        val latest = repository.loadLocalMessages(event.threadId)
                        if (selectedThread?.id == event.threadId && openingChat == null) {
                            messages = latest
                            selectedThread = threads.filterOrFind(event.threadId) ?: selectedThread
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(screen, selectedTab, contactsPermissionGranted, resumeNonce) {
        if (screen == AppScreen.NewMessage || (screen == AppScreen.Main && selectedTab == MainTab.Contacts)) refreshContacts()
    }

    LaunchedEffect(Unit) {
        if (smsPermissionGranted) {
            sims = simRepository.activeSims()
            simListLoaded = true
            composerState = composerState.copy(
                requiresSimSelection = sims.size > 1,
                selectedSubscriptionId = resolvedComposerSim(),
            )
        }
    }

    LaunchedEffect(sims, selectedThread?.id, rememberedSendingSim, chosenSendingSim) {
        if (selectedThread != null) {
            composerState = composerState.copy(
                selectedSubscriptionId = resolvedComposerSim(selectedThread),
                requiresSimSelection = sims.size > 1,
            )
        }
    }

    // Opening a notification deep-links straight into its conversation.
    LaunchedEffect(resumeNonce, smsPermissionGranted, preferences.onboardingComplete) { app.unreadWidget.refresh() }
    LaunchedEffect(openUnread, screen, chatFolder, composerState.sending, openingChat) {
        if (!openUnread || !preferences.onboardingComplete || screen == AppScreen.Onboarding || composerState.sending || openingChat != null) return@LaunchedEffect
        if (pendingSharedBody != null || sendTo != null || (selectedThread != null && composerState.body.isNotEmpty() && draftStore == null)) {
            statusMessage = context.getString(R.string.unread_widget_draft)
            onUnreadConsumed()
            return@LaunchedEffect
        }
        selectedThread = null
        ActiveConversation.setOpen(null)
        showDrafts = false
        messageCollection = null
        labelsOpen = false
        chooseOrder = false
        showThreadMenu = null
        threadSelection = threadSelection.clear()
        searchQuery = ""
        screen = AppScreen.Main
        selectedTab = MainTab.Chats
        if (chatFolder != ChatFolder.All) {
            chatFolder = ChatFolder.All
            return@LaunchedEffect // Folder-keyed filters initialize on the next composition.
        }
        requestedLastSim = null
        chosenLabelIds = emptySet()
        threadListFilter = ThreadListFilter.Unread
        onUnreadConsumed()
    }

    LaunchedEffect(openThreadId, shortcutIdentity, reminderTarget) {
        val id = openThreadId ?: return@LaunchedEffect
        if (!smsPermissionGranted || !preferences.onboardingComplete) {
            onThreadConsumed()
            return@LaunchedEffect
        }
        if (reminderTarget != null && AppDatabase.getInstance(context).smsDao().reminderTarget(reminderTarget.id) != reminderTarget) {
            statusMessage = context.getString(R.string.reminder_missing)
            onThreadConsumed()
            return@LaunchedEffect
        }
        val target = repository.loadLocalThread(id)
        if (target != null && (shortcutIdentity == null || com.kheyr.sms.ConversationShortcut.identity(target.address) == shortcutIdentity)) {
            openConversation(contactRepository.enrichThreads(listOf(target)).firstOrNull() ?: target, messageId = reminderTarget?.id)
        } else if (shortcutIdentity != null) {
            statusMessage = context.getString(R.string.shortcut_thread_missing)
        }
        onThreadConsumed()
    }

    fun acceptSharedRequest(request: SendToRequest) {
        chooseDraftRecipient = null
        showDrafts = false
        val address = request.address
        if (address == null) {
            threadSelection = threadSelection.clear()
            selectedThread = null
            ActiveConversation.setOpen(null)
            pendingSharedBody = request.body
            newMessageQuery = ""
            screen = AppScreen.NewMessage
        } else {
            openConversationForRecipient(NewMessageRecipient(displayName = "", address = address), request.body)
        }
        onSendToConsumed()
    }

    val canOpenSharedDraft = smsPermissionGranted && preferences.onboardingComplete && !composerState.sending
    val hasDraftToReplace = (selectedThread != null && composerState.body.isNotBlank()) || pendingSharedBody != null
    LaunchedEffect(sendTo, canOpenSharedDraft, hasDraftToReplace) {
        if (sendTo != null && canOpenSharedDraft && !hasDraftToReplace) acceptSharedRequest(sendTo)
    }

    val showShellTopBar = screen != AppScreen.Onboarding && screen != AppScreen.Conversation && screen != AppScreen.NewMessage

    // Toasts should feel like a glance, not a modal: fade out on their own while keeping the
    // manual dismiss affordance for anything the user needs to re-read.
    LaunchedEffect(statusMessage) {
        if (statusMessage == null) return@LaunchedEffect
        kotlinx.coroutines.delay(5000)
        statusMessage = null
    }

    KheyrTheme(themePreference = themePreference, messageTextSize = messageTextSize, compactInbox = compactInbox) {
        if (showAccountSignIn) AccountSignInDialog(
            api = api,
            onClose = { showAccountSignIn = false },
            onSignedIn = { phone, tokens ->
                preferences.saveSignedInAccount(phone, tokens.accessToken, tokens.refreshToken, tokens.deviceId)
                showAccountSignIn = false
                statusMessage = context.getString(R.string.account_sign_in_verified)
            },
        )
        if (sendTo != null && canOpenSharedDraft && hasDraftToReplace) {
            AlertDialog(
                onDismissRequest = onSendToConsumed,
                title = { Text(context.getString(R.string.share_replace_draft)) },
                text = { Text(context.getString(if (pendingSharedBody != null || draftStore == null) {
                    R.string.share_replace_unsaved
                } else R.string.share_replace_explanation)) },
                confirmButton = { TextButton(onClick = { acceptSharedRequest(sendTo) }) {
                    Text(context.getString(R.string.share_use_new))
                } },
                dismissButton = { TextButton(onClick = onSendToConsumed) {
                    Text(context.getString(R.string.share_keep_draft))
                } },
            )
        }
        Scaffold(
            snackbarHost = {
                Column(Modifier.padding(bottom = 92.dp)) {
                    UndoSendHost { item, restored ->
                        if (selectedThread?.id == item.threadId && openingChat == null) {
                            if (composerState.body.isEmpty() && chosenSendingSim == null && rememberedSendingSim == null &&
                                sims.any { it.subscriptionId == item.simId }) chosenSendingSim = item.simId
                            composerState = composerState.copy(body = restored, error = null, selectedSubscriptionId = resolvedComposerSim())
                        }
                    }
                    KheyrSnackbarHost(hostState = snackbarHostState)
                }
            },
            containerColor = Color.Transparent,
        ) {
            KheyrScreenBackground {
                Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize()) {
                    when (screen) {
                        AppScreen.Onboarding -> KheyrOnboardingFlow(
                            step = onboardingStep,
                            gate = gateState(),
                            // Sync uploads to an account, so the toggle stays unavailable until the
                            // phone number is verified (B-03).
                            signedIn = signedIn,
                            appDarkTheme = darkTheme,
                            onStepChange = { onboardingStep = it },
                            onRequestDefault = { requestDefaultSmsRole() },
                            onRequestPermissions = { permissionLauncher.launch(requiredPermissions()) },
                            onOpenSettings = { openAppPermissionSettings() },
                            onSkipSync = { preferences.syncOptInSkipped = true; onboardingStep = 4 },
                            onEnableSync = { syncEnabled = true; preferences.saveSyncSettings(preferences.syncSettings().copy(enabled = true)); KheyrWorkerScheduler.scheduleAll(context, true); onboardingStep = 4 },
                            onSignIn = { showAccountSignIn = true },
                            onFinish = { preferences.onboardingComplete = true; screen = AppScreen.Main; selectedTab = MainTab.Chats; refreshThreads() },
                        )
                        AppScreen.Main, AppScreen.NewMessage, AppScreen.Conversation -> {
                            if (screen == AppScreen.NewMessage) {
                                NewMessageScreen(
                                    contacts = contacts,
                                    loadRecentAddresses = if (smsPermissionGranted) repository::recentSentAddresses else null,
                                    loading = contactsLoading,
                                    hasPermission = contactsPermissionGranted,
                                    query = newMessageQuery,
                                    onQueryChange = { newMessageQuery = it },
                                    onRequestPermission = { permissionLauncher.launch(requiredPermissions()) },
                                    onRecipientSelected = {
                                        val source = chooseDraftRecipient
                                        chooseDraftRecipient = null
                                        openConversationForRecipient(it, pendingSharedBody, source)
                                    },
                                    onNavigateBack = { navigateBack() },
                                )
                            } else if (screen == AppScreen.Main && selectedTab != MainTab.Chats) {
                                when (selectedTab) {
                                    MainTab.Contacts -> ContactsScreen(
                                        contacts = contacts,
                                        loading = contactsLoading,
                                        hasPermission = contactsPermissionGranted,
                                        searchQuery = contactsSearchQuery,
                                        onSearchChange = { contactsSearchQuery = it },
                                        onRequestPermission = { permissionLauncher.launch(requiredPermissions()) },
                                        onContactClick = { openConversationForContact(it) },
                                        onCompose = {
                                            newMessageQuery = ""
                                            screen = AppScreen.NewMessage
                                        },
                                        listState = contactsListState,
                                    )
                                    MainTab.Settings -> SettingsListScreen(
                                        query = settingsQuery,
                                        onQueryChange = { settingsQuery = it },
                                        onCategoryClick = { category, topic ->
                                            settingsCategory = category
                                            settingsSearchTopic = topic
                                            screen = AppScreen.SettingsDetail
                                        },
                                    )
                                    MainTab.Profile -> ProfileScreen(
                                        themePreference = themePreference,
                                        onThemeChange = { themePreference = it; preferences.themePreference = it },
                                        onHelpClick = { screen = AppScreen.Help },
                                        phoneNumber = preferences.userPhone,
                                        signedIn = signedIn,
                                        onSignIn = { showAccountSignIn = true },
                                        onLogout = {
                                            scope.launch(Dispatchers.IO) {
                                                api.logout()
                                                clearLocalSession(context, preferences)
                                                withContext(Dispatchers.Main) {
                                                    realtimeClient?.stop()
                                                    statusMessage = "Signed out"
                                                    // Sync is off now, so stop its worker and land back on the
                                                    // inbox instead of replaying onboarding (B-20).
                                                    syncEnabled = false
                                                    KheyrWorkerScheduler.scheduleAll(context, false)
                                                    screen = AppScreen.Main
                                                    selectedTab = MainTab.Chats
                                                }
                                            }
                                        },
                                        onDeleteAccount = {
                                            scope.launch(Dispatchers.IO) {
                                                api.deleteAccount()
                                                clearLocalSession(context, preferences)
                                                withContext(Dispatchers.Main) {
                                                    realtimeClient?.stop()
                                                    statusMessage = "Account deleted"
                                                    // Sync is off now, so stop its worker and land back on the
                                                    // inbox instead of replaying onboarding (B-20).
                                                    syncEnabled = false
                                                    KheyrWorkerScheduler.scheduleAll(context, false)
                                                    screen = AppScreen.Main
                                                    selectedTab = MainTab.Chats
                                                }
                                            }
                                        },
                                    )
                                    MainTab.Chats -> Unit
                                }
                            }
                            val showChatPane = screen == AppScreen.Conversation || (screen == AppScreen.Main && selectedTab == MainTab.Chats)
                            if (showChatPane) {
                            val inboxPane: InboxPane = if (screen == AppScreen.Conversation && selectedThread != null) {
                                InboxPane.Chat(selectedThread!!.id)
                            } else {
                                InboxPane.List
                            }
                            AnimatedContent(
                                targetState = inboxPane,
                                transitionSpec = {
                                    // The Chat pane slides opaquely over/off; the threads List pane also
                                    // fades as it parallaxes (it/3) so it doesn't linger half-visible
                                    // behind the chat. Disable the size clip so neither pane is cropped
                                    // mid-slide (e.g. when the IME/composer changes the chat's height).
                                    val transform = if (inboxNavForward) {
                                        slideInHorizontally(animationSpec = tween(300)) { it } togetherWith
                                            (slideOutHorizontally(animationSpec = tween(300)) { -it / 3 } +
                                                fadeOut(tween(300)))
                                    } else {
                                        (slideInHorizontally(animationSpec = tween(300)) { -it / 3 } +
                                            fadeIn(tween(300))) togetherWith
                                            slideOutHorizontally(animationSpec = tween(300)) { it }
                                    }
                                    transform.using(SizeTransform(clip = false))
                                },
                                label = "inbox",
                            ) { pane ->
                                when (pane) {
                                    InboxPane.List -> {
                                        ThreadFolderScreen(
                                        threads = visibleThreads,
                                        contactsAvailable = contactsPermissionGranted,
                                        order = conversationOrder,
                                        manualPinOrder = manualPinOrder,
                                        refreshing = manualRefreshing,
                                        onRefresh = { syncDeviceInbox(true) },
                                        labelFilter = {
                                            SenderLabelFilter(labels.available, activeLabelIds, { ids ->
                                                chosenLabelIds = ids
                                                threadSelection = threadSelection.clear()
                                            }, { labelAddress = null; labelsOpen = true })
                                        },
                                        folder = chatFolder.toThreadFolder(),
                                        banner = {
                                            if (chatFolder == ChatFolder.Pinned && searchQuery.isBlank() && !threadSelection.isSelectionMode &&
                                                threads.count { it.isPinned && !it.isArchived && !it.isSpam } >= 2) {
                                                TextButton(onClick = { arrangingPins = true }, modifier = Modifier.padding(horizontal = 12.dp)) {
                                                    Text(androidx.compose.ui.res.stringResource(R.string.pin_arrange))
                                                }
                                            }
                                            // Losing the role or SMS permission after onboarding used to be a
                                            // dead end: the list just said "Grant SMS access" with no action (B-16).
                                            if (preferences.onboardingComplete && !accessBannerDismissed && (!isDefaultSms || !smsPermissionGranted)) {
                                                AccessRecoveryBanner(
                                                    isDefaultSms = isDefaultSms,
                                                    smsPermissionGranted = smsPermissionGranted,
                                                    roleWasRemoved = roleMonitor.shouldWarnRoleRemoved,
                                                    onMakeDefault = { requestDefaultSmsRole() },
                                                    onGrantPermission = { permissionLauncher.launch(requiredPermissions()) },
                                                    onDismiss = { accessBannerDismissed = true },
                                                )
                                            }
                                        },
                                        folderThreadCount = scopedFolderThreads.size,
                                        hidePreviews = hideInboxPreviews,
                                        unreadThreadCount = remember(scopedFolderThreads) { scopedFolderThreads.count { it.unreadCount > 0 } },
                                        needsReplyCount = remember(scopedFolderThreads) { scopedFolderThreads.count(ThreadListFilter.NeedsReply::matches) },
                                        lastSim = lastSim,
                                        onLastSimChange = {
                                            if (requestedLastSim != it) threadSelection = threadSelection.clear()
                                            requestedLastSim = it
                                        },
                                        threadListFilter = threadListFilter,
                                        onThreadListFilterChange = {
                                            if (threadListFilter != it) threadSelection = threadSelection.clear()
                                            threadListFilter = it
                                        },
                                        searchQuery = searchQuery,
                                        historyDates = historyDates,
                                        onHistoryDatesChange = {
                                            historyDates = it
                                            threadSelection = threadSelection.clear()
                                        },
                                        onSearchChange = {
                                            if (searchQuery != it) threadSelection = threadSelection.clear()
                                            searchQuery = it
                                        },
                                        sims = sims,
                                        mapper = threadRowMapper,
                                        loading = threadsLoading,
                                        selectedThreadIds = threadSelection.selectedThreadIds,
                                        loadHistory = repository::searchHistory,
                                        onHistoryClick = { thread, messageId ->
                                            if (threadSelection.isSelectionMode) threadSelection = threadSelection.toggle(thread.id)
                                            else openConversation(thread, messageId = messageId)
                                        },
                                        onThreadClick = { thread ->
                                            if (threadSelection.isSelectionMode) threadSelection = threadSelection.toggle(thread.id) else openConversation(thread)
                                        },
                                        onThreadLongPress = { thread ->
                                            // First long-press starts multi-select as before; a second one on the
                                            // same (only) selected row opens its per-thread menu, which is the
                                            // dialog's only trigger and therefore the only route to Block (B-19).
                                            if (threadSelection.selectedThreadIds == setOf(thread.id)) {
                                                showThreadMenu = thread
                                            } else {
                                                threadSelection = threadSelection.select(thread.id)
                                            }
                                        },
                                        onSwipeArchive = ::swipeConversation,
                                        listState = threadListState,
                                        searchFocusRequester = inboxSearchFocusRequester,
                                        onCompose = {
                                            newMessageQuery = ""
                                            screen = AppScreen.NewMessage
                                        },
                                        showFab = snackbarHostState.currentSnackbarData == null,
                                        emptyTitle = when {
                                            !smsPermissionGranted -> "SMS access needed"
                                            searchQuery.isNotBlank() -> "No results"
                                            activeLabelIds.isNotEmpty() -> context.getString(R.string.label_empty)
                                            lastSim != null -> context.getString(R.string.last_sim_empty)
                                            threadListFilter == ThreadListFilter.Unread -> "No unread conversations"
                                            threadListFilter == ThreadListFilter.Contacts -> "No conversations with contacts"
                                            threadListFilter == ThreadListFilter.UnknownSenders -> context.getString(R.string.unknown_filter_empty)
                                            threadListFilter == ThreadListFilter.NeedsReply -> context.getString(R.string.needs_reply_empty)
                                            chatFolder == ChatFolder.Spam -> "Spam is quiet"
                                            chatFolder == ChatFolder.Archived -> "Nothing archived"
                                            chatFolder == ChatFolder.Pinned -> "No pinned chats"
                                            else -> "A quiet inbox"
                                        },
                                        emptyMessage = when {
                                            !smsPermissionGranted -> "Allow Kheyr to read your messages so your conversations can show up here."
                                            searchQuery.isNotBlank() -> "No messages match “$searchQuery”."
                                            activeLabelIds.isNotEmpty() -> context.getString(R.string.label_empty_detail)
                                            lastSim != null -> context.getString(R.string.last_sim_empty_detail)
                                            threadListFilter == ThreadListFilter.Unread -> "Conversations with unread messages in this folder will appear here."
                                            threadListFilter == ThreadListFilter.Contacts -> "Conversations with saved contacts will appear here."
                                            threadListFilter == ThreadListFilter.UnknownSenders -> context.getString(R.string.unknown_filter_description)
                                            threadListFilter == ThreadListFilter.NeedsReply -> context.getString(R.string.needs_reply_description)
                                            chatFolder == ChatFolder.Spam -> "Messages that look like spam will be filed here, away from your inbox."
                                            chatFolder == ChatFolder.Archived -> "Conversations you archive to clear your inbox will live here."
                                            chatFolder == ChatFolder.Pinned -> "Pin the conversations you never want to lose."
                                            else -> "Messages you send and receive will appear here, beautifully organized."
                                        },
                                        emptyActionLabel = when {
                                            !smsPermissionGranted -> "Grant access"
                                            searchQuery.isNotBlank() -> "Clear search"
                                            activeLabelIds.isNotEmpty() -> context.getString(R.string.label_all)
                                            lastSim != null -> context.getString(R.string.last_sim_all)
                                            threadListFilter != ThreadListFilter.All -> "Show all conversations"
                                            chatFolder == ChatFolder.All -> "Start a conversation"
                                            else -> "Back to inbox"
                                        },
                                        onEmptyAction = when {
                                            !smsPermissionGranted -> ({ permissionLauncher.launch(requiredPermissions()) })
                                            searchQuery.isNotBlank() -> ({ searchQuery = "" })
                                            activeLabelIds.isNotEmpty() -> ({ chosenLabelIds = emptySet() })
                                            lastSim != null -> ({ requestedLastSim = null })
                                            threadListFilter != ThreadListFilter.All -> ({ threadListFilter = ThreadListFilter.All })
                                            chatFolder == ChatFolder.All -> ({
                                                newMessageQuery = ""
                                                screen = AppScreen.NewMessage
                                            })
                                            else -> ({ chatFolder = ChatFolder.All; refreshThreadsLocal() })
                                        },
                                    )
                                    }
                                    is InboxPane.Chat -> (selectedThread ?: lastOpenedThread)?.takeIf { it.id == pane.threadId }?.let { thread ->
                                        // Map messages only when the thread/messages/sims change (not on every
                                        // composer keystroke); merge the live composer state with a cheap copy.
                                        val chatDates = rememberConversationDates(chatCalendar, resumeNonce)
                                        val screenModel = remember(thread, messages, sims, chatDates) {
                                            screenMapper.map(thread, messages, sims, SmsComposerState(), chatDates)
                                        }.copy(composer = composerState)
                                        fun updateDraftBody(body: String) {
                                            if (selectedThread?.id != thread.id || openingChat != null) return
                                            composerState = composerReducer.reduce(composerState, SmsComposerEvent.BodyChanged(body))
                                            try {
                                                draftStore?.save(thread.id, body, thread.address, thread.displayName)
                                            } catch (_: SecurityException) {
                                                draftStore = null
                                                statusMessage = context.getString(R.string.draft_storage_unavailable)
                                            }
                                        }
                                        ConversationScreenContent(
                                            toolbarHeight = chatToolbarHeight,
                                            concealVerificationBubbles = concealVerificationBubbles,
                                            screen = screenModel,
                                            chatDates = chatDates,
                                            selectedMessageIds = selectedMessageIds,
                                            onMessageSelectionChange = { if (thread.id == selectedThread?.id) selectedMessageIds = it },
                                            onDeleteSelected = { captured ->
                                                if (screen == AppScreen.Conversation && selectedThread?.id == thread.id && selectedMessageIds == captured) {
                                                    selectedMessageIds = emptySet()
                                                    scope.launch {
                                                        try {
                                                            val deleted = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                                                                repository.deleteSelectedConversationMessages(thread.id, captured)
                                                            }
                                                            if (!deleted) statusMessage = context.getString(R.string.delete_selected_sms_changed)
                                                        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                                        catch (_: Exception) { statusMessage = context.getString(R.string.delete_selected_sms_failed) }
                                                        finally { refreshThreadsLocal() }
                                                    }
                                                }
                                            },
                                            recipient = thread.address,
                                            confirmMultipart = confirmMultipartSms,
                                            sendVia = resolvedComposerSim(thread),
                                            rememberedSendingSim = rememberedSendingSim,
                                            onRememberSim = { sim ->
                                                if (selectedThread?.id == thread.id && (sim == null || sims.any { it.subscriptionId == sim })) {
                                                    preferences.setConversationSim(thread.address, sim)
                                                    rememberedSendingSim = sim
                                                    chosenSendingSim = null
                                                    composerState = composerState.copy(selectedSubscriptionId = resolvedComposerSim(thread), error = null)
                                                }
                                            },
                                            sims = sims,
                                            darkTheme = darkTheme,
                                            searchActive = conversationSearchActive,
                                            historyTargetId = historyTargetId,
                                            firstUnreadAtOpen = firstUnreadAtOpen,
                                            datePickerOpen = conversationDatePickerOpen,
                                            onDatePickerDismiss = { conversationDatePickerOpen = false },
                                            searchQuery = conversationSearchQuery,
                                            onSearchQueryChange = { conversationSearchQuery = it },
                                            matchingIds = conversationSearchMatcher.matchingIds(messages.map { SearchableMessage(it.id, it.body, it.address) }, conversationSearchQuery),
                                            onBodyChange = ::updateDraftBody,
                                            onInsertText = { picked ->
                                                if (!composerState.sending) updateDraftBody(appendDraftText(composerState.body, picked))
                                            },
                                            onSimSelected = {
                                                if (selectedThread?.id == thread.id && sims.any { sim -> sim.subscriptionId == it }) {
                                                    chosenSendingSim = it
                                                    composerState = composerReducer.reduce(composerState, SmsComposerEvent.SubscriptionSelected(it))
                                                }
                                            },
                                            onSchedule = {
                                                if (selectedThread?.id != thread.id) return@ConversationScreenContent
                                                val selectedSim = submissionSim(thread)
                                                when {
                                                    selectedSim == null || sims.none { it.subscriptionId == selectedSim } ->
                                                        composerState = composerState.copy(error = ComposerError.MissingSimSelection)
                                                    !isDefaultSms -> statusMessage = context.getString(R.string.schedule_role_required)
                                                    composerState.body.isNotBlank() && !composerState.sending ->
                                                        schedulingDraft = ScheduledMessage(thread.id, thread.address, selectedSim,
                                                            composerState.body, System.currentTimeMillis() + 3_600_000L)
                                                }
                                            },
                                            onSend = { checked ->
                                                // Honor the SIM the user picked in the composer; only fall
                                                // back to the resolver when nothing has been selected.
                                                val subscriptionId = submissionSim(thread)
                                                if (composerState.sending || selectedThread?.id != thread.id) return@ConversationScreenContent
                                                if (checked != null && !checked.stillMatches(thread.address, composerState.body, subscriptionId)) {
                                                    statusMessage = context.getString(R.string.multipart_changed)
                                                    return@ConversationScreenContent
                                                }
                                                if (subscriptionId == null) {
                                                    composerState = composerState.copy(error = ComposerError.MissingSimSelection)
                                                    return@ConversationScreenContent
                                                }
                                                val readyState = if (composerState.selectedSubscriptionId != subscriptionId) {
                                                    composerState.copy(selectedSubscriptionId = subscriptionId)
                                                } else {
                                                    composerState
                                                }
                                                val state = composerReducer.reduce(readyState, SmsComposerEvent.SendRequested)
                                                if (state.error != null) {
                                                    composerState = state
                                                    return@ConversationScreenContent
                                                }
                                                if (!isDefaultSms) {
                                                    // A non-default SMS app can't write to the system SMS store, so the
                                                    // send would throw. Guide the user back to the role instead of crashing.
                                                    // The sending=true state is deliberately NOT published here: nothing
                                                    // would ever clear it and Send would stay disabled forever (B-09).
                                                    statusMessage = "Set Kheyr as your default SMS app to send messages."
                                                    return@ConversationScreenContent
                                                }
                                                composerState = state
                                                val text = state.body.trim()
                                                val submittedDraftStore = draftStore
                                                if (undoSendEnabled) {
                                                    scope.launch {
                                                        val staged = withContext(Dispatchers.IO) {
                                                            runCatching {
                                                                submittedDraftStore?.queueUndoSend(thread.id, thread.address, subscriptionId, state.body,
                                                                    System.currentTimeMillis()) { com.kheyr.sms.scheduled.ScheduledSmsAlarms.arm(context, it) } == true
                                                            }.getOrDefault(false)
                                                        }
                                                        if (selectedThread?.id == thread.id) {
                                                            val current = if (staged && composerState.body == state.body)
                                                                submittedDraftStore?.read(thread.id) ?: state.body else composerState.body
                                                            composerState = composerState.copy(body = current, sending = false,
                                                                error = if (staged) null else ComposerError.SendFailed)
                                                        }
                                                        if (!staged) statusMessage = context.getString(R.string.undo_send_error)
                                                    }
                                                    return@ConversationScreenContent
                                                }
                                                scope.launch {
                                                    // Hoisted so the catch can resolve a row that was already persisted.
                                                    var persistedTelephonyId: Long? = null
                                                    try {
                                                        sender.sendNew(repository, SmsSendRequest(thread.address, text, subscriptionId)) {
                                                            persistedTelephonyId = it
                                                        }
                                                    } catch (t: Exception) {
                                                        if (t is kotlinx.coroutines.CancellationException) throw t
                                                        // The row is already stored as "sending", but send() threw before the
                                                        // telephony stack accepted it, so no PendingIntent was ever registered
                                                        // and SmsSendStatusReceiver will never resolve it. Left alone the bubble
                                                        // spins on "Sending" forever with no Retry, because showRetry is driven
                                                        // by MessageStatus.Failed. Mark it failed so the user can retry.
                                                        persistedTelephonyId?.let { id ->
                                                            runCatching { withContext(Dispatchers.IO) { repository.markFailed(id) } }
                                                        }
                                                        // BodyChanged clears `error` but not `sending`, so without this the
                                                        // Send button stays disabled until the chat is reopened (B-09).
                                                        if (selectedThread?.id == thread.id) {
                                                            composerState = composerReducer.reduce(composerState, SmsComposerEvent.SendFailed)
                                                        }
                                                        statusMessage = "Couldn't send the message. Make sure Kheyr is your default SMS app."
                                                        val updated = repository.loadLocalMessages(thread.id)
                                                        if (selectedThread?.id == thread.id) messages = updated
                                                        return@launch
                                                    }
                                                    completeSubmittedDraft(submittedDraftStore, thread.id, state.body)
                                                    val updated = repository.loadLocalMessages(thread.id)
                                                    if (selectedThread?.id == thread.id) messages = updated
                                                    refreshThreadsLocal()
                                                }
                                            },
                                            onRetry = { messageId ->
                                                val message = messages.firstOrNull { it.id == messageId } ?: return@ConversationScreenContent
                                                val telephonyId = message.telephonyId ?: return@ConversationScreenContent
                                                val active = simRepository.activeSims()
                                                sims = active
                                                val retryVia = ComposerSimResolver.retry(active, message.simSlot, rememberedSendingSim, chosenSendingSim)
                                                if (retryVia == null) {
                                                    composerState = composerState.copy(error = ComposerError.MissingSimSelection)
                                                    return@ConversationScreenContent
                                                }
                                                val retryDraft = composerState.body.takeIf { it.trim() == message.body }
                                                val submittedDraftStore = draftStore
                                                if (!isDefaultSms) {
                                                    statusMessage = "Set Kheyr as your default SMS app to send messages."
                                                    return@ConversationScreenContent
                                                }
                                                scope.launch {
                                                    try {
                                                        repository.markSending(telephonyId, retryVia.takeIf { it != message.simSlot })
                                                        sender.send(SmsSendRequest(message.address, message.body, retryVia, telephonyId))
                                                    } catch (t: Exception) {
                                                        if (t is kotlinx.coroutines.CancellationException) throw t
                                                        // send() throws on an undialable recipient or a revoked SEND_SMS;
                                                        // uncaught here it would kill the process (B-10). markSending has
                                                        // already moved the row out of Failed, so put it back: otherwise one
                                                        // failed retry turns a retryable message into a permanent "Sending".
                                                        runCatching { withContext(Dispatchers.IO) { repository.markFailed(telephonyId) } }
                                                        if (selectedThread?.id == thread.id) {
                                                            composerState = composerReducer.reduce(composerState, SmsComposerEvent.SendFailed)
                                                        }
                                                        statusMessage = "Couldn't send the message. Make sure Kheyr is your default SMS app."
                                                        val updated = repository.loadLocalMessages(thread.id)
                                                        if (selectedThread?.id == thread.id) messages = updated
                                                        return@launch
                                                    }
                                                    retryDraft?.let { completeSubmittedDraft(submittedDraftStore, thread.id, it) }
                                                    repository.syncTelephonyMessagesByIds(listOf(telephonyId))
                                                    val updated = repository.loadLocalMessages(thread.id)
                                                    if (selectedThread?.id == thread.id) messages = updated
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                            }
                        }
                        AppScreen.SettingsDetail -> settingsCategory?.let { category ->
                            SettingsDetailScreen(
                                searchTopic = settingsSearchTopic,
                                category = category,
                                onOpenStorageThread = { id ->
                                    scope.launch {
                                        val thread = repository.loadLocalThread(id)
                                        if (thread != null && screen == AppScreen.SettingsDetail) {
                                            openConversation(contactRepository.enrichThreads(listOf(thread)).firstOrNull() ?: thread)
                                        }
                                    }
                                },
                                notificationSettings = notificationSettings,
                                resumeSignal = resumeNonce,
                                themePreference = themePreference,
                                syncEnabled = syncEnabled,
                                plaintextSyncEnabled = plaintextSyncEnabled,
                                onPlaintextSyncChange = { enabled ->
                                    plaintextSyncEnabled = enabled
                                    preferences.plaintextUploads = enabled
                                },
                                backupUnmeteredOnly = backupUnmeteredOnly,
                                onBackupUnmeteredOnlyChange = { enabled ->
                                    preferences.backupUnmeteredOnly = enabled
                                    backupUnmeteredOnly = enabled
                                    KheyrWorkerScheduler.scheduleSync(context, syncEnabled)
                                    scope.launch { KheyrWorkerScheduler.updateManualConstraints(context) }
                                },
                                // Sync uploads to an account; without one the toggle would start a
                                // 15-minute worker that can never upload anything (B-03).
                                signedIn = signedIn,
                                defaultSub = defaultSendingSim,
                                onMessageTextSizeChange = { size ->
                                    messageTextSize = size
                                    preferences.messageTextSize = size
                                },
                                onCompactInboxChange = {
                                    compactInbox = it
                                    preferences.compactInbox = it
                                },
                                chatCalendar = chatCalendar,
                                onChatCalendarChange = {
                                    preferences.chatCalendar = it
                                    chatCalendar = it
                                },
                                askForSendingSim = askForSendingSim,
                                confirmMultipartSms = confirmMultipartSms,
                                undoSendEnabled = undoSendEnabled,
                                onUndoSendChange = { undoSendEnabled = it; preferences.undoSendEnabled = it },
                                onConfirmMultipartChange = {
                                    preferences.confirmMultipartSms = it
                                    confirmMultipartSms = it
                                },
                                sims = sims,
                                directMessagesEnabled = preferences.directMessagesEnabled,
                                screenPrivacy = screenPrivacy,
                                reviewMessageLinks = reviewMessageLinks,
                                onReviewLinksChange = { enabled ->
                                    preferences.reviewMessageLinks = enabled
                                    reviewMessageLinks = enabled
                                },
                                hideInboxPreviews = hideInboxPreviews,
                                concealVerificationBubbles = concealVerificationBubbles,
                                onConcealVerificationChange = {
                                    preferences.concealVerificationBubbles = it
                                    concealVerificationBubbles = it
                                },
                                onHideInboxPreviewsChange = { hide ->
                                    preferences.hideInboxPreviews = hide
                                    hideInboxPreviews = hide
                                },
                                blockedSenders = blockedSenders,
                                onUnblockSender = { key ->
                                    preferences.setBlockedSender(key, false)
                                    blockedSenders = preferences.blockedSenders()
                                },
                                onScreenPrivacyChange = { enabled ->
                                    onScreenPrivacyChange(enabled)
                                    preferences.screenPrivacy = enabled
                                    screenPrivacy = enabled
                                },
                                spamAutoDeleteDays = spamRetentionDays,
                                loadCleanupPreview = repository::spamCleanupPreview,
                                loadSpamSummary = repository::spamFolderSummary,
                                onReviewSpam = {
                                    threadSelection = threadSelection.clear()
                                    searchQuery = ""
                                    threadListFilter = ThreadListFilter.All
                                    requestedLastSim = null
                                    chatFolder = ChatFolder.Spam
                                    selectedTab = MainTab.Chats
                                    screen = AppScreen.Main
                                },
                                onRescanSpam = { screen = AppScreen.SpamRescan },
                                onNotificationChange = { updated ->
                                    val previous = notificationSettings
                                    notificationSettings = updated
                                    preferences.saveNotificationSettings(updated)
                                    if (previous.hideOnLockScreen != updated.hideOnLockScreen || previous.contentMode != updated.contentMode) {
                                        IncomingSmsNotifications.updatePrivacy(context, updated)
                                    }
                                },
                                onThemeChange = { themePreference = it; preferences.themePreference = it },
                                onSyncChange = { enabled ->
                                    if (enabled && preferences.authTokens().first == null) {
                                        statusMessage = "Sign in from the Profile tab before enabling sync."
                                    } else {
                                        syncEnabled = enabled
                                        preferences.saveSyncSettings(preferences.syncSettings().copy(enabled = enabled))
                                        // Nothing is queued while sync is off, so arm the one-time
                                        // backfill again on the way down. Without this, re-enabling
                                        // sync leaves everything received during the off period
                                        // permanently absent from the cloud.
                                        if (!enabled) preferences.initialBackfillDone = false
                                        KheyrWorkerScheduler.scheduleAll(context, enabled)
                                    }
                                },
                                onDefaultSimChange = { choice ->
                                    askForSendingSim = choice == null
                                    preferences.askSimForNewConversations = askForSendingSim
                                    if (choice != null) {
                                        defaultSendingSim = choice
                                        preferences.defaultSubscriptionId = choice
                                    }
                                },
                                onDirectMessagesChange = { preferences.directMessagesEnabled = it },
                                onSpamAutoDeleteChange = {
                                    preferences.spamAutoDeleteDays = it
                                    spamRetentionDays = it
                                },
                                // Both used to run OkHttp straight from the click handler, i.e. on the
                                // main thread, where every call fails with NetworkOnMainThreadException
                                // and reported the wrong reason (B-11).
                                onDeleteCloudData = {
                                    if (!ApiConfig.isConfigured) {
                                        statusMessage = "Configure API base URL first"
                                    } else {
                                        scope.launch(Dispatchers.IO) {
                                            val deleted = api.deleteCloudData()
                                            withContext(Dispatchers.Main) {
                                                statusMessage = if (deleted) "Cloud data deletion requested" else "Cloud data deletion failed — check your connection"
                                            }
                                        }
                                    }
                                },
                                onExportCloudData = exportCloudData,
                            )
                        }
                        AppScreen.DesktopSync -> DesktopSyncScreen(api = api, signedIn = signedIn, onStatus = { statusMessage = it })
                        AppScreen.Help -> HelpScreen()
                        AppScreen.SpamRescan -> SpamRescanScreen(
                            load = {
                                withContext(Dispatchers.IO) {
                                    val active = CheckSpamRules(context).active()
                                    // Same contact test as the receive path, built once for the whole
                                    // scan instead of querying the contacts provider per message.
                                    val contactKeys = contactRepository.loadContacts()
                                        .mapTo(mutableSetOf()) { PhoneNumberNormalizer.matchKey(it.phoneNumber) }
                                    val messages = repository.spamRescanMessages(active.version)
                                    SpamRuleRescan().scan(messages, active) { sender ->
                                        PhoneNumberNormalizer.matchKey(sender) in contactKeys
                                    }
                                }
                            },
                            apply = { assessments, threads -> repository.applySpamRescan(assessments, threads) },
                            onApplied = { moved ->
                                statusMessage = if (moved > 0) {
                                    context.resources.getQuantityString(R.plurals.spam_rescan_applied, moved, moved)
                                } else {
                                    context.getString(R.string.spam_rescan_applied_none)
                                }
                                refreshThreadsLocal()
                                screen = AppScreen.SettingsDetail
                                settingsCategory = SettingsCategory.SpamProtection
                                selectedTab = MainTab.Settings
                            },
                            onBack = { navigateBack() },
                        )
                    }
                }

                // The inbox top bar slides/fades in sync with the inbox<->conversation content
                // slide (tween 300) instead of popping the instant `screen` flips.
                AnimatedVisibility(
                    visible = showShellTopBar,
                    enter = fadeIn(tween(300)) + slideInHorizontally(tween(300)) { -it / 3 },
                    exit = fadeOut(tween(300)) + slideOutHorizontally(tween(300)) { -it / 3 },
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    GlassTopBar(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding(),
                    ) {
                        ShellTopAppBar(
                            screen = screen,
                            selectedTab = selectedTab,
                            chatFolder = chatFolder,
                            settingsCategory = settingsCategory,
                            selectedCount = if (screen == AppScreen.Main && selectedTab == MainTab.Chats) threadSelection.selectedThreadIds.size else 0,
                            selectionPinLabel = if (selectedThreadsForAction().all { it.isPinned }) "Unpin" else "Pin",
                            onSelectAll = if (searchQuery.isBlank() && threadSelection.selectedThreadIds.size < visibleThreadIds.size) ({
                                threadSelectionOverflowExpanded = false
                                threadSelection = threadSelection.selectAll(visibleThreadIds)
                            }) else null,
                            chatsOverflowExpanded = chatsOverflowExpanded,
                            selectionOverflowExpanded = threadSelectionOverflowExpanded,
                            onChatsOverflowDismiss = { chatsOverflowExpanded = false },
                            onChatsOverflowExpand = { chatsOverflowExpanded = true },
                            onSelectionOverflowDismiss = { threadSelectionOverflowExpanded = false },
                            onSelectionOverflowExpand = { threadSelectionOverflowExpanded = true },
                            onChatFolderSelected = { folder ->
                                chatFolder = folder
                                threadSelection = threadSelection.clear()
                                refreshThreadsLocal()
                            },
                            onOverflowAction = { action ->
                                when (action) {
                                    ChatsOverflowAction.Drafts -> showDrafts = true
                                    ChatsOverflowAction.SavedMessages -> messageCollection = MessageCollection.Saved
                                    ChatsOverflowAction.FailedMessages -> messageCollection = MessageCollection.Failed
                                    ChatsOverflowAction.Sort -> chooseOrder = true
                                    ChatsOverflowAction.Refresh -> syncDeviceInbox(true)
                                    ChatsOverflowAction.DesktopSync -> screen = AppScreen.DesktopSync
                                    ChatsOverflowAction.HelpFeedback -> screen = AppScreen.Help
                                    ChatsOverflowAction.Compose -> {
                                        newMessageQuery = ""
                                        screen = AppScreen.NewMessage
                                    }
                                }
                            },
                            onNavigateBack = { navigateBack() },
                            onSettingsBack = { screen = AppScreen.Main },
                            onSelectionClose = { threadSelection = threadSelection.clear() },
                            onSelectionAction = { threadSelectionOverflowExpanded = false; runThreadSelectionAction(it) },
                            onSelectionPin = { pinned -> threadSelectionOverflowExpanded = false; runThreadSelectionPin(pinned) },
                            onSearchFocus = { inboxSearchFocusRequester.requestFocus() },
                        )
                    }
                }

                // The conversation top bar slides in from the right with its content (and out with
                // it on back), using lastOpenedThread so it stays rendered through the exit slide.
                AnimatedVisibility(
                    visible = screen == AppScreen.Conversation,
                    enter = fadeIn(tween(300)) + slideInHorizontally(tween(300)) { it },
                    exit = fadeOut(tween(300)) + slideOutHorizontally(tween(300)) { it },
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    (selectedThread ?: lastOpenedThread)?.let { thread ->
                        val header = remember(thread, messages.size, sims) {
                            screenMapper.header(thread, messages.size, sims)
                        }
                        GlassTopBar(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding(),
                        ) {
                            ConversationTopBar(
                                thread = thread,
                                senderLabel = labels.assignedName(thread.address),
                                onEditLabel = { labelAddress = thread.address; labelsOpen = true },
                                headerSubtitle = header.subtitle,
                                // An alphanumeric sender ("VERIFY") has nothing to dial (B-34).
                                callEnabled = header.callEnabled,
                                modifier = Modifier.fillMaxWidth().onSizeChanged { size ->
                                    chatToolbarHeight = with(toolbarDensity) { size.height.toDp() }
                                },
                                onNavigateBack = { navigateBack() },
                                onSearchToggle = { conversationSearchActive = !conversationSearchActive },
                                onDatePickerOpen = if (messages.size > 1) ({ conversationDatePickerOpen = true }) else null,
                                onCall = {
                                    val uri = Uri.parse("tel:${thread.address}")
                                    context.startActivity(Intent(Intent.ACTION_DIAL, uri))
                                },
                            )
                        }
                    }
                }

                // The bottom nav slides down/fades out when leaving the inbox (e.g. opening a thread)
                // instead of vanishing instantly while the content slides.
                AnimatedVisibility(
                    visible = screen == AppScreen.Main,
                    enter = fadeIn(tween(300)) + slideInVertically(tween(300)) { it },
                    exit = fadeOut(tween(300)) + slideOutVertically(tween(300)) { it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    KheyrBottomNav(
                        selectedTab = selectedTab,
                        onTabSelected = { tab ->
                            selectedTab = tab
                            settingsCategory = null
                            // Selection UI is only shown on the Chats tab; clear it when leaving so the
                            // back handler doesn't swallow Back to dismiss an invisible selection.
                            threadSelection = threadSelection.clear()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding(),
                    )
                }

                AnimatedVisibility(
                    visible = statusMessage != null,
                    enter = fadeIn(tween(180)) + slideInVertically(tween(240)) { it / 2 },
                    exit = fadeOut(tween(140)) + slideOutVertically(tween(200)) { it / 2 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(
                            bottom = when (screen) {
                                AppScreen.Main -> KheyrChromeInsets.bottomNav() + 6.dp
                                AppScreen.Conversation -> 104.dp
                                AppScreen.SpamRescan -> 104.dp
                                else -> 24.dp
                            },
                        ),
                ) {
                    statusMessage?.let { msg ->
                        KheyrToast(message = msg, onDismiss = { statusMessage = null })
                    }
                }
            }
            }
        }

        if (labelsOpen) SenderLabelsDialog(labelAddress, labels, labelDao) { labelsOpen = false }
        if (arrangingPins && screen == AppScreen.Main && chatFolder == ChatFolder.Pinned) {
            val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
            val initial = remember(threads, conversationOrder, manualPinOrder, locale) {
                com.kheyr.sms.domain.ThreadSorter.sortGroup(threads.filter { it.isPinned && !it.isArchived && !it.isSpam },
                    if (manualPinOrder) com.kheyr.sms.domain.ConversationOrder.Latest else conversationOrder, locale, true)
            }
            PinOrderDialog(initial, manualPinOrder, repository::savePinOrder, onSaved = { manual ->
                manualPinOrder = manual
                preferences.manualPinOrder = manual
                arrangingPins = false
                refreshThreadsLocal()
            }, dismiss = { arrangingPins = false })
        }
        if (chooseOrder && screen == AppScreen.Main) {
            ConversationOrderDialog(conversationOrder, onDismiss = { chooseOrder = false }) { selected ->
                chooseOrder = false
                if (selected != conversationOrder) {
                    conversationOrder = selected
                    preferences.conversationOrder = selected
                    if (searchQuery.isBlank()) scope.launch { threadListState.scrollToItem(0) }
                }
            }
        }
        if (showDrafts && screen == AppScreen.Main) {
            ConversationDraftList(app, repository, hideInboxPreviews, onDismiss = { showDrafts = false }, onOpen = { draft ->
                showDrafts = false
                if (draft.address.isBlank()) {
                    chooseDraftRecipient = draft.threadId
                    pendingSharedBody = null
                    newMessageQuery = ""
                    screen = AppScreen.NewMessage
                } else {
                    val thread = threads.firstOrNull { it.id == draft.threadId } ?: SmsThread(
                        id = draft.threadId, address = draft.address, displayName = draft.displayName.ifBlank { draft.address },
                        lastMessage = "", lastMessageAt = Instant.ofEpochMilli(draft.updated),
                    )
                    openConversation(thread)
                }
            })
        }
        messageCollection?.takeIf { screen == AppScreen.Main }?.let { collection ->
            MessageCollectionDialog(collection, hideInboxPreviews, onDismiss = { messageCollection = null }, onOpen = { item ->
                messageCollection = null
                val thread = threads.firstOrNull { it.id == item.threadId } ?: SmsThread(
                    id = item.threadId, address = item.address, displayName = item.displayName,
                    lastMessage = "", lastMessageAt = item.timestamp, simSlot = item.simSlot,
                )
                openConversation(thread, messageId = item.id)
            })
        }
        bulkDeleteCandidates?.let { candidates ->
            BulkDeleteConfirmation(
                candidates = candidates,
                visibleSelection = threadSelection.selectedThreadIds.intersect(visibleThreadIds),
                loadTargets = {
                    val messagesToDelete = repository.captureMessageIds(candidates)
                    val conversationIds = messagesToDelete.mapTo(mutableSetOf()) { it.threadId }
                    val drafts = conversationIds.mapNotNull { id -> draftAtDeletion(id)?.let { id to it } }.toMap()
                    BulkDeleteTargets(conversationIds, messagesToDelete.map { it.id }, drafts)
                },
                onDismiss = { bulkDeleteCandidates = null },
                onConfirm = { captured ->
                    bulkDeleteCandidates = null
                    if (captured.threads == threadSelection.selectedThreadIds.intersect(visibleThreadIds)) {
                        threadSelection = threadSelection.clear()
                        scope.launch {
                            try {
                                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                                    for (ids in captured.messages.chunked(500)) repository.deleteMessagesByIds(ids)
                                    captured.drafts.forEach { (id, body) -> app.conversationDrafts.clearSubmitted(id, body) }
                                }
                            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                            catch (_: Exception) { statusMessage = context.getString(R.string.bulk_delete_failed) }
                            finally { refreshThreadsLocal() }
                        }
                    }
                },
            )
        }

        if (openScheduleReview && preferences.onboardingComplete && screen != AppScreen.Onboarding) {
            ScheduledOutboxButton(openFromNotification = true, onDismiss = onScheduleReviewDismissed)
        }
        schedulingDraft?.let { scheduled ->
            ScheduleMessageEditor(scheduled, false, onDismiss = { schedulingDraft = null }, onSaved = {
                completeSubmittedDraft(draftStore, scheduled.threadId, scheduled.body)
                schedulingDraft = null
                statusMessage = context.getString(R.string.schedule_saved)
            })
        }

        showThreadMenu?.let { thread ->
            val folder = chatFolder.toThreadFolder()
            val contactNumber = remember(thread.address) { PhoneNumberNormalizer.dialableAddress(thread.address, minDigits = 3) }
            var unknownSender by remember(thread.address, contactsPermissionGranted) { mutableStateOf(false) }
            LaunchedEffect(thread.address, contactsPermissionGranted) {
                if (contactNumber != null && contactsPermissionGranted) {
                    unknownSender = try {
                        contactRepository.lookupProfile(thread.address) == null
                    } catch (_: SecurityException) {
                        false
                    }
                }
            }
            ThreadActionDialog(
                thread = thread,
                onSenderLabel = { showThreadMenu = null; labelAddress = thread.address; labelsOpen = true },
                blocked = preferences.isBlockedSender(thread.address),
                promotionsSilent = preferences.silencesPromotions(thread.address),
                snoozeUntil = preferences.activeSnoozeUntil(thread.id),
                onSnoozeChanged = { until ->
                    preferences.setSnoozeUntil(thread.id, until)
                    showThreadMenu = null
                    threadSelection = threadSelection.clear()
                    statusMessage = context.getString(if (until == null) R.string.snooze_removed else R.string.snooze_saved)
                },
                onTogglePromotions = {
                    val enabled = !preferences.silencesPromotions(thread.address)
                    preferences.setSilencePromotions(thread.address, enabled)
                    showThreadMenu = null
                    threadSelection = threadSelection.clear()
                    statusMessage = context.getString(if (enabled) R.string.promotions_now_silent else R.string.promotions_sound_restored)
                },
                onDismiss = { showThreadMenu = null },
                onAddContact = if (unknownSender && contactNumber != null) ({
                    val insert = Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
                        .putExtra(ContactsContract.Intents.Insert.PHONE, contactNumber)
                        .putExtra("finishActivityOnSaveCompleted", true)
                    try {
                        addContactLauncher.launch(insert)
                        showThreadMenu = null
                        threadSelection = threadSelection.clear()
                    } catch (_: ActivityNotFoundException) {
                        statusMessage = context.getString(R.string.contact_editor_unavailable)
                    }
                }) else null,
                onExport = {
                    showThreadMenu = null
                    threadSelection = threadSelection.clear()
                    exportConversation(thread.id)
                },
                onToggleBlock = {
                    // The notifier already suppresses blocked senders; nothing ever wrote the set (B-19).
                    val blocked = !preferences.isBlockedSender(thread.address)
                    preferences.setBlockedSender(thread.address, blocked)
                    blockedSenders = preferences.blockedSenders()
                    showThreadMenu = null
                    threadSelection = threadSelection.clear()
                    statusMessage = if (blocked) {
                        "Notifications from ${thread.address} are blocked"
                    } else {
                        "Notifications from ${thread.address} are allowed again"
                    }
                },
                onAction = action@{ action ->
                    showThreadMenu = null
                    threadSelection = threadSelection.clear()
                    if (action == ThreadBulkAction.Archive || action == ThreadBulkAction.Delete || action == ThreadBulkAction.MarkSpam) {
                        archiveUndoTickets.remove(thread.id)
                    }
                    if (action == ThreadBulkAction.MarkUnread && thread.id !in visibleThreadIds) return@action
                    if (action == ThreadBulkAction.Delete) {
                        deleteThreadWithUndo(thread)
                    } else {
                        threads = ThreadListOptimisticUpdate.applyAction(threads, thread, action)
                        threads = ThreadListOptimisticUpdate.filterForFolder(threads, folder)
                        scope.launch {
                            when (action) {
                                ThreadBulkAction.MarkRead -> repository.markThreadRead(thread.id)
                                ThreadBulkAction.MarkUnread -> {
                                    if (!repository.markThreadUnread(thread.id)) statusMessage = context.getString(R.string.thread_unread_no_change)
                                    refreshThreadsLocal()
                                }
                                ThreadBulkAction.Archive -> repository.updateArchived(thread.id, !thread.isArchived)
                                ThreadBulkAction.MarkSpam -> repository.updateSpam(thread.id, !thread.isSpam)
                                ThreadBulkAction.Mute -> repository.updateMuted(thread.id, !thread.isMuted)
                                ThreadBulkAction.Delete -> Unit
                            }
                        }
                    }
                },
                onPin = {
                    showThreadMenu = null
                    threadSelection = threadSelection.clear()
                    val pinned = !thread.isPinned
                    val updated = ThreadListOptimisticUpdate.applyPin(threads, thread, pinned)
                    threads = if (folder == ThreadFolder.Inbox) {
                        ThreadSorter.inboxThreads(updated)
                    } else {
                        updated.sortedWith(
                            compareByDescending<SmsThread> { it.isPinned }
                                .thenByDescending { it.pinnedAt }
                                .thenByDescending { it.lastMessageAt },
                        )
                    }
                    threads = ThreadListOptimisticUpdate.filterForFolder(threads, folder)
                    scope.launch { repository.updatePinned(thread.id, pinned) }
                },
            )
        }
    }
}

/**
 * Recovery banner for a default-SMS role or SMS permission lost after onboarding (B-16). Dismissible,
 * and re-shown by the resume check when the role disappears again.
 */
@Composable
private fun AccessRecoveryBanner(
    isDefaultSms: Boolean,
    smsPermissionGranted: Boolean,
    roleWasRemoved: Boolean,
    onMakeDefault: () -> Unit,
    onGrantPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KheyrIconTile(
                icon = Icons.Default.Warning,
                tint = MaterialTheme.colorScheme.error,
                size = 40.dp,
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "SMS access lost",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = when {
                        roleWasRemoved -> "Kheyr is no longer your default SMS app, so it can't receive or send messages."
                        !isDefaultSms -> "Kheyr isn't your default SMS app, so it can't receive or send messages."
                        else -> "SMS permission is missing, so conversations can't be loaded."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!isDefaultSms) {
                        TextButton(onClick = onMakeDefault, contentPadding = PaddingValues(end = 12.dp)) {
                            Text("Make default", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (!smsPermissionGranted) {
                        TextButton(onClick = onGrantPermission, contentPadding = PaddingValues(end = 12.dp)) {
                            Text("Grant permission", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) {
                        Text(
                            "Dismiss",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.7f),
                        )
                    }
                }
            }
        }
    }
}


/**
 * Clears the signed-in sync state locally (tokens, phone, sync device, backfill flag).
 *
 * `onboardingComplete` deliberately stays true: the sync account is optional and signing out of it
 * changes neither the default-SMS role nor any permission, so replaying onboarding would be a
 * pointless dead end (B-20). Clearing initialBackfillDone makes a later sign-in backfill again.
 */
private suspend fun clearLocalSession(context: android.content.Context, preferences: AppPreferences) {
    preferences.clearAuthTokens()
    preferences.userPhone = null
    preferences.saveSyncSettings(com.kheyr.sms.sync.SyncSettings())
    preferences.initialBackfillDone = false
    preferences.saveSyncCursor(null)
    // The queue holds plaintext bodies queued by the account that is signing out. Leaving them would
    // upload one person's messages under whoever signs in next on this device.
    com.kheyr.sms.worker.BackupRuns.exclusive {
        runCatching { AppDatabase.getInstance(context).syncQueueDao().deleteAll() }
    }
}

/** Launches an intent, ignoring the case where no app can handle it (avoids ActivityNotFoundException crashes). */
internal fun android.content.Context.safeStartActivity(intent: Intent) {
    runCatching { startActivity(intent) }
}

private fun requiredPermissions(): Array<String> = buildList {
    add(Manifest.permission.READ_SMS); add(Manifest.permission.RECEIVE_SMS); add(Manifest.permission.SEND_SMS)
    add(Manifest.permission.READ_CONTACTS); add(Manifest.permission.READ_PHONE_STATE)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

internal fun formatMessageTime(instant: Instant): String = JalaliDateFormatter.format(instant)

@Composable internal fun threadListFilterLabel(filter: ThreadListFilter): String = when (filter) {
    ThreadListFilter.All -> "All"
    ThreadListFilter.Unread -> "Unread"
    ThreadListFilter.NeedsReply -> androidx.compose.ui.res.stringResource(R.string.needs_reply_filter)
    ThreadListFilter.Contacts -> androidx.compose.ui.res.stringResource(R.string.app_nav_contacts)
    ThreadListFilter.UnknownSenders -> androidx.compose.ui.res.stringResource(R.string.unknown_filter)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShellTopAppBar(
    screen: AppScreen,
    selectedTab: MainTab,
    chatFolder: ChatFolder,
    settingsCategory: SettingsCategory?,
    selectedCount: Int,
    selectionPinLabel: String,
    onSelectAll: (() -> Unit)?,
    chatsOverflowExpanded: Boolean,
    selectionOverflowExpanded: Boolean,
    onChatsOverflowDismiss: () -> Unit,
    onChatsOverflowExpand: () -> Unit,
    onSelectionOverflowDismiss: () -> Unit,
    onSelectionOverflowExpand: () -> Unit,
    onChatFolderSelected: (ChatFolder) -> Unit,
    onOverflowAction: (ChatsOverflowAction) -> Unit,
    onNavigateBack: () -> Unit,
    onSettingsBack: () -> Unit,
    onSelectionClose: () -> Unit,
    onSelectionAction: (ThreadBulkAction) -> Unit,
    onSelectionPin: (Boolean) -> Unit,
    onSearchFocus: () -> Unit,
) {
    val selectionMode = selectedCount > 0
    val title = when {
        selectionMode -> "$selectedCount selected"
        screen == AppScreen.SettingsDetail -> settingsCategory?.let { settingsDisplayTitle(it) } ?: "Settings"
        screen == AppScreen.SpamRescan -> androidx.compose.ui.res.stringResource(R.string.spam_rescan_screen_title)
        screen == AppScreen.DesktopSync -> "Desktop sync"
        screen == AppScreen.Help -> "Help & feedback"
        screen == AppScreen.Main -> when (selectedTab) {
            MainTab.Chats -> "Kheyr"
            MainTab.Contacts, MainTab.Settings, MainTab.Profile -> selectedTab.localizedTitle()
        }
        else -> "Kheyr"
    }
    val subtitle = when {
        selectionMode -> "Tap to add more"
        screen == AppScreen.SettingsDetail -> "Settings"
        screen == AppScreen.SpamRescan -> androidx.compose.ui.res.stringResource(R.string.spam_rescan_screen_subtitle)
        screen == AppScreen.DesktopSync -> "Link a computer"
        screen == AppScreen.Help -> "We read every message"
        screen == AppScreen.Main -> when (selectedTab) {
            MainTab.Chats -> chatFolder.title
            MainTab.Contacts -> "Your address book"
            MainTab.Settings -> "Private by default"
            MainTab.Profile -> "Your account"
        }
        else -> null
    }

    KheyrTopBar(
        title = title,
        subtitle = subtitle,
        leading = when {
            selectionMode -> {
                {
                    KheyrIconButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Clear selection",
                        onClick = onSelectionClose,
                    )
                }
            }
            screen == AppScreen.SettingsDetail -> {
                {
                    KheyrIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        onClick = onSettingsBack,
                    )
                }
            }
            screen == AppScreen.DesktopSync || screen == AppScreen.Help || screen == AppScreen.SpamRescan -> {
                {
                    KheyrIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        onClick = onNavigateBack,
                    )
                }
            }
            screen == AppScreen.Main && selectedTab == MainTab.Chats -> {
                { KheyrMark(size = 34.dp) }
            }
            screen == AppScreen.Main -> {
                {
                    KheyrIconTile(
                        icon = when (selectedTab) {
                            MainTab.Chats -> KheyrIcons.Chat
                            MainTab.Contacts -> KheyrIcons.Contacts
                            MainTab.Settings -> Icons.Default.Settings
                            MainTab.Profile -> KheyrIcons.Profile
                        },
                        size = 38.dp,
                    )
                }
            }
            else -> null
        },
        actions = {
            if (selectionMode) {
                KheyrIconButton(
                    icon = Icons.Default.Check,
                    contentDescription = "Mark read",
                    onClick = { onSelectionAction(ThreadBulkAction.MarkRead) },
                )
                KheyrIconButton(
                    icon = KheyrIcons.Archive,
                    contentDescription = "Archive",
                    onClick = { onSelectionAction(ThreadBulkAction.Archive) },
                )
                KheyrIconButton(
                    icon = Icons.Default.Delete,
                    contentDescription = "Delete",
                    onClick = { onSelectionAction(ThreadBulkAction.Delete) },
                    tint = MaterialTheme.colorScheme.error,
                )
                Box {
                    KheyrIconButton(
                        icon = Icons.Default.MoreVert,
                        contentDescription = "More selection actions",
                        onClick = onSelectionOverflowExpand,
                    )
                    KheyrDropdownMenu(
                        expanded = selectionOverflowExpanded,
                        onDismissRequest = onSelectionOverflowDismiss,
                    ) {
                        if (onSelectAll != null) {
                            DropdownMenuItem(
                                text = { Text(androidx.compose.ui.res.stringResource(R.string.select_all_conversations)) },
                                onClick = onSelectAll,
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(selectionPinLabel) },
                            leadingIcon = { Icon(KheyrIcons.Pin, contentDescription = null) },
                            onClick = { onSelectionPin(selectionPinLabel == "Pin") },
                        )
                        DropdownMenuItem(
                            text = { Text("Mark read") },
                            leadingIcon = { Icon(Icons.Default.Check, contentDescription = null) },
                            onClick = { onSelectionAction(ThreadBulkAction.MarkRead) },
                        )
                        DropdownMenuItem(
                            text = { Text(androidx.compose.ui.res.stringResource(R.string.thread_mark_unread)) },
                            onClick = { onSelectionAction(ThreadBulkAction.MarkUnread) },
                        )
                        DropdownMenuItem(
                            text = { Text("Mark spam") },
                            leadingIcon = { Icon(Icons.Default.Warning, contentDescription = null) },
                            onClick = { onSelectionAction(ThreadBulkAction.MarkSpam) },
                        )
                        DropdownMenuItem(
                            text = { Text("Mute") },
                            leadingIcon = { Icon(KheyrIcons.Mute, contentDescription = null) },
                            onClick = { onSelectionAction(ThreadBulkAction.Mute) },
                        )
                    }
                }
            } else if (screen == AppScreen.Main && selectedTab == MainTab.Chats) {
                ScheduledOutboxButton()
                KheyrIconButton(
                    icon = Icons.Default.Search,
                    contentDescription = "Search conversations",
                    onClick = onSearchFocus,
                )
                Box {
                    KheyrIconButton(
                        icon = Icons.Default.MoreVert,
                        contentDescription = "Menu",
                        onClick = onChatsOverflowExpand,
                    )
                    KheyrDropdownMenu(
                        expanded = chatsOverflowExpanded,
                        onDismissRequest = onChatsOverflowDismiss,
                    ) {
                        Text(
                            text = "FOLDERS",
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        MainNavigationModel.chatFolders().forEach { folder ->
                            DropdownMenuItem(
                                text = { Text(folder.title) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = when (folder) {
                                            ChatFolder.All -> KheyrIcons.Chat
                                            ChatFolder.Spam -> Icons.Default.Warning
                                            ChatFolder.Archived -> KheyrIcons.Archive
                                            ChatFolder.Pinned -> KheyrIcons.Pin
                                        },
                                        contentDescription = null,
                                    )
                                },
                                trailingIcon = {
                                    if (chatFolder == folder) {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                },
                                onClick = {
                                    onChatsOverflowDismiss()
                                    onChatFolderSelected(folder)
                                },
                            )
                        }
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        )
                        MainNavigationModel.overflowActions().forEach { action ->
                            DropdownMenuItem(
                                text = { Text(when (action) {
                                    ChatsOverflowAction.Drafts -> androidx.compose.ui.res.stringResource(R.string.conversation_drafts)
                                    ChatsOverflowAction.SavedMessages -> androidx.compose.ui.res.stringResource(R.string.saved_messages)
                                    ChatsOverflowAction.FailedMessages -> androidx.compose.ui.res.stringResource(R.string.failed_messages)
                                    ChatsOverflowAction.Sort -> androidx.compose.ui.res.stringResource(R.string.sort_conversations)
                                    ChatsOverflowAction.Refresh -> androidx.compose.ui.res.stringResource(R.string.inbox_refresh)
                                    else -> action.title
                                }) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = when (action) {
                                            ChatsOverflowAction.Drafts -> KheyrIcons.Compose
                                            ChatsOverflowAction.SavedMessages -> Icons.Default.Star
                                            ChatsOverflowAction.FailedMessages -> Icons.Default.Warning
                                            ChatsOverflowAction.Sort -> KheyrIcons.ArrowDown
                                            ChatsOverflowAction.Refresh -> Icons.Default.Refresh
                                            ChatsOverflowAction.DesktopSync -> KheyrIcons.Monitor
                                            ChatsOverflowAction.HelpFeedback -> KheyrIcons.Help
                                            ChatsOverflowAction.Compose -> KheyrIcons.Compose
                                        },
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    onChatsOverflowDismiss()
                                    onOverflowAction(action)
                                },
                            )
                        }
                    }
                }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KheyrDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(22.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 12.dp,
        content = content,
    )
}
