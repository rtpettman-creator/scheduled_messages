package org.fossify.messages.summary

import android.content.Context
import android.text.format.DateUtils
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.LogEntry
import org.fossify.messages.scheduled.work.ActivityLog
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Emails the daily summary through your Apps Script mailer (apps-script/SummaryMailer.gs):
 * the app POSTs the summary and the script sends it from your Gmail.
 */
object SummaryEmail {
    private const val PREFS = "summary_email"
    private const val KEY_ON = "on"
    private const val KEY_URL = "url"
    private const val KEY_TOKEN = "token"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(context: Context) = prefs(context).getBoolean(KEY_ON, false)
    fun url(context: Context) = prefs(context).getString(KEY_URL, "").orEmpty()
    fun token(context: Context) = prefs(context).getString(KEY_TOKEN, "").orEmpty()
    fun isReady(context: Context) = isOn(context) && url(context).isNotBlank() && token(context).isNotBlank()

    fun set(context: Context, on: Boolean, url: String, token: String) {
        prefs(context).edit { putBoolean(KEY_ON, on); putString(KEY_URL, url.trim()); putString(KEY_TOKEN, token.trim()) }
        DailySummary.schedule(context)
    }

    /** Queues the email for [day]; waits for a connection and retries if the phone is offline. */
    fun enqueue(context: Context, day: LocalDate, test: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<SummaryEmailWorker>()
            .setInputData(workDataOf(SummaryEmailWorker.KEY_DAY to day.toEpochDay(), SummaryEmailWorker.KEY_TEST to test))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(if (test) "summary-email-test" else "summary-email", ExistingWorkPolicy.REPLACE, request)
    }

    private val dayFormat = DateTimeFormatter.ofPattern("EEEE, MMMM d")

    fun subject(s: DaySummary, test: Boolean): String =
        (if (test) "Test: " else "") + "Texts ${s.day.format(dayFormat)}: " +
            if (s.received == 0) "no texts from people" else "${s.received} from ${s.peopleWhoTexted}, ${s.waiting.size} waiting"

    fun text(context: Context, s: DaySummary): String = buildString {
        appendLine("Text summary for ${s.day.format(dayFormat)}")
        appendLine()
        appendLine("Texts from people: ${s.received} from ${s.peopleWhoTexted}")
        if (s.peopleWhoTexted > 0) appendLine("You replied to: ${s.repliedTo} of ${s.peopleWhoTexted}")
        appendLine("Texts you sent: ${s.sent}")
        if (s.scheduledSent > 0) appendLine("Scheduled texts sent: ${s.scheduledSent}")
        if (s.autoReplies > 0) appendLine("Auto-replies sent: ${s.autoReplies}")
        if (s.inFolders > 0) appendLine("Texts filed in folders: ${s.inFolders}")
        appendLine()
        appendLine("NEEDS A REPLY (${s.waiting.size})")
        if (s.waiting.isEmpty()) appendLine("Nobody is waiting on a reply.")
        s.waiting.forEach { w -> appendLine("- ${w.name} (${ago(w.since)}): ${w.snippet.take(160)}") }
        if (s.people.isNotEmpty()) {
            appendLine()
            appendLine("PEOPLE")
            s.people.forEach { p ->
                appendLine("- ${p.name}: ${p.received} in, ${p.sent} out" + if (p.received > 0 && !p.replied) " (not answered)" else "")
            }
        }
    }

