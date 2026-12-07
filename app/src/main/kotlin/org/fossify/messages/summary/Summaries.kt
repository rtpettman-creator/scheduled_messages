package org.fossify.messages.summary

import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import androidx.core.content.edit
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.folders.FolderRules
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.work.ReplyTracker
import java.time.LocalDate
import java.time.ZoneId

/** Someone you texted with during the day. */
data class PersonDay(val threadId: Long, val name: String, val received: Int, val sent: Int, val replied: Boolean)

/** A conversation whose last real message is theirs. */
data class Waiting(val threadId: Long, val name: String, val since: Long, val snippet: String)

data class DaySummary(
    val day: LocalDate,
    /** Inbox conversations only; texts filed in folders are counted in [inFolders]. */
    val people: List<PersonDay>,
    val received: Int,
    val sent: Int,
    val inFolders: Int,
    val scheduledSent: Int,
    val autoReplies: Int,
    val waiting: List<Waiting>,
) {
    val peopleWhoTexted get() = people.count { it.received > 0 }
    val repliedTo get() = people.count { it.received > 0 && it.replied }

    /** One line for a notification title. */
    fun headline(today: Boolean): String {
        val label = if (today) "Today" else "Yesterday"
        return if (received == 0) "$label: no texts from people"
        else "$label: $received text${s(received)} from $peopleWhoTexted ${if (peopleWhoTexted == 1) "person" else "people"}"
    }

    /** Short plain-text body, also suitable for an email. */
    fun details(): String = buildList {
        if (peopleWhoTexted > 0) add("You replied to $repliedTo of $peopleWhoTexted")
        if (waiting.isNotEmpty()) {
            add("${waiting.size} waiting for a reply: " + waiting.take(4).joinToString(", ") { it.name } +
                if (waiting.size > 4) " +${waiting.size - 4}" else "")
        }
        if (scheduledSent > 0) add("$scheduledSent scheduled text${s(scheduledSent)} sent")
        if (autoReplies > 0) add("$autoReplies auto-repl${if (autoReplies == 1) "y" else "ies"}")
        if (inFolders > 0) add("$inFolders more in folders")
    }.joinToString(" · ")

    private fun s(n: Int) = if (n == 1) "" else "s"
}

/**
 * Works out the daily summary and the "needs a reply" list from the phone's messages.
 * Blocking; call off the main thread.
 */
object Summaries {
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    /** How far back "needs a reply" looks. */
    private const val WAITING_WINDOW_DAYS = 14L

    /** An outgoing text this close to an auto-reply is that auto-reply, not a real answer. */
    private const val AUTO_REPLY_SLACK_MS = 2 * 60 * 1000L

    /** iPhone reactions ("Liked “…”") don't need a reply. */
    private val REACTION = Regex("""^(Liked|Loved|Laughed at|Emphasized|Disliked|Questioned|Reacted .{1,8} to) [“"]""")

    private class Msg(val threadId: Long, val incoming: Boolean, val date: Long, val address: String, val body: String)

