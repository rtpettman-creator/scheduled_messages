package org.fossify.messages.scheduled.work

import android.content.Context
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.Schedule
import org.fossify.messages.scheduled.data.SentMessage

/** Keeps a searchable copy of every text a schedule sent (the Sent tab). */
object SentHistory {

    /** Separate texts: one row per person. */
    fun recordEach(context: Context, s: Schedule, sent: List<Outgoing>, test: Boolean) =
        save(context, sent.map { o ->
            SentMessage(
                scheduleId = s.id,
                scheduleName = s.name,
                recipients = o.name.ifBlank { o.to },
                numbers = o.to,
                text = o.text,
                isTest = test,
            )
        })

    /** One group MMS: one row listing everyone, or titled [label] when the source named the group. */
    fun recordGroup(context: Context, s: Schedule, members: List<Outgoing>, text: String, test: Boolean, label: String = "") =
        save(context, listOf(
            SentMessage(
                scheduleId = s.id,
                scheduleName = s.name,
                recipients = label.ifBlank { members.joinToString(", ") { it.name.ifBlank { it.to } } },
                numbers = members.joinToString(",") { it.to },
                text = text,
                isGroup = true,
                isTest = test,
            )
        ))

    private fun save(context: Context, rows: List<SentMessage>) {
        if (rows.isEmpty()) return
        try {
            AppDatabase.get(context).dao().insertSent(rows)
        } catch (e: Exception) {
            // History is a convenience; never let it break a send.
        }
    }
}
