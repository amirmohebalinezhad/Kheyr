package com.kheyr.sms.bale

import android.content.Context
import androidx.work.*
import com.kheyr.sms.KheyrApplication
import com.kheyr.sms.data.AppDatabase
import com.kheyr.sms.receiver.StoredIncomingSms
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

internal data class BaleReply(val status: BaleStatus, val retrySeconds: Long = 0, val code: Int = 0)
internal data class RouteSource(val sender: String, val body: String, val otpCategory: Boolean = false)
internal fun interface BaleTransport { fun send(token: String, chat: Long, notice: BaleRouting.Notice): BaleReply }

internal object BaleHttp : BaleTransport {
    // Neither transport replay nor redirect is safe for a credential-bearing, non-idempotent POST.
    private val client = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false)
        .followSslRedirects(false).callTimeout(25, TimeUnit.SECONDS).build()

    override fun send(token: String, chat: Long, notice: BaleRouting.Notice): BaleReply {
        val payload = JSONObject().put("chat_id", chat).put("text", notice.text).toString()
        val request = Request.Builder().url(okhttp3.HttpUrl.Builder().scheme("https").host("tapi.bale.ai")
            .addPathSegment("bot$token").addPathSegment("sendMessage").build())
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        return try {
            client.newCall(request).execute().use { response ->
                // Never log the body, server description, exception or token-bearing URL.
                parse(response.code, response.peekBody(128 * 1024L).string(), response.header("Retry-After")?.toLongOrNull())
            }
        } catch (_: UnknownHostException) { BaleReply(BaleStatus.Offline) }
        catch (_: ConnectException) { BaleReply(BaleStatus.Offline) }
        catch (_: IOException) { BaleReply(BaleStatus.Unknown) }
    }

    fun parse(http: Int, body: String, retryHeader: Long?): BaleReply {
        val json = runCatching { JSONObject(body) }.getOrNull()
        if (http in 200..299 && json?.optBoolean("ok") == true && json.optJSONObject("result") != null) return BaleReply(BaleStatus.Delivered)
        val code = if (http == 429) http else json?.optInt("error_code", http) ?: http
        if (code == 429) {
            val seconds = maxOf(retryHeader ?: 0L, json?.optJSONObject("parameters")?.optLong("retry_after") ?: 0L, 30L)
            return BaleReply(BaleStatus.RateLimited, seconds, code)
        }
        if (code in 400..499) return BaleReply(BaleStatus.Rejected, code = code)
        return BaleReply(BaleStatus.Unknown, code = code)
    }
}

internal suspend fun deliverBaleEntry(
    id: String, store: BaleStore, now: Long, message: (Long) -> RouteSource?, transport: BaleTransport,
    sendSms: suspend (BaleDelivery, String, BaleRouting.Notice) -> BaleReply = { _, _, _ -> BaleReply(BaleStatus.SmsUnavailable) },
): Boolean {
    val entry = store.get(id) ?: return true
    if (!entry.pending) return true
    if (entry.status == BaleStatus.Sending) {
        store.setState(id, BaleStatus.Unknown)
        return true
    }
    if (entry.retryAt > now) return false
    val sms = message(entry.messageId)
    if (sms == null) {
        store.setState(id, BaleStatus.Missing)
        return true
    }
    val dispatch = store.claim(id, sms.sender, sms.body, sms.otpCategory) ?: return true
    val reply = if (entry.phone == null) transport.send(dispatch.token, entry.chatId, dispatch.notice)
        else sendSms(entry, sms.sender, dispatch.notice)
    val remainingSeconds = (Long.MAX_VALUE - now) / 1000
    store.setState(id, reply.status, now + minOf(reply.retrySeconds, remainingSeconds) * 1000, reply.code)
    return reply.status != BaleStatus.RateLimited && reply.status != BaleStatus.Offline
}

class BaleDeliveryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString("entry") ?: return@withContext Result.failure()
        try {
            val store = (applicationContext as KheyrApplication).baleStore
            val dao = AppDatabase.getInstance(applicationContext).smsDao()
            val before = store.get(id)
            val done = deliverBaleEntry(id, store, System.currentTimeMillis(), { localId ->
                dao.messagesByIds(listOf(localId)).singleOrNull()?.takeIf { it.direction == com.kheyr.sms.data.MessageDirection.Incoming }
                    ?.let { RouteSource(it.address, it.body, it.categoryId == "otp") }
            }, BaleHttp, { entry, sender, body -> forwardOrdinarySms(applicationContext, entry, sender, body) })
            if (done && before?.pending == true) {
                val final = store.get(id)
                if (final != null && final.status !in setOf(BaleStatus.Canceled, BaleStatus.Missing)) {
                    ForwardingNotifications.result(applicationContext, final)
                }
            }
            if (done) Result.success() else Result.retry()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { Result.retry() }
    }

    companion object {
        private fun enqueue(context: Context, entry: BaleDelivery) {
            val request = OneTimeWorkRequestBuilder<BaleDeliveryWorker>()
                .setInputData(workDataOf("entry" to entry.id))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(
                    if (entry.phone == null) NetworkType.CONNECTED else NetworkType.NOT_REQUIRED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
            WorkManager.getInstance(context).enqueueUniqueWork("bale-sm-${entry.id}", ExistingWorkPolicy.KEEP, request)
        }

        fun receive(context: Context, message: StoredIncomingSms): Boolean {
            val app = context.applicationContext as KheyrApplication
            if (!app.preferences.baleSettingsCreated) return false
            val store = app.baleStore
            if (store.localNoticeOnly(message)) return true
            store.enqueue(message).mapNotNull(store::get).forEach { enqueue(app, it) }
            return false
        }

        fun recover(app: KheyrApplication) {
            if (app.preferences.baleSettingsCreated) app.baleStore.entries().filter { it.pending }.forEach { enqueue(app, it) }
        }
    }
}
