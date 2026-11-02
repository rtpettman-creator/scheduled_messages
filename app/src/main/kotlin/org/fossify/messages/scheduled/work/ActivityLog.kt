package org.fossify.messages.scheduled.work

import android.content.Context
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.LogEntry
import org.fossify.messages.scheduled.data.Schedule
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Writes lines to the Activity tab. Logging never throws, so it can't break a send. */
object ActivityLog {
    const val INFO = "info"
    const val OK = "ok"
    const val ERROR = "error"
    /** An incoming text from someone a schedule recently texted. */
    const val REPLY = "reply"

    suspend fun add(context: Context, s: Schedule?, level: String, message: String) {
        try {
            val dao = AppDatabase.get(context).dao()
            dao.insertLog(LogEntry(scheduleId = s?.id, scheduleName = s?.name.orEmpty(), level = level, message = message))
            dao.pruneLog()
        } catch (e: Exception) {
            // Ignore: the log is a convenience.
        }
    }

    /** "Sun, Nov 8 at 7:00 PM" for the next run, or null when the schedule won't run. */
    fun nextRunLabel(s: Schedule): String? =
        if (!s.enabled) null
        else Schedules.nextTrigger(s)?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("EEE, MMM d 'at' h:mm a"))
        }
}
