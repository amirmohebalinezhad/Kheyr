package com.kheyr.sms.telephony

import android.content.Context
import android.content.SharedPreferences
import android.provider.Telephony
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.kheyr.sms.data.MessageStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import org.json.JSONObject
import java.util.UUID

internal enum class PartReport { Accepted, SendFailed, Delivered, DeliveryFailed }

/** Separate lanes keep out-of-order delivery and send callbacks from overwriting one another. */
internal data class SmsPartAttempt(val token: String, val date: Long?, val sent: String, val delivery: String,
    val interrupted: Boolean = false, val projectedStatus: String = "") {
    val total get() = sent.length
    val accepted get() = sent.count { it == '+' }
    val delivered get() = delivery.count { it == '+' }
    val sendFailures get() = sent.count { it == '!' }
    val deliveryFailures get() = delivery.count { it == '!' }
    val status get() = when {
        sendFailures > 0 || deliveryFailures > 0 -> MessageStatus.Failed
        delivered == total -> MessageStatus.Delivered
        accepted == total -> MessageStatus.Sent
        else -> null
    }

    fun withReport(index: Int, report: PartReport): SmsPartAttempt {
        val sending = report == PartReport.Accepted || report == PartReport.SendFailed
        val lane = if (sending) sent else delivery
        if (lane[index] != '?') return this
        val mark = if (report == PartReport.Accepted || report == PartReport.Delivered) "+" else "!"
        val next = lane.replaceRange(index, index + 1, mark)
        return if (sending) copy(sent = next) else copy(delivery = next)
    }
}

internal object SmsPartProgress {
    private fun prefs(context: Context) = context.getSharedPreferences("sms_send_status_parts", Context.MODE_PRIVATE)
    private fun key(id: Long) = "attempt:$id"

    @Synchronized fun begin(context: Context, id: Long, total: Int, date: Long?): SmsPartAttempt {
        require(id > 0 && total > 0)
        val empty = "?".repeat(total)
        val attempt = SmsPartAttempt(UUID.randomUUID().toString(), date, empty, empty)
        val edit = prefs(context).edit().remove("sent:$id").remove("delivered:$id")
        save(edit, id, attempt)
        return attempt
    }

    private fun save(edit: SharedPreferences.Editor, id: Long, value: SmsPartAttempt) {
        val json = JSONObject().put("token", value.token).put("date", value.date).put("sent", value.sent)
            .put("delivery", value.delivery).put("interrupted", value.interrupted).put("projected", value.projectedStatus)
        check(edit.putString(key(id), json.toString()).commit())
    }

    private fun read(context: Context, id: Long): SmsPartAttempt? {
        val data = prefs(context).getString(key(id), null)?.takeIf(String::isNotEmpty) ?: return null
        val json = JSONObject(data)
        return SmsPartAttempt(json.getString("token"), json.optLong("date").takeIf { it > 0 }, json.getString("sent"),
            json.getString("delivery"), json.optBoolean("interrupted"), json.optString("projected"))
    }

    @Synchronized fun interrupted(context: Context, id: Long, token: String) {
        val current = read(context, id)?.takeIf { it.token == token } ?: return
        save(prefs(context).edit(), id, current.copy(interrupted = true))
    }

    @Synchronized fun preparing(context: Context, id: Long) {
        // A late callback must lose authority before the retry changes even the provider's status.
        check(prefs(context).edit().putString(key(id), "").remove("sent:$id").remove("delivered:$id").commit())
    }

    /** Serialize the provider projection with retries and other callbacks, including delayed duplicate reports. */
    @Synchronized fun report(context: Context, id: Long, token: String, index: Int, count: Int, report: PartReport,
        project: (SmsPartAttempt, MessageStatus?) -> Unit) {
        val current = read(context, id) ?: return
        if (current.token != token || count != current.total || index !in 0 until count) return
        val next = current.withReport(index, report)
        if (next != current) save(prefs(context).edit(), id, next)
        val status = next.status?.takeUnless { it.name == next.projectedStatus }
        project(next, status)
        if (status != null) save(prefs(context).edit(), id, next.copy(projectedStatus = status.name))
    }

    @Synchronized fun legacy(context: Context, id: Long, handle: () -> Unit) {
        if (!prefs(context).contains(key(id))) handle()
    }

    @Synchronized fun forget(context: Context, ids: Collection<Long>) {
        val edit = prefs(context).edit()
        ids.forEach { id -> edit.remove(key(id)).remove("sent:$id").remove("delivered:$id") }
        edit.apply()
    }

    /** External SMS clients may delete records without using our deletion path. Only retain
     * metadata for existing provider rows. A failed/inaccessible provider query proves nothing. */
    fun pruneMissing(context: Context, now: Long) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return
        val preferences = prefs(context)
        if (now - preferences.getLong("last_cleanup", 0L) < 86_400_000L) return
        val snapshot = preferences.all.filterKeys { it.startsWith("attempt:") }
        val ids = snapshot.keys.mapNotNull { it.substringAfter(':').toLongOrNull() }
        for (batch in ids.chunked(400)) {
            val placeholders = batch.joinToString(",") { "?" }
            val present = context.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID),
                "${Telephony.Sms._ID} IN ($placeholders)", batch.map(Long::toString).toTypedArray(), null)?.use { cursor ->
                buildSet<Long> { while (cursor.moveToNext()) add(cursor.getLong(0)) }
            } ?: return
            synchronized(this) {
                forget(context, batch.filter { it !in present && preferences.getString(key(it), null) == snapshot[key(it)] })
            }
        }
        preferences.edit().putLong("last_cleanup", now).apply()
    }

    fun observe(context: Context, id: Long, date: Long) = callbackFlow {
        fun publish() { trySend(read(context, id)?.takeIf { it.date == date }) }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed -> if (changed == null || changed == key(id)) publish() }
        val preferences = prefs(context)
        preferences.registerOnSharedPreferenceChangeListener(listener)
        publish()
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)
}
