package org.fossify.messages.scheduled.work

import android.content.Context
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.LogEntry
import org.fossify.messages.scheduled.data.SentTo

/**
 * Remembers who each schedule texted, and logs incoming texts from those numbers to the
 * Activity tab as replies. Works for separate texts and for replies in a group MMS thread.
 */
object ReplyTracker {
    private const val REPLY_WINDOW_MS = 3 * 24 * 60 * 60 * 1000L
    private const val KEEP_MS = 30 * 24 * 60 * 60 * 1000L

    /** Last 10 digits, so "+1 (555) 123-4567" and "5551234567" match. */
    fun key(number: String): String = number.filter(Char::isDigit).takeLast(10)

    fun recordSent(context: Context, scheduleId: Long, recipients: List<Outgoing>) {
        try {
            val dao = AppDatabase.get(context).dao()
            val now = System.currentTimeMillis()
            dao.insertSentTo(recipients.map { SentTo(scheduleId = scheduleId, number = key(it.to), name = it.name, at = now) })
            dao.pruneSentTo(now - KEEP_MS)
        } catch (e: Exception) {
            // Reply logging is a convenience; never let it break a send.
        }
    }

    /** Called for every incoming SMS/MMS, on a background thread. */
    fun onIncoming(context: Context, address: String, senderName: String, body: String) {
        try {
            val number = key(address)
            if (number.length < 7) return
            val dao = AppDatabase.get(context).dao()
            val sent = dao.latestSentTo(number, System.currentTimeMillis() - REPLY_WINDOW_MS) ?: return
            val schedule = dao.scheduleSync(sent.scheduleId) ?: return
            val who = sent.name.ifBlank { senderName.takeIf { it != address } ?: address }
            val text = body.ifBlank { "(picture or attachment)" }
            dao.insertLogSync(
                LogEntry(
                    scheduleId = schedule.id,
                    scheduleName = schedule.name,
                    level = ActivityLog.REPLY,
                    message = "Reply from $who:\n$text",
                )
            )
        } catch (e: Exception) {
            // Ignore: logging must never get in the way of receiving a text.
        }
    }
}
