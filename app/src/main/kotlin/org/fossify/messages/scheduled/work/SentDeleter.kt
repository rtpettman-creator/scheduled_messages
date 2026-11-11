package org.fossify.messages.scheduled.work

import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.telephony.PhoneNumberUtils
import org.fossify.messages.extensions.deleteMessage
import org.fossify.messages.extensions.getThreadId
import org.fossify.messages.extensions.updateLastConversationMessage
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.SentMessage
import kotlin.math.abs

/**
 * Deletes entries from the Sent history and, optionally, the texts themselves. Sent history
 * doesn't keep message ids, so each text is found again in its conversation: an outgoing SMS with
 * the same wording, or for a group text the outgoing MMS, closest to the logged send time.
 * Blocking; call off the main thread.
 */
object SentDeleter {
    private const val WINDOW_MS = 5 * 60 * 1000L

    /** Returns how many texts were deleted from conversations. */
    fun delete(context: Context, rows: List<SentMessage>, alsoTexts: Boolean): Int {
        var deleted = 0
        val threads = mutableSetOf<Long>()
        if (alsoTexts) {
            rows.forEach { row ->
                try {
                    val numbers = row.numbers.split(',').map { PhoneNumberUtils.normalizeNumber(it.trim()) }.filter { it.isNotEmpty() }
                    if (numbers.isEmpty()) return@forEach
                    val threadId = context.getThreadId(numbers.toSet())
                    val found = if (row.isGroup) findMms(context, threadId, row.at) else findSms(context, threadId, row.text, row.at)
                    if (found != null) {
                        context.deleteMessage(found.first, found.second)
                        threads += threadId
                        deleted++
                    }
                } catch (e: Exception) {
                    // Keep going; the history row is still removed.
                }
            }
        }
        AppDatabase.get(context).dao().deleteSent(rows.map { it.id })
        if (threads.isNotEmpty()) {
            context.updateLastConversationMessage(threads)
            refreshMessages()
            refreshConversations()
        }
        return deleted
    }

    /** (id, isMms) of the outgoing SMS with this text closest to [at]. */
    private fun findSms(context: Context, threadId: Long, text: String, at: Long): Pair<Long, Boolean>? =
        context.contentResolver.query(
            Sms.CONTENT_URI,
            arrayOf(Sms._ID, Sms.DATE),
            "${Sms.THREAD_ID} = ? AND ${Sms.TYPE} != ? AND ${Sms.BODY} = ? AND ${Sms.DATE} BETWEEN ? AND ?",
            arrayOf(
                threadId.toString(), Sms.MESSAGE_TYPE_INBOX.toString(), text,
                (at - WINDOW_MS).toString(), (at + WINDOW_MS).toString(),
            ),
            null,
        )?.use { c ->
            var best: Pair<Long, Long>? = null
            while (c.moveToNext()) {
                val gap = abs(c.getLong(1) - at)
                if (best == null || gap < best.second) best = c.getLong(0) to gap
            }
            best?.let { it.first to false }
        }

    /** (id, isMms) of the outgoing MMS closest to [at]. MMS dates are in seconds. */
    private fun findMms(context: Context, threadId: Long, at: Long): Pair<Long, Boolean>? {
        val atSec = at / 1000
        val window = WINDOW_MS / 1000
        return context.contentResolver.query(
            Mms.CONTENT_URI,
            arrayOf(Mms._ID, Mms.DATE),
            "${Mms.THREAD_ID} = ? AND ${Mms.MESSAGE_BOX} != ? AND ${Mms.DATE} BETWEEN ? AND ?",
            arrayOf(threadId.toString(), Mms.MESSAGE_BOX_INBOX.toString(), (atSec - window).toString(), (atSec + window).toString()),
            null,
        )?.use { c ->
            var best: Pair<Long, Long>? = null
            while (c.moveToNext()) {
                val gap = abs(c.getLong(1) - atSec)
                if (best == null || gap < best.second) best = c.getLong(0) to gap
            }
            best?.let { it.first to true }
        }
    }
}
