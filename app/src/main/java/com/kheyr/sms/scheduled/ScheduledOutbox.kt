package com.kheyr.sms.scheduled

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal enum class SendPhase { Pending, Dispatching, NeedsAttention, Unconfirmed, FailedInHistory }

internal data class ScheduledMessage(
    val threadId: Long,
    val recipient: String,
    val simId: Int,
    val body: String,
    val at: Long,
    val id: String = UUID.randomUUID().toString(),
    val revision: Int = 0,
    val phase: SendPhase = SendPhase.Pending,
    val undoSend: Boolean = false,
)

/** One instance per process. Persist a claim before any external SMS side effect. A crash during
 * dispatch leaves an unconfirmed entry for inspection, never an automatically retransmitted SMS. */
internal class ScheduledOutbox(private val prefs: SharedPreferences, private val changed: (List<ScheduledMessage>) -> Unit = {}) {
    private val current = MutableStateFlow(read().map {
        if (it.phase == SendPhase.Dispatching) it.copy(phase = SendPhase.Unconfirmed) else it
    })
    val messages = current.asStateFlow()
    @Synchronized fun refreshAttention() = changed(current.value)

    @Synchronized fun schedule(original: ScheduledMessage?, message: ScheduledMessage, now: Long,
        draftChange: SharedPreferences.Editor.() -> Unit = {}, arm: (ScheduledMessage) -> Unit): Boolean {
        require(message.recipient.isNotBlank() && message.simId >= 0 && message.body.isNotBlank() && message.at > now)
        val existing = current.value.firstOrNull { it.id == message.id }
        if (existing != original || existing != null && existing.phase !in listOf(SendPhase.Pending, SendPhase.NeedsAttention)) return false
        val next = message.copy(revision = (existing?.revision ?: 0) + 1, phase = SendPhase.Pending)
        arm(next)
        write(current.value.filterNot { it.id == next.id } + next, draftChange)
        return true
    }

    @Synchronized fun cancel(message: ScheduledMessage, draftChange: SharedPreferences.Editor.() -> Unit = {}): Boolean {
        if (message.phase == SendPhase.Dispatching || message !in current.value) return false
        write(current.value - message, draftChange)
        return true
    }

    @Synchronized fun claim(id: String, revision: Int, now: Long, sendNow: Boolean): ScheduledMessage? {
        val message = current.value.firstOrNull { it.id == id && it.revision == revision } ?: return null
        if (message.phase != SendPhase.Pending && !(sendNow && message.phase == SendPhase.NeedsAttention)) return null
        if ((!sendNow || message.undoSend) && message.at > now) return null
        return message.copy(phase = SendPhase.Dispatching).also(::replace)
    }

    @Synchronized fun finish(claim: ScheduledMessage, phase: SendPhase?) {
        if (claim !in current.value || claim.phase != SendPhase.Dispatching) return
        if (phase == null) write(current.value - claim) else replace(claim.copy(phase = phase))
    }

    /** A radio callback may arrive before sendMultipartTextMessage returns, or after a restart. */
    @Synchronized fun radioResult(id: String, revision: Int, phase: SendPhase?) {
        require(phase == null || phase == SendPhase.Unconfirmed || phase == SendPhase.FailedInHistory)
        val item = current.value.firstOrNull { it.id == id && it.revision == revision && !it.undoSend } ?: return
        if (item.phase !in listOf(SendPhase.Dispatching, SendPhase.Unconfirmed)) return
        if (phase == null) write(current.value - item) else if (item.phase != phase) replace(item.copy(phase = phase))
    }

    private fun replace(message: ScheduledMessage) = write(current.value.filterNot { it.id == message.id } + message)

    private fun write(next: List<ScheduledMessage>, draftChange: SharedPreferences.Editor.() -> Unit = {}) {
        val sorted = next.sortedBy { it.at }
        val data = JSONArray()
        sorted.forEach {
            data.put(JSONObject().put("id", it.id).put("version", it.revision).put("thread", it.threadId)
                .put("recipient", it.recipient).put("sim", it.simId).put("body", it.body)
                .put("at", it.at).put("phase", it.phase.name).put("undoSend", it.undoSend))
        }
        check(prefs.edit().putString("scheduled_messages", data.toString()).apply(draftChange).commit())
        current.value = sorted
        changed(sorted)
    }

    private fun read(): List<ScheduledMessage> {
        val data = JSONArray(prefs.getString("scheduled_messages", null) ?: "[]")
        return List(data.length()) { index ->
            val item = data.getJSONObject(index)
            ScheduledMessage(item.getLong("thread"), item.getString("recipient"), item.getInt("sim"),
                item.getString("body"), item.getLong("at"), item.getString("id"), item.getInt("version"),
                SendPhase.valueOf(item.getString("phase")), item.optBoolean("undoSend", false))
        }
    }
}
