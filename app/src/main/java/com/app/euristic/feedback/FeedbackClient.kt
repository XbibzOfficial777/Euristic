package com.app.euristic.feedback

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import com.app.euristic.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Request Feature / Feedback / Issue client (2026-12-30): real form
 * posts to the Euristic server; the returned thread id + token are
 * kept locally so developer replies show up in the sender's app and
 * the conversation is two-way.
 */
data class FeedbackThreadRef(
    val id: String, val token: String, val title: String, val type: String,
    val ticketNo: Int = 0, val status: String = "open",
)

data class FeedbackQuote(val fromDev: Boolean, val body: String, val at: Long)

data class FeedbackMessage(
    val fromDev: Boolean, val body: String, val at: Long,
    val replyTo: FeedbackQuote? = null,
)

data class FeedbackThread(
    val id: String,
    val ticketNo: Int = 0,
    val status: String = "open",
    val type: String,
    val title: String,
    val messages: List<FeedbackMessage>,
)

object FeedbackStore {
    private const val PREFS = "euristic_feedback"
    private const val KEY = "threads"

    fun list(context: Context): List<FeedbackThreadRef> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                FeedbackThreadRef(
                    o.optString("id"), o.optString("token"),
                    o.optString("title"), o.optString("type"),
                    o.optInt("ticketNo"), o.optString("status", "open"),
                )
            }.filter { it.id.isNotBlank() && it.token.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun add(context: Context, ref: FeedbackThreadRef) {
        val all = (listOf(ref) + list(context)).distinctBy { it.id }.take(20)
        val arr = JSONArray()
        all.forEach {
            arr.put(
                JSONObject().put("id", it.id).put("token", it.token)
                    .put("title", it.title).put("type", it.type)
                        .put("ticketNo", it.ticketNo).put("status", it.status),
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putString(KEY, arr.toString()) }
    }
}

object FeedbackClient {
    private const val BASE = "https://euristic.xbibzsubdo.web.id"
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun submit(
        type: String,
        title: String,
        body: String,
        contact: String,
    ): Result<FeedbackThreadRef> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject()
                .put("type", type).put("title", title).put("body", body)
                .put("contact", contact)
                .put("appVersion", BuildConfig.VERSION_NAME)
                .put("device", "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
            val request = Request.Builder().url("$BASE/api/feedback")
                .post(payload.toString().toRequestBody(jsonType)).build()
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                val json = JSONObject(text)
                check(response.isSuccessful && json.optBoolean("ok")) {
                    json.optString("error", "http_${response.code}")
                }
                FeedbackThreadRef(
                    json.getString("id"), json.getString("token"), title, type,
                    json.optInt("ticketNo"), json.optString("status", "open"),
                )
            }
        }
    }

    suspend fun fetch(ref: FeedbackThreadRef): Result<FeedbackThread> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("$BASE/api/feedback/${ref.id}")
                    .header("x-feedback-token", ref.token).get().build()
                client.newCall(request).execute().use { response ->
                    val json = JSONObject(response.body?.string().orEmpty())
                    check(response.isSuccessful && json.optBoolean("ok")) {
                        json.optString("error", "http_${response.code}")
                    }
                    parseThread(json.getJSONObject("thread"))
                }
            }
        }

    suspend fun reply(
        ref: FeedbackThreadRef, body: String, quote: FeedbackQuote? = null,
    ): Result<FeedbackThread> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("$BASE/api/feedback/${ref.id}/messages")
                    .header("x-feedback-token", ref.token)
                    .post(
                        JSONObject().put("body", body).apply {
                            if (quote != null) {
                                put(
                                    "replyTo",
                                    JSONObject()
                                        .put("from", if (quote.fromDev) "dev" else "user")
                                        .put("body", quote.body.take(280))
                                        .put("at", quote.at),
                                )
                            }
                        }.toString()
                            .toRequestBody(jsonType),
                    ).build()
                client.newCall(request).execute().use { response ->
                    val json = JSONObject(response.body?.string().orEmpty())
                    check(response.isSuccessful && json.optBoolean("ok")) {
                        json.optString("error", "http_${response.code}")
                    }
                    parseThread(json.getJSONObject("thread"))
                }
            }
        }

    /**
     * Realtime ticket stream from Firebase RTDB (asia-southeast1):
     * Server-Sent Events on the mirrored ticket node. Emits the
     * thread on every change; returns when the stream ends so the
     * caller can fall back to polling.
     */
    suspend fun streamThread(
        ref: FeedbackThreadRef,
        onThread: (FeedbackThread) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val _ = runCatching {
            val request = Request.Builder()
                .url(
                    "https://xbibz-tools-default-rtdb.asia-southeast1" +
                        ".firebasedatabase.app/euristicTickets/${ref.id}.json",
                )
                .header("Accept", "text/event-stream")
                .get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use
                val source = response.body?.source() ?: return@use
                var data = StringBuilder()
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    when {
                        line.startsWith("data:") ->
                            data.append(line.removePrefix("data:").trim())
                        line.isBlank() && data.isNotEmpty() -> {
                            val payload = JSONObject(data.toString())
                            data = StringBuilder()
                            val node = payload.optJSONObject("data")
                            if (node != null && node.optString("id") == ref.id) {
                                onThread(parseThread(node))
                            }
                        }
                    }
                }
            }
        }
        Unit
    }

    private fun parseThread(o: JSONObject): FeedbackThread {
        val arr = o.optJSONArray("messages") ?: JSONArray()
        return FeedbackThread(
            id = o.optString("id"),
            ticketNo = o.optInt("ticketNo"),
            status = o.optString("status", "open"),
            type = o.optString("type"),
            title = o.optString("title"),
            messages = List(arr.length()) { i ->
                val m = arr.getJSONObject(i)
                val q = m.optJSONObject("replyTo")
                FeedbackMessage(
                    fromDev = m.optString("from") == "dev",
                    body = m.optString("body"),
                    at = m.optLong("at"),
                    replyTo = q?.let {
                        FeedbackQuote(
                            fromDev = it.optString("from") == "dev",
                            body = it.optString("body"),
                            at = it.optLong("at"),
                        )
                    },
                )
            },
        )
    }
}