    fun html(s: DaySummary): String {
        fun esc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        val muted = "color:#5f6368"
        return buildString {
            append("<div style=\"font-family:Roboto,Arial,sans-serif;font-size:15px;line-height:1.45;color:#202124;max-width:560px\">")
            append("<h2 style=\"margin:0 0 12px;font-size:20px\">Texts · ${esc(s.day.format(dayFormat))}</h2>")
            append("<table style=\"border-collapse:collapse;width:100%;margin-bottom:16px\">")
            fun row(label: String, value: String) =
                append("<tr><td style=\"padding:4px 0\">${esc(label)}</td><td style=\"padding:4px 0;text-align:right;font-weight:600\">${esc(value)}</td></tr>")
            row("Texts from people", "${s.received} from ${s.peopleWhoTexted}")
            if (s.peopleWhoTexted > 0) row("You replied to", "${s.repliedTo} of ${s.peopleWhoTexted}")
            row("Texts you sent", "${s.sent}")
            if (s.scheduledSent > 0) row("Scheduled texts sent", "${s.scheduledSent}")
            if (s.autoReplies > 0) row("Auto-replies sent", "${s.autoReplies}")
            if (s.inFolders > 0) row("Texts filed in folders", "${s.inFolders}")
            append("</table>")
            append("<h3 style=\"margin:16px 0 8px;font-size:16px\">Needs a reply (${s.waiting.size})</h3>")
            if (s.waiting.isEmpty()) append("<p style=\"$muted;margin:0\">Nobody is waiting on a reply.</p>")
            s.waiting.forEach { w ->
                append("<div style=\"padding:8px 0;border-top:1px solid #e0e0e0\"><b>${esc(w.name)}</b> ")
                append("<span style=\"$muted\">· ${esc(ago(w.since))}</span><br><span style=\"$muted\">${esc(w.snippet.take(160))}</span></div>")
            }
            if (s.people.isNotEmpty()) {
                append("<h3 style=\"margin:16px 0 8px;font-size:16px\">People</h3><table style=\"border-collapse:collapse;width:100%\">")
                s.people.forEach { p ->
                    val color = if (p.received > 0 && !p.replied) "#c5221f" else "#5f6368"
                    append("<tr><td style=\"padding:4px 0;border-top:1px solid #e0e0e0\">${esc(p.name)}</td>")
                    append("<td style=\"padding:4px 0;border-top:1px solid #e0e0e0;text-align:right;color:$color\">${p.received} in · ${p.sent} out</td></tr>")
                }
                append("</table>")
            }
            append("<p style=\"$muted;font-size:12px;margin-top:20px\">Sent by Scheduled Messages.</p></div>")
        }
    }

    private fun ago(at: Long) = DateUtils.getRelativeTimeSpanString(at).toString()

    /** POSTs to the mailer and returns null on success, or what went wrong. Blocking network. */
    fun send(context: Context, subject: String, text: String, html: String): String? {
        val body = buildJsonObject {
            put("token", token(context))
            put("subject", subject)
            put("text", text)
            put("html", html)
        }.toString()
        val conn = (URL(url(context)).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 30_000
            doOutput = true
            instanceFollowRedirects = false
            setRequestProperty("Content-Type", "application/json")
        }
        conn.outputStream.use { it.write(body.toByteArray()) }
        // Apps Script runs doPost, then redirects to where its reply can be read with a GET.
        var code = conn.responseCode
        var reply = if (code in 300..399) {
            val next = (URL(conn.getHeaderField("Location")).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
            }
            code = next.responseCode
            (if (code == 200) next.inputStream else next.errorStream)?.bufferedReader()?.readText().orEmpty()
        } else {
            (if (code == 200) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText().orEmpty()
        }
        if (code != 200) return "HTTP $code"
        return try {
            val json = Json.parseToJsonElement(reply).jsonObject
            if (json["ok"]?.jsonPrimitive?.booleanOrNull == true) null else json["error"]?.jsonPrimitive?.content ?: "the script said no"
        } catch (e: Exception) {
            reply = reply.trim()
            if (reply.startsWith("<")) "The URL didn't return JSON. Is it the /exec link, deployed with access \"Anyone\"?"
            else "Unexpected reply: ${reply.take(120)}"
        }
    }

    fun log(context: Context, level: String, message: String) {
        AppDatabase.get(context).dao().insertLogSync(LogEntry(scheduleName = "Daily summary", level = level, message = message))
    }
}

class SummaryEmailWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val test = inputData.getBoolean(KEY_TEST, false)
        if (!test && !SummaryEmail.isReady(ctx)) return Result.success()
        val day = LocalDate.ofEpochDay(inputData.getLong(KEY_DAY, LocalDate.now().toEpochDay()))
        return try {
            val s = Summaries.summarize(ctx, day)
            val error = SummaryEmail.send(ctx, SummaryEmail.subject(s, test), SummaryEmail.text(ctx, s), SummaryEmail.html(s))
            when {
                error == null -> {
                    SummaryEmail.log(ctx, ActivityLog.OK, if (test) "Test summary email sent" else "Summary emailed for ${day}")
                    Result.success()
                }
                // A wrong token or URL won't fix itself; don't retry those.
                error == "bad token" || error.startsWith("The URL") -> {
                    SummaryEmail.log(ctx, ActivityLog.ERROR, "Summary email failed: $error")
                    Result.failure()
                }
                runAttemptCount < 5 -> Result.retry()
                else -> {
                    SummaryEmail.log(ctx, ActivityLog.ERROR, "Summary email failed: $error")
                    Result.failure()
                }
            }
        } catch (e: Exception) {
            if (runAttemptCount < 5) Result.retry()
            else {
                SummaryEmail.log(ctx, ActivityLog.ERROR, "Summary email failed: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
                Result.failure()
            }
        }
    }

    companion object {
        const val KEY_DAY = "day"
        const val KEY_TEST = "test"
    }
}
