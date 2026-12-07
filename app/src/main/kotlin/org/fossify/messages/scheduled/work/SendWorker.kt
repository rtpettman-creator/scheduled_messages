package org.fossify.messages.scheduled.work

import org.fossify.messages.scheduled.ui.offlineReason
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.Schedule
import kotlinx.coroutines.delay
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Fetches the message from the schedule's source and texts it to each number in its group. */
class SendWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val dao = AppDatabase.get(context).dao()

    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_ID, -1)
        val test = inputData.getBoolean(KEY_TEST, false)
        val due = inputData.getLong(KEY_DUE, System.currentTimeMillis())
        val s = dao.schedule(id) ?: return Result.failure()
        val kind = if (test) "Test send" else "Scheduled send"

        if (runAttemptCount == 0) log(s, ActivityLog.INFO, "$kind started")

        val source = s.sourceId?.let { dao.source(it) }
            ?: return fail(s, "No message source selected")

        if (!test && System.currentTimeMillis() - due > MAX_LATE_MS) {
            return fail(s, "Skipped ${stamp()} · couldn't reach the source within 2 hours")
        }

        val fetched = try {
            SourceFetcher.fetch(source)
        } catch (e: IOException) {
            dao.setSourceStatus(source.id, "Network error · ${stamp()}", false)
            return if (s.retryOffline && !test && runAttemptCount < MAX_ATTEMPTS) {
                val why = offlineReason(applicationContext) ?: e.javaClass.simpleName
                log(s, ActivityLog.ERROR, "Couldn't reach ${source.name} ($why) · will retry")
                Result.retry()
            } else {
                fail(s, "Couldn't reach the source · ${stamp()}")
            }
        }
        dao.setSourceStatus(source.id, "${fetched.status} · ${stamp()}", fetched.ok)
        if (!fetched.ok) return fail(s, "Fetch failed (${fetched.status}) · ${stamp()}")

        val outgoing: List<Outgoing>
        if (fetched.perPerson) {
            // Each entry has its own number and text; the schedule's group isn't used.
            if (fetched.items.isEmpty()) {
                dao.setScheduleStatus(s.id, "Nothing to send ${stamp()} · no one on the list", true)
                log(s, ActivityLog.INFO, "Fetched from ${source.name} · no one on the list, nothing to send")
                return Result.success()
            }
            log(s, ActivityLog.OK, "Fetched ${fetched.items.size} per-person message(s) from ${source.name} (${fetched.millis} ms)")
            outgoing = fetched.items
        } else {
            val members = s.groupId?.let { dao.members(it) }.orEmpty()
            if (members.isEmpty()) {
                return fail(s, "No recipients: ${source.name} returned one message, so choose a group")
            }
            if (fetched.message.isBlank()) {
                return if (s.skipIfBlank) {
                    dao.setScheduleStatus(s.id, "Skipped ${stamp()} · message was blank", true)
                    log(s, ActivityLog.INFO, "Fetched from ${source.name} · message was blank, skipped")
                    Result.success()
                } else {
                    fail(s, "Message was blank · ${stamp()}")
                }
            }
            log(
                s, ActivityLog.OK,
                "Fetched from ${source.name} (${fetched.millis} ms) · ${SmsSender.segments(fetched.message)} SMS segment(s):\n" +
                    fetched.message,
            )
            // A one-person "group" is just a normal text, so only use MMS for two or more numbers.
            if (s.sendAsGroup && members.size > 1) {
                return sendGroup(s, members.map { Outgoing(it.number, it.name, fetched.message) }, fetched.message, test)
            }
            outgoing = members.map { Outgoing(it.number, it.name, fetched.message) }
        }

        var sent = 0
        val delivered = mutableListOf<Outgoing>()
        for ((i, o) in outgoing.withIndex()) {
            val who = if (o.name.isBlank()) o.to else "${o.name} (${o.to})"
            try {
                val sendStart = System.currentTimeMillis()
                if (o.isGroup) {
                    // A source entry whose "to" was a list: one group MMS to all of them.
                    SmsSender.sendGroup(applicationContext, o.group, o.text)
                    SentTagger.tagGroup(applicationContext, s.tag, o.group, o.text, sendStart)
                } else {
                    SmsSender.send(applicationContext, o.to, o.text)
                    SentTagger.tagEach(applicationContext, s.tag, listOf(o.to), o.text, sendStart)
                }
                sent++
                delivered += o
                val kindOfSend = if (o.isGroup) "Group text sent to" else "Sent to"
                log(s, ActivityLog.OK, if (fetched.perPerson) "$kindOfSend $who:\n${o.text}" else "Sent to $who")
            } catch (e: SecurityException) {
                return fail(s, "SMS permission not granted")
            } catch (e: Exception) {
                log(s, ActivityLog.ERROR, "Failed to send to $who: ${e.message ?: e.javaClass.simpleName}")
            }
            if (i < outgoing.lastIndex) delay(SEND_GAP_MS)
        }
        ReplyTracker.recordSent(applicationContext, s.id, delivered.flatMap { it.perNumber() })
        SentHistory.recordEach(applicationContext, s, delivered.filter { !it.isGroup }, test)
        delivered.filter { it.isGroup }.forEach { g ->
            val members = g.group.map { Outgoing(it, "", g.text) }
            SentHistory.recordGroup(applicationContext, s, members, g.text, test, label = g.name)
        }

        val label = if (test) "Test sent" else "Sent"
        val noun = if (fetched.perPerson) "people" else "numbers"
        val summary = "$label ${stamp()} · $sent of ${outgoing.size} $noun"
        dao.setScheduleStatus(s.id, summary, sent == outgoing.size)
        log(s, if (sent == outgoing.size) ActivityLog.OK else ActivityLog.ERROR, "$kind finished · $sent of ${outgoing.size} $noun")
        return Result.success()
    }

    /**
     * Needed for expedited work on Android 11 and older, where it runs as a short
     * foreground service with this notification. Android 12+ doesn't show it.
     */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Sending texts", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle("Sending scheduled texts")
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification)
    }

    private suspend fun sendGroup(s: Schedule, members: List<Outgoing>, text: String, test: Boolean): Result {
        val numbers = members.map { it.to }
        val sendStart = System.currentTimeMillis()
        try {
            SmsSender.sendGroup(applicationContext, numbers, text)
        } catch (e: SecurityException) {
            return fail(s, "SMS permission not granted")
        } catch (e: Exception) {
            return fail(s, "Group text failed: ${e.message ?: e.javaClass.simpleName}")
        }
        ReplyTracker.recordSent(applicationContext, s.id, members)
        SentHistory.recordGroup(applicationContext, s, members, text, test)
        SentTagger.tagGroup(applicationContext, s.tag, numbers, text, sendStart)
        val label = if (test) "Test group text sent" else "Group text sent"
        dao.setScheduleStatus(s.id, "$label ${stamp()} · ${numbers.size} numbers", true)
        log(s, ActivityLog.OK, "$label to ${numbers.size} numbers as one MMS · check the conversation for delivery")
        return Result.success()
    }

    private suspend fun log(s: Schedule, level: String, message: String) =
        ActivityLog.add(applicationContext, s, level, message)

    private suspend fun fail(s: Schedule, message: String): Result {
        dao.setScheduleStatus(s.id, message, false)
        log(s, ActivityLog.ERROR, message)
        return Result.failure()
    }

    private fun stamp(): String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMM d, h:mm a"))

    companion object {
        const val KEY_ID = "id"
        const val KEY_TEST = "test"
        const val KEY_DUE = "due"
        private const val MAX_LATE_MS = 2 * 60 * 60 * 1000L
        private const val MAX_ATTEMPTS = 8
        private const val SEND_GAP_MS = 1_500L
        private const val CHANNEL_ID = "sending"
        private const val NOTIFICATION_ID = 4101
    }
}
