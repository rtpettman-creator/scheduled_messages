package org.fossify.messages.scheduled.work

import android.net.Uri
import org.fossify.messages.scheduled.data.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One text to send: who it goes to and what it says. */
data class Outgoing(
    val to: String,
    val name: String,
    val text: String,
)

/**
 * A source returns either one [message] for the schedule's group, or (when [perPerson])
 * a list of [items], each with its own number and text, like member reminders.
 */
data class FetchResult(
    val ok: Boolean,
    val message: String,
    val status: String,
    val millis: Long,
    val items: List<Outgoing> = emptyList(),
    val perPerson: Boolean = false,
)

/** Calls an Apps Script web app and pulls out the message to send. */
object SourceFetcher {

    fun buildUrl(src: Source, token: String = src.token): String {
        val builder = Uri.parse(src.url.trim()).buildUpon()
        if (src.fn.isNotBlank()) builder.appendQueryParameter("fn", src.fn.trim())
        if (token.isNotBlank()) builder.appendQueryParameter("token", token)
        parseParams(src.extraParams).forEach { (k, v) -> builder.appendQueryParameter(k, v) }
        return builder.build().toString()
    }

    fun parseParams(text: String): List<Pair<String, String>> =
        text.lines().mapNotNull { line ->
            val i = line.indexOf('=')
            if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
        }

    /** Throws IOException on network problems so the caller can decide whether to retry. */
    suspend fun fetch(src: Source): FetchResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val conn = (URL(buildUrl(src)).openConnection() as HttpURLConnection).apply {
            // Apps Script answers with a redirect to script.googleusercontent.com
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val ms = System.currentTimeMillis() - start

            if (code !in 200..299) return@withContext FetchResult(false, "", "HTTP $code", ms)
            if (!src.jsonMode) return@withContext FetchResult(true, body.trim(), "$code OK", ms)

            val json = try {
                JSONObject(body)
            } catch (e: JSONException) {
                return@withContext FetchResult(
                    false, "", "Response wasn't JSON — is the web app access set to Anyone?", ms
                )
            }
            if (json.has("error")) return@withContext FetchResult(false, "", json.optString("error"), ms)

            // Per-person list: { "messages": [ { "to": "...", "name": "...", "text": "..." }, ... ] }
            val list = json.optJSONArray("messages")
            if (list != null) {
                val items = (0 until list.length()).mapNotNull { i ->
                    list.optJSONObject(i)?.let { o ->
                        Outgoing(o.optString("to").trim(), o.optString("name").trim(), o.optString("text").trim())
                    }
                }.filter { it.to.any(Char::isDigit) && it.text.isNotBlank() }
                return@withContext FetchResult(true, "", "$code OK", ms, items, perPerson = true)
            }

            val field = src.jsonField.ifBlank { "message" }
            val message = if (json.optBoolean("send", true)) json.optString(field).trim() else ""
            FetchResult(true, message, "$code OK", ms)
        } finally {
            conn.disconnect()
        }
    }
}