    private fun messages(context: Context, fromMs: Long, toMs: Long): List<Msg> {
        val out = ArrayList<Msg>()
        context.contentResolver.query(
            Sms.CONTENT_URI,
            arrayOf(Sms.THREAD_ID, Sms.TYPE, Sms.DATE, Sms.ADDRESS, Sms.BODY),
            "${Sms.DATE} >= ? AND ${Sms.DATE} < ? AND ${Sms.TYPE} IN (${Sms.MESSAGE_TYPE_INBOX}, ${Sms.MESSAGE_TYPE_SENT}, ${Sms.MESSAGE_TYPE_OUTBOX})",
            arrayOf(fromMs.toString(), toMs.toString()),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                out += Msg(c.getLong(0), c.getInt(1) == Sms.MESSAGE_TYPE_INBOX, c.getLong(2), c.getString(3).orEmpty(), c.getString(4).orEmpty())
            }
        }
        // MMS dates are in seconds.
        context.contentResolver.query(
            Mms.CONTENT_URI,
            arrayOf(Mms.THREAD_ID, Mms.MESSAGE_BOX, Mms.DATE),
            "${Mms.DATE} >= ? AND ${Mms.DATE} < ? AND ${Mms.MESSAGE_BOX} IN (${Mms.MESSAGE_BOX_INBOX}, ${Mms.MESSAGE_BOX_SENT}, ${Mms.MESSAGE_BOX_OUTBOX})",
            arrayOf((fromMs / 1000).toString(), (toMs / 1000).toString()),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                out += Msg(c.getLong(0), c.getInt(1) == Mms.MESSAGE_BOX_INBOX, c.getLong(2) * 1000, "", "")
            }
        }
        return out
    }

    private class Lookup(context: Context) {
        val folderOf = AppDatabase.get(context).dao().threadFoldersSync().associate { it.threadId to it.folderId }
        private val conversations = HashMap<Long, org.fossify.messages.models.Conversation?>()
        private val db = context.conversationsDB
        fun conversation(threadId: Long) = conversations.getOrPut(threadId) { db.getConversationWithThreadId(threadId) }
        fun name(threadId: Long, address: String) = conversation(threadId)?.title?.takeIf { it.isNotBlank() } ?: address.ifBlank { "Unknown" }

        /** Texts from businesses, filed in folders, archived or in groups aren't "people" for the summary. */
        fun isPerson(threadId: Long, address: String): Boolean {
            if (threadId in folderOf) return false
            // Threads missing from the conversation list (hidden, deleted, system) don't count.
            val c = conversation(threadId) ?: return false
            if (c.isArchived || c.isGroupConversation) return false
            val number = c.phoneNumber.ifBlank { address }
            return number.isBlank() || !FolderRules.isShortCode(number)
        }
    }

    fun dayRange(day: LocalDate): Pair<Long, Long> {
        val zone = ZoneId.systemDefault()
        return day.atStartOfDay(zone).toInstant().toEpochMilli() to day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    fun summarize(context: Context, day: LocalDate): DaySummary {
        val (start, end) = dayRange(day)
        val lookup = Lookup(context)
        val msgs = messages(context, start, end)
        val (personal, other) = msgs.partition { lookup.isPerson(it.threadId, it.address) }
        val people = personal.groupBy { it.threadId }.map { (threadId, list) ->
            val firstIn = list.filter { it.incoming }.minOfOrNull { it.date }
            val lastOut = list.filter { !it.incoming }.maxOfOrNull { it.date }
            PersonDay(
                threadId = threadId,
                name = lookup.name(threadId, list.firstOrNull { it.address.isNotBlank() }?.address.orEmpty()),
                received = list.count { it.incoming },
                sent = list.count { !it.incoming },
                replied = firstIn != null && lastOut != null && lastOut > firstIn,
            )
        }.sortedWith(compareByDescending<PersonDay> { it.received + it.sent }.thenBy { it.name })
        val dao = AppDatabase.get(context).dao()
        return DaySummary(
            day = day,
            people = people,
            received = personal.count { it.incoming },
            sent = personal.count { !it.incoming },
            inFolders = other.count { it.incoming && it.threadId in lookup.folderOf },
            scheduledSent = dao.countScheduledSent(start, end),
            autoReplies = dao.countAutoReplies(start, end),
            waiting = waiting(context, lookup),
        )
    }

    /** Conversations from the last two weeks where they texted last (ignoring auto-replies and reactions). */
    fun waiting(context: Context): List<Waiting> = waiting(context, Lookup(context))

    private fun waiting(context: Context, lookup: Lookup): List<Waiting> {
        val now = System.currentTimeMillis()
        val autoReplies = AppDatabase.get(context).dao().allAutoReplySent().groupBy({ it.number }, { it.at })
        val done = prefs(context)
        return messages(context, now - WAITING_WINDOW_DAYS * DAY_MS, now + DAY_MS)
            .filter { lookup.isPerson(it.threadId, it.address) }
            .groupBy { it.threadId }
            .mapNotNull { (threadId, list) ->
                val address = list.firstOrNull { it.address.isNotBlank() }?.address.orEmpty()
                val autoTimes = autoReplies[ReplyTracker.key(lookup.conversation(threadId)?.phoneNumber ?: address)].orEmpty()
                val lastIn = list.filter { it.incoming && !REACTION.containsMatchIn(it.body) }.maxByOrNull { it.date } ?: return@mapNotNull null
                val answered = list.any { m ->
                    !m.incoming && m.date > lastIn.date && autoTimes.none { kotlin.math.abs(it - m.date) < AUTO_REPLY_SLACK_MS }
                }
                if (answered || done.getLong(threadId.toString(), 0) >= lastIn.date) return@mapNotNull null
                Waiting(
                    threadId = threadId,
                    name = lookup.name(threadId, address),
                    since = lastIn.date,
                    snippet = lastIn.body.ifBlank { lookup.conversation(threadId)?.snippet.orEmpty() },
                )
            }
            .sortedBy { it.since }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("needs_reply_done", Context.MODE_PRIVATE)

    /** Hides a conversation from "needs a reply" until they text again. */
    fun markDone(context: Context, w: Waiting) = prefs(context).edit { putLong(w.threadId.toString(), w.since) }
}
