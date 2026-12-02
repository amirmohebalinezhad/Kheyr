package com.kheyr.sms.bale

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import com.kheyr.sms.receiver.StoredIncomingSms
import java.security.MessageDigest
import java.util.UUID

enum class BaleStatus { Queued, Sending, Delivered, RateLimited, Offline, Rejected, Unknown, Canceled, Missing, SmsSubmitted, SmsUnavailable, LocalOnly }

data class BaleDelivery(
    val id: String, val messageId: Long, val chatId: Long, val ruleIds: List<String>, val generation: String,
    val updated: Long, val status: BaleStatus = BaleStatus.Queued, val retryAt: Long = 0, val errorCode: Int = 0,
    val phone: String? = null, val subscriptionId: Int? = null, val threadId: Long = 0,
) {
    val pending get() = status in setOf(BaleStatus.Queued, BaleStatus.Sending, BaleStatus.RateLimited, BaleStatus.Offline)
}

/** Only this process-wide instance accesses the encrypted configuration and outbox. */
class BaleStore internal constructor(private val prefs: SharedPreferences) {
    private val gson = Gson()

    fun config(): BaleConfig = prefs.getString("config", null)?.let { gson.fromJson(it, BaleConfig::class.java) } ?: BaleConfig()

    @Synchronized fun edit(change: (BaleConfig) -> BaleConfig): BaleConfig {
        val old = config()
        val next = change(old)
        val changedBot = next.token != old.token || next.enabled != old.enabled
        val saved = if (changedBot) next.copy(generation = UUID.randomUUID().toString()) else next
        val editor = prefs.edit().putString("config", gson.toJson(saved))
        val activeIds = saved.rules.filter { it.enabled }.mapTo(mutableSetOf()) { it.id }
        entries().filter { it.pending && it.status != BaleStatus.Sending && (changedBot || it.ruleIds.none(activeIds::contains)) }.forEach {
            editor.putString("job:${it.id}", gson.toJson(it.copy(status = BaleStatus.Canceled, updated = System.currentTimeMillis())))
        }
        check(editor.commit())
        return saved
    }

    fun entries(): List<BaleDelivery> = prefs.all.mapNotNull { (key, value) ->
        if (!key.startsWith("job:") || value !is String) null else gson.fromJson(value, BaleDelivery::class.java)
    }

    fun get(id: String): BaleDelivery? = prefs.getString("job:$id", null)?.let { gson.fromJson(it, BaleDelivery::class.java) }

    fun localNoticeOnly(message: StoredIncomingSms): Boolean =
        ("otp" in message.messageCategories || !BaleRouting.allowed(message.body)) &&
            BaleRouting.matching(config(), message.sender, message.body).isNotEmpty()

    @Synchronized fun enqueue(message: StoredIncomingSms): List<String> {
        val smsId = message.localMessageId ?: return emptyList()
        if ("otp" in message.messageCategories || !BaleRouting.allowed(message.body)) return emptyList()
        val config = config()
        val targets = BaleRouting.matching(config, message.sender, message.body).groupBy { it.targetKey }
        if (targets.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        val editor = prefs.edit()
        val dayMillis = 24 * 60 * 60 * 1000L
        if (now - prefs.getLong("lastCleanup", 0) >= dayMillis) {
            entries().filter { !it.pending && now - it.updated > 7 * dayMillis }.forEach { editor.remove("job:${it.id}") }
            editor.putLong("lastCleanup", now)
        }
        val work = targets.mapNotNull { (target, rules) ->
            val identity = listOf(config.generation, target, message.sender, message.subscriptionId.toString(),
                (message.sentAtMillis ?: message.receivedAtMillis).toString(), message.body).joinToString("\u0000")
            val id = android.util.Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()),
                android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
            val existing = get(id)
            if (existing != null) return@mapNotNull id.takeIf { existing.pending }
            val route = rules.first()
            val delivery = BaleDelivery(id, smsId, route.chatId, rules.map { it.id }, config.generation, now,
                phone = route.phone, subscriptionId = route.subscriptionId, threadId = message.threadId)
            editor.putString("job:$id", gson.toJson(delivery))
            id
        }
        check(editor.commit())
        return work
    }

    @Synchronized fun setState(id: String, status: BaleStatus, retryAt: Long = 0, code: Int = 0) {
        val entry = get(id) ?: return
        val next = entry.copy(status = status, retryAt = retryAt, errorCode = code, updated = System.currentTimeMillis())
        check(prefs.edit().putString("job:$id", gson.toJson(next)).commit())
    }

    internal data class Dispatch(val token: String, val notice: BaleRouting.Notice)

    @Synchronized internal fun claim(id: String, sender: String, body: String, otpCategory: Boolean = false): Dispatch? {
        val entry = get(id) ?: return null
        if (!entry.pending || entry.status == BaleStatus.Sending) return null
        val config = config()
        val rules = BaleRouting.matching(config, sender, body)
        if (config.generation != entry.generation || rules.none { it.id in entry.ruleIds &&
                it.chatId == entry.chatId && it.phone == entry.phone && it.subscriptionId == entry.subscriptionId }) {
            setState(id, BaleStatus.Canceled)
            return null
        }
        val notice = if (otpCategory) null else BaleRouting.Notice.parse(body)
        if (notice == null) {
            setState(id, BaleStatus.LocalOnly)
            return null
        }
        // Durable before POST. A process killed after this point cannot safely send it again.
        setState(id, BaleStatus.Sending)
        return Dispatch(config.token, notice)
    }

    companion object {
        const val FILE = "kheyr_bale"
        fun encrypted(context: Context): BaleStore = BaleStore(EncryptedSharedPreferences.create(
            context, FILE, MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        ))
    }
}
