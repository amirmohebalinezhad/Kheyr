package com.kheyr.sms.conversation

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import com.kheyr.sms.scheduled.ScheduledMessage
import com.kheyr.sms.scheduled.SendPhase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

data class ConversationDraft(val threadId: Long, val body: String, val address: String, val displayName: String, val updated: Long)

/** apply() updates the in-process snapshot immediately and serializes disk writes in edit order. */
class ConversationDraftStore internal constructor(private val preferences: SharedPreferences,
    private val scheduledChange: (List<ScheduledMessage>) -> Unit = {}) {
    internal val scheduledOutbox by lazy { com.kheyr.sms.scheduled.ScheduledOutbox(preferences, scheduledChange) }
    private data class DraftRevision(val number: Long, val changed: Set<Long>)
    private val revision = MutableStateFlow(DraftRevision(0L, emptySet()))
    val drafts = revision.map { list() }

    @Synchronized internal fun notifyDraftChanged(vararg ids: Long) {
        revision.value = DraftRevision(revision.value.number + 1, ids.toSet())
    }

    /** One subscriber per visible list. Only newly visible or edited rows require an encrypted lookup. */
    internal fun indicators(visibleIds: Flow<Set<Long>>, previews: Boolean): Flow<Map<Long, DraftIndicator>> = flow {
        val visible = mutableMapOf<Long, DraftIndicator?>()
        var previous = -1L
        combine(visibleIds, revision) { ids, change -> ids to change }.collect { (ids, change) ->
            visible.keys.retainAll(ids)
            val dirty = when (change.number) {
                previous -> emptySet()
                previous + 1 -> change.changed
                else -> ids // StateFlow can conflate several back-to-back edits.
            }
            ids.forEach { id ->
                if (id !in visible || id in dirty) {
                    visible[id] = if (previews) read(id).takeIf { it.isNotEmpty() }?.let { DraftIndicator(draftSnippet(it)) }
                        else if (preferences.contains(id.toString())) DraftIndicator(null) else null
                }
            }
            previous = change.number
            emit(visible.mapNotNull { (id, indicator) -> indicator?.let { id to it } }.toMap())
        }
    }.distinctUntilChanged()

    fun quickReplies(): List<String> {
        val saved = JSONArray(preferences.getString("quick_replies", null) ?: "[]")
        return List(saved.length(), saved::getString)
    }

    @Synchronized fun setQuickReply(text: String, keep: Boolean): List<String> {
        val entries = quickReplies().toMutableList()
        if (keep && text.isNotBlank() && text !in entries) entries.add(text)
        if (!keep) entries.remove(text)
        preferences.edit().putString("quick_replies", JSONArray(entries).toString()).apply()
        return entries
    }

    @Synchronized fun importQuickReplies(replies: List<String>): List<String> {
        val current = quickReplies()
        val merged = (current + replies).distinct()
        if (merged != current) {
            check(preferences.edit().putString("quick_replies", JSONArray(merged).toString()).commit())
        }
        return merged
    }

    fun read(threadId: Long): String = preferences.getString(threadId.toString(), "").orEmpty()

    @Synchronized fun list(): List<ConversationDraft> {
        val snapshot = preferences.all
        return snapshot.mapNotNull { (key, value) ->
            val id = key.toLongOrNull() ?: return@mapNotNull null
            val body = (value as? String)?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val meta = (snapshot["recipient:$id"] as? String)?.let(::JSONObject)
            ConversationDraft(id, body, meta?.optString("address").orEmpty(), meta?.optString("name").orEmpty(), meta?.optLong("updated") ?: 0L)
        }.sortedWith(compareByDescending<ConversationDraft> { it.updated }.thenBy { it.threadId })
    }

    @Synchronized fun save(threadId: Long, body: String, address: String = "", displayName: String = "") {
        val edit = preferences.edit()
        if (body.isEmpty()) {
            edit.remove(threadId.toString()).remove("recipient:$threadId")
        } else {
            edit.putString(threadId.toString(), body)
            val meta = preferences.getString("recipient:$threadId", null)?.let(::JSONObject) ?: JSONObject()
            if (address.isNotBlank()) meta.put("address", address).put("name", displayName)
            edit.putString("recipient:$threadId", meta.put("updated", System.currentTimeMillis()).toString())
        }
        edit.apply()
        notifyDraftChanged(threadId)
    }

    @Synchronized fun openBody(threadId: Long, shared: String?, address: String = "", displayName: String = ""): String {
        val saved = read(threadId)
        if (shared.isNullOrEmpty() || saved == shared) {
            if (saved.isNotEmpty() && address.isNotBlank() && !preferences.contains("recipient:$threadId")) {
                save(threadId, saved, address, displayName)
            }
            return saved
        }
        val merged = if (saved.isEmpty()) shared else "$saved\n$shared"
        save(threadId, merged, address, displayName)
        return merged
    }

    @Synchronized fun clearSubmitted(threadId: Long, submitted: String) {
        if (read(threadId) == submitted) save(threadId, "")
    }

    /** Move the exact draft into the encrypted outbox in a single committed preferences edit. */
    @Synchronized internal fun queueUndoSend(threadId: Long, address: String, sim: Int, body: String, now: Long,
        arm: (ScheduledMessage) -> Unit): Boolean {
        if (body.isBlank() || read(threadId) != body) return false
        val item = ScheduledMessage(threadId, address, sim, body, now + 5_000L, undoSend = true)
        val queued = scheduledOutbox.schedule(null, item, now, draftChange = {
            remove(threadId.toString())
            remove("recipient:$threadId")
        }, arm = arm)
        if (queued) notifyDraftChanged(threadId)
        return queued
    }

    @Synchronized internal fun undoSend(item: ScheduledMessage): Boolean {
        if (!item.undoSend || item.phase !in listOf(SendPhase.Pending, SendPhase.NeedsAttention)) return false
        val existing = read(item.threadId)
        val restored = if (existing.isEmpty() || existing == item.body) item.body else "${item.body}\n$existing"
        val key = "recipient:${item.threadId}"
        val metadata = preferences.getString(key, null)?.let(::JSONObject) ?: JSONObject()
        metadata.put("address", item.recipient).put("updated", System.currentTimeMillis())
        if (metadata.optString("name").isBlank()) metadata.put("name", item.recipient)
        val cancelled = scheduledOutbox.cancel(item) {
            putString(item.threadId.toString(), restored)
            putString(key, metadata.toString())
        }
        if (cancelled) notifyDraftChanged(item.threadId)
        return cancelled
    }

    /** A pre-index draft can have no recoverable address. Move it only after the user picks a recipient. */
    @Synchronized fun assignRecipient(sourceId: Long, targetId: Long, address: String, displayName: String): String {
        val source = read(sourceId)
        val target = read(targetId)
        if (source.isEmpty()) return target
        val merged = if (target.isEmpty() || target == source) source else "$target\n$source"
        val meta = JSONObject().put("address", address).put("name", displayName).put("updated", System.currentTimeMillis())
        preferences.edit().remove(sourceId.toString()).remove("recipient:$sourceId")
            .putString(targetId.toString(), merged).putString("recipient:$targetId", meta.toString()).apply()
        notifyDraftChanged(sourceId, targetId)
        return merged
    }

    companion object {
        fun encrypted(context: Context): ConversationDraftStore {
            val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            return ConversationDraftStore(EncryptedSharedPreferences.create(
                context, "kheyr_conversation_drafts", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )) { com.kheyr.sms.scheduled.ScheduledAttentionNotifier.queueChanged(context.applicationContext, it) }
        }
    }
}
