package com.kheyr.sms.preferences

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.kheyr.sms.contacts.PhoneNumberNormalizer
import com.kheyr.sms.domain.SpamRule
import com.kheyr.sms.domain.ConversationOrder
import com.kheyr.sms.domain.SpamRuleSet
import com.kheyr.sms.domain.SpamRuleType
import com.kheyr.sms.settings.NotificationContentMode
import com.kheyr.sms.settings.NotificationSettings
import com.kheyr.sms.settings.QuietHours
import com.kheyr.sms.settings.ThemePreference
import com.kheyr.sms.settings.UnknownSenderNotificationMode
import com.kheyr.sms.sync.SyncSettings
import com.kheyr.sms.util.ChatCalendar
import java.time.Instant
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

data class BlockedSenderEntry(val key: String, val address: String?)

class AppPreferences(context: Context) {
    var baleSettingsCreated: Boolean
        get() = prefs.getBoolean("bale_settings_created", false)
        set(value) { check(prefs.edit().putBoolean("bale_settings_created", value).commit()) }

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var onboardingComplete: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_COMPLETE, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETE, value).apply()

    var conversationOrder: ConversationOrder
        get() {
            val stored = prefs.getString("conversation_order", null)
            return ConversationOrder.entries.firstOrNull { it.name == stored } ?: ConversationOrder.Latest
        }
        set(value) = prefs.edit().putString("conversation_order", value.name).apply()

    private fun simPreferenceKey(address: String): String {
        val normalized = PhoneNumberNormalizer.normalize(address)
        val canonical = when {
            normalized.matches(Regex("09[0-9]{9}")) -> "+98" + normalized.drop(1)
            normalized.startsWith("00") -> "+" + normalized.drop(2)
            else -> normalized
        }
        return "conversation_sim_" + com.kheyr.sms.ConversationShortcut.identity(canonical)
    }

    fun conversationSim(address: String): Int? =
        prefs.getInt(simPreferenceKey(address), -1).takeIf { it >= 0 }

    fun setConversationSim(address: String, subscriptionId: Int?) {
        require(subscriptionId == null || subscriptionId >= 0)
        val key = simPreferenceKey(address)
        prefs.edit().apply { if (subscriptionId == null) remove(key) else putInt(key, subscriptionId) }.apply()
    }

    var manualPinOrder: Boolean
        get() = prefs.getBoolean("manual_pin_order", false)
        set(value) = prefs.edit().putBoolean("manual_pin_order", value).apply()

    var syncOptInSkipped: Boolean
        get() = prefs.getBoolean(KEY_SYNC_OPT_IN_SKIPPED, false)
        set(value) = prefs.edit().putBoolean(KEY_SYNC_OPT_IN_SKIPPED, value).apply()

    var backupUnmeteredOnly: Boolean
        get() = prefs.getBoolean("backup_unmetered_only", false)
        set(value) = prefs.edit().putBoolean("backup_unmetered_only", value).apply()

    var spamDownloadPolicy: com.kheyr.sms.spam.SpamDownloadPolicy
        get() = com.kheyr.sms.spam.SpamDownloadPolicy.stored(prefs.getString("spam_download_network", null))
        set(value) = prefs.edit().putString("spam_download_network", value.name).apply()

    var themePreference: ThemePreference
        get() = runCatching { ThemePreference.valueOf(prefs.getString(KEY_THEME, ThemePreference.System.name)!!) }.getOrDefault(ThemePreference.System)
        set(value) = prefs.edit().putString(KEY_THEME, value.name).apply()

    var messageTextSize: Int
        get() = prefs.getInt("message_text_size", 16).coerceIn(14, 24)
        set(value) = prefs.edit().putInt("message_text_size", value.coerceIn(14, 24)).apply()

    var compactInbox: Boolean
        get() = prefs.getBoolean("compact_inbox_rows", false)
        set(value) = prefs.edit().putBoolean("compact_inbox_rows", value).apply()

    var chatCalendar: ChatCalendar
        get() {
            val stored = prefs.getString("chat_calendar", null)
            return ChatCalendar.entries.firstOrNull { it.name == stored } ?: ChatCalendar.Persian
        }
        set(value) = prefs.edit().putString("chat_calendar", value.name).apply()

    var defaultSubscriptionId: Int?
        get() = prefs.getInt(KEY_DEFAULT_SUB, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }
        set(value) = prefs.edit().apply {
            if (value == null) remove(KEY_DEFAULT_SUB) else putInt(KEY_DEFAULT_SUB, value)
        }.apply()

    var askSimForNewConversations: Boolean
        get() = prefs.getBoolean("ask_sim_for_new_conversations", false)
        set(value) = prefs.edit().putBoolean("ask_sim_for_new_conversations", value).apply()

    var confirmMultipartSms: Boolean
        get() = prefs.getBoolean("confirm_multipart_sms", false)
        set(value) = prefs.edit().putBoolean("confirm_multipart_sms", value).apply()

    var undoSendEnabled: Boolean
        get() = prefs.getBoolean("undo_send_enabled", false)
        set(value) = prefs.edit().putBoolean("undo_send_enabled", value).apply()

    var directMessagesEnabled: Boolean
        get() = prefs.getBoolean(KEY_DIRECT_MESSAGES, true)
        set(value) = prefs.edit().putBoolean(KEY_DIRECT_MESSAGES, value).apply()

    var reviewMessageLinks: Boolean
        get() = prefs.getBoolean("review_message_links", false)
        set(value) = prefs.edit().putBoolean("review_message_links", value).apply()

    var screenPrivacy: Boolean
        get() = prefs.getBoolean(KEY_SCREEN_PRIVACY, false)
        set(value) = prefs.edit().putBoolean(KEY_SCREEN_PRIVACY, value).apply()

    var hideInboxPreviews: Boolean
        get() = prefs.getBoolean("hide_inbox_previews", false)
        set(value) = prefs.edit().putBoolean("hide_inbox_previews", value).apply()

    var concealVerificationBubbles: Boolean
        get() = prefs.getBoolean("conceal_verification_bubbles", false)
        set(value) = prefs.edit().putBoolean("conceal_verification_bubbles", value).apply()

    /** The signed-in phone number (E.164), shown on the profile screen. Null when signed out. */
    var userPhone: String?
        get() = prefs.getString(KEY_USER_PHONE, null)
        set(value) = prefs.edit().apply { if (value == null) remove(KEY_USER_PHONE) else putString(KEY_USER_PHONE, value) }.apply()

    /** Latest FCM push token. Captured on refresh; sent to the backend during device registration. */
    var pushToken: String?
        get() = prefs.getString(KEY_PUSH_TOKEN, null)
        set(value) = prefs.edit().apply { if (value == null) remove(KEY_PUSH_TOKEN) else putString(KEY_PUSH_TOKEN, value) }.apply()

    /**
     * True once the one-off history backfill has been queued for sync (B-03). Reset on sign-out so a
     * new account backfills again.
     */
    var initialBackfillDone: Boolean
        get() = prefs.getBoolean(KEY_INITIAL_BACKFILL_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_INITIAL_BACKFILL_DONE, value).apply()

    var spamAutoDeleteDays: Int
        get() = prefs.getInt(KEY_SPAM_AUTO_DELETE_DAYS, 0)
        set(value) = prefs.edit().putInt(KEY_SPAM_AUTO_DELETE_DAYS, value).apply()

    fun notificationSettings(): NotificationSettings = NotificationSettings(
        hideOnLockScreen = prefs.getBoolean("hide_sms_on_lock_screen", false),
        contentMode = runCatching { NotificationContentMode.valueOf(prefs.getString(KEY_NOTIF_CONTENT, NotificationContentMode.ShowSenderAndPreview.name)!!) }
            .getOrDefault(NotificationContentMode.ShowSenderAndPreview),
        unknownSenderMode = runCatching { UnknownSenderNotificationMode.valueOf(prefs.getString(KEY_UNKNOWN_SENDER, UnknownSenderNotificationMode.Normal.name)!!) }
            .getOrDefault(UnknownSenderNotificationMode.Normal),
        vibrate = prefs.getBoolean(KEY_VIBRATE, true),
        globalRingtoneUri = prefs.getString(KEY_GLOBAL_RINGTONE, null),
        quietHours = QuietHours(
            enabled = prefs.getBoolean("quiet_hours_enabled", false),
            start = prefs.getInt("quiet_hours_start", 22 * 60).coerceIn(0, 1439),
            end = prefs.getInt("quiet_hours_end", 7 * 60).coerceIn(0, 1439),
        ),
    )

    fun saveNotificationSettings(settings: NotificationSettings) {
        prefs.edit()
            .putBoolean("hide_sms_on_lock_screen", settings.hideOnLockScreen)
            .putString(KEY_NOTIF_CONTENT, settings.contentMode.name)
            .putString(KEY_UNKNOWN_SENDER, settings.unknownSenderMode.name)
            .putBoolean(KEY_VIBRATE, settings.vibrate)
            .putBoolean("quiet_hours_enabled", settings.quietHours.enabled)
            .putInt("quiet_hours_start", settings.quietHours.start)
            .putInt("quiet_hours_end", settings.quietHours.end)
            .apply {
                if (settings.globalRingtoneUri == null) remove(KEY_GLOBAL_RINGTONE) else putString(KEY_GLOBAL_RINGTONE, settings.globalRingtoneUri)
            }
            .apply()
    }

    fun syncSettings(): SyncSettings = SyncSettings(
        enabled = prefs.getBoolean(KEY_SYNC_ENABLED, false),
        deviceId = prefs.getString(KEY_DEVICE_ID, null),
        lastSuccessfulUploadAt = prefs.getString(KEY_LAST_SYNC, null)?.let(Instant::parse),
        plaintextUploads = prefs.getBoolean(KEY_SYNC_PLAINTEXT, false),
    )

    fun saveSyncSettings(settings: SyncSettings) {
        prefs.edit()
            .putBoolean(KEY_SYNC_ENABLED, settings.enabled)
            .putBoolean(KEY_SYNC_PLAINTEXT, settings.plaintextUploads)
            .apply {
                if (settings.deviceId == null) remove(KEY_DEVICE_ID) else putString(KEY_DEVICE_ID, settings.deviceId)
                if (settings.lastSuccessfulUploadAt == null) remove(KEY_LAST_SYNC) else putString(KEY_LAST_SYNC, settings.lastSuccessfulUploadAt.toString())
            }
            .apply()
    }

    /** Unencrypted-sync opt-in, persisted separately so a settings toggle does not rewrite device id. */
    var plaintextUploads: Boolean
        get() = prefs.getBoolean(KEY_SYNC_PLAINTEXT, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SYNC_PLAINTEXT, value).apply()
        }

    fun observeLastUpload(): Flow<Instant?> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_LAST_SYNC || key == null) trySend(syncSettings().lastSuccessfulUploadAt)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(syncSettings().lastSuccessfulUploadAt)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    fun recordUpload(deviceId: String, at: Instant) {
        if (prefs.getString(KEY_DEVICE_ID, null) == deviceId) {
            prefs.edit().putString(KEY_LAST_SYNC, at.toString()).apply()
        }
    }

    fun authTokens(): Pair<String?, String?> = prefs.getString(KEY_ACCESS_TOKEN, null) to prefs.getString(KEY_REFRESH_TOKEN, null)

    fun signedInState(): Flow<Boolean> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_ACCESS_TOKEN || key == null) trySend(authTokens().first != null)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(authTokens().first != null)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    fun saveSignedInAccount(phone: String, access: String, refresh: String, device: String?) {
        prefs.edit().putString(KEY_USER_PHONE, phone)
            .putString(KEY_ACCESS_TOKEN, access).putString(KEY_REFRESH_TOKEN, refresh)
            .putString(KEY_DEVICE_ID, device).apply()
    }

    fun saveAuthTokens(accessToken: String, refreshToken: String) {
        prefs.edit().putString(KEY_ACCESS_TOKEN, accessToken).putString(KEY_REFRESH_TOKEN, refreshToken).apply()
    }

    fun clearAuthTokens() {
        prefs.edit().remove(KEY_ACCESS_TOKEN).remove(KEY_REFRESH_TOKEN).apply()
    }

    fun saveSpamRuleSet(ruleSet: SpamRuleSet) {
        val encoded = ruleSet.rules.joinToString("\n") { rule ->
            listOf(
                Uri.encode(rule.id),
                rule.type.name,
                Uri.encode(rule.pattern.orEmpty()),
                rule.score,
                rule.enabled,
                Uri.encode(rule.category.orEmpty()),
                rule.categoryScore,
            ).joinToString("|")
        }
        prefs.edit()
            .putInt(KEY_SPAM_VERSION, ruleSet.version)
            .putInt(KEY_SPAM_THRESHOLD, ruleSet.threshold)
            .putInt(KEY_SPAM_CACHE_FORMAT, SPAM_CACHE_FORMAT)
            .putString(KEY_SPAM_RULES, encoded)
            .apply()
    }

    fun loadSpamRuleSet(default: SpamRuleSet): SpamRuleSet {
        // decodeRule drops any rule it cannot parse, so a cache written in an older field layout
        // would degrade the rule set one rule at a time with nothing surfaced. Invalidate wholesale
        // instead and fall back to the defaults until the next fetch rewrites the cache.
        if (prefs.getInt(KEY_SPAM_CACHE_FORMAT, LEGACY_SPAM_CACHE_FORMAT) != SPAM_CACHE_FORMAT) return default
        val encoded = prefs.getString(KEY_SPAM_RULES, null) ?: return default
        val rules = encoded.lineSequence().mapNotNull(::decodeRule).toList()
        if (rules.isEmpty()) return default
        return SpamRuleSet(
            version = prefs.getInt(KEY_SPAM_VERSION, default.version),
            threshold = prefs.getInt(KEY_SPAM_THRESHOLD, default.threshold),
            rules = rules,
        )
    }

    /**
     * Blocked senders are keyed by [PhoneNumberNormalizer.matchKey], not by the raw string. The UI
     * blocks the address stored on the thread while the receiver checks the address the carrier put
     * in the PDU, and those differ in formatting far more often than not - an exact string match
     * would quietly fail to block anyone. matchKey also keeps alphanumeric sender IDs ("VERIFY")
     * matching case-insensitively without collapsing them together.
     */
    fun isBlockedSender(address: String): Boolean =
        blockedSenderKeys().contains(PhoneNumberNormalizer.matchKey(address))

    fun silencesPromotions(address: String): Boolean =
        prefs.getBoolean("silence_promotions:" + PhoneNumberNormalizer.matchKey(address), false)

    fun activeSnoozeUntil(threadId: Long, nowMillis: Long = System.currentTimeMillis()): Long? =
        prefs.getLong("thread_snooze:$threadId", 0L).takeIf { it > nowMillis }

    fun setSnoozeUntil(threadId: Long, until: Long?) {
        val key = "thread_snooze:$threadId"
        prefs.edit().apply { if (until == null) remove(key) else putLong(key, until) }.apply()
    }

    fun setSilencePromotions(address: String, enabled: Boolean) {
        val sender = PhoneNumberNormalizer.matchKey(address)
        if (sender.isBlank()) return
        val key = "silence_promotions:$sender"
        prefs.edit().apply { if (enabled) putBoolean(key, true) else remove(key) }.apply()
    }

    fun setBlockedSender(address: String, blocked: Boolean) {
        val key = PhoneNumberNormalizer.matchKey(address)
        if (key.isBlank()) return
        val current = blockedSenderKeys().toMutableSet()
        if (blocked) current.add(key) else current.remove(key)
        val edit = prefs.edit().putStringSet(KEY_BLOCKED_SENDERS, current)
        if (blocked) edit.putString("blocked_address:$key", address.trim()) else edit.remove("blocked_address:$key")
        edit.apply()
    }

    fun blockedSenders(): List<BlockedSenderEntry> = blockedSenderKeys().sorted().map { key ->
        // Old versions kept only the final ten digits. The full originating number is unknowable.
        val address = prefs.getString("blocked_address:$key", null)
            ?: key.takeUnless { it.length == 10 && it.all(Char::isDigit) }
        BlockedSenderEntry(key, address)
    }

    private fun blockedSenderKeys(): Set<String> =
        prefs.getStringSet(KEY_BLOCKED_SENDERS, emptySet()).orEmpty().mapTo(mutableSetOf(), PhoneNumberNormalizer::matchKey)

    fun syncCursor(): String? = prefs.getString(KEY_SYNC_CURSOR, null)

    fun saveSyncCursor(cursor: String?) {
        prefs.edit().apply { if (cursor == null) remove(KEY_SYNC_CURSOR) else putString(KEY_SYNC_CURSOR, cursor) }.apply()
    }

    private fun decodeRule(encoded: String): SpamRule? {
        val parts = encoded.split('|')
        if (parts.size != ENCODED_RULE_FIELDS) return null
        return runCatching {
            SpamRule(
                id = Uri.decode(parts[0]),
                type = SpamRuleType.valueOf(parts[1]),
                pattern = Uri.decode(parts[2]).ifBlank { null },
                score = parts[3].toInt(),
                enabled = parts[4].toBoolean(),
                category = Uri.decode(parts[5]).ifBlank { null },
                categoryScore = parts[6].toInt(),
            )
        }.getOrNull()
    }

    companion object {
        private const val PREFS_NAME = "kheyr_prefs"
        private const val KEY_ONBOARDING_COMPLETE = "onboarding_complete"
        private const val KEY_SYNC_OPT_IN_SKIPPED = "sync_opt_in_skipped"
        private const val KEY_THEME = "theme"
        private const val KEY_SCREEN_PRIVACY = "screen_privacy"
        private const val KEY_DEFAULT_SUB = "default_subscription_id"
        private const val KEY_DIRECT_MESSAGES = "direct_messages_enabled"
        private const val KEY_USER_PHONE = "user_phone"
        private const val KEY_PUSH_TOKEN = "push_token"
        private const val KEY_INITIAL_BACKFILL_DONE = "initial_backfill_done"
        private const val KEY_SPAM_AUTO_DELETE_DAYS = "spam_auto_delete_days"
        private const val KEY_NOTIF_CONTENT = "notif_content_mode"
        private const val KEY_UNKNOWN_SENDER = "unknown_sender_mode"
        private const val KEY_VIBRATE = "vibrate"
        private const val KEY_GLOBAL_RINGTONE = "global_ringtone"
        private const val KEY_SYNC_ENABLED = "sync_enabled"
        private const val KEY_SYNC_PLAINTEXT = "sync_plaintext_uploads"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_LAST_SYNC = "last_sync"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_SPAM_VERSION = "spam_version"
        private const val KEY_SPAM_THRESHOLD = "spam_threshold"
        private const val KEY_SPAM_RULES = "spam_rules"
        private const val KEY_SPAM_CACHE_FORMAT = "spam_cache_format"

        /**
         * Field layout of the cached rule encoding. Bump it whenever the encoded shape of a rule
         * changes, so an older cache is dropped as a whole instead of parsed rule by rule.
         */
        private const val SPAM_CACHE_FORMAT = 2

        /** What a cache written before the format was versioned reads back as. */
        private const val LEGACY_SPAM_CACHE_FORMAT = 1

        private const val ENCODED_RULE_FIELDS = 7
        private const val KEY_BLOCKED_SENDERS = "blocked_senders"
        private const val KEY_SYNC_CURSOR = "sync_cursor"
    }
}
