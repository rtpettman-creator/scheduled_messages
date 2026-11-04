package org.fossify.messages.scheduled.work

import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.telephony.PhoneNumberUtils
import kotlinx.coroutines.delay
import org.fossify.messages.extensions.getThreadId
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.MessageTag
import org.fossify.messages.scheduled.data.Tag

/**
 * Puts a schedule's tag on the texts it just sent. The sending code doesn't hand back message
 * ids, so this looks up the newest outgoing message in each conversation since the send began.
 */
object SentTagger {
    private const val MMS_WAIT_STEPS = 10
    private const val MMS_WAIT_MS = 1_000L

    /** One SMS per number. [since] is when sending started, in milliseconds. */
    fun tagEach(context: Context, tagName: String, numbers: List<String>, text: String, since: Long) {
        val tagId = tagId(context, tagName) ?: return
        val dao = AppDatabase.get(context).dao()
        numbers.forEach { number ->
            try {
                val threadId = context.getThreadId(PhoneNumberUtils.normalizeNumber(number))
                latestSms(context, threadId, since)?.let { (id, date) ->
                    dao.addMessageTag(MessageTag(id, false, tagId, threadId, text, date))
                }
            } catch (e: Exception) {
                // Tagging is a convenience; the text was still sent.
            }
        }
    }

    /** One group MMS. The MMS is saved a moment after it's handed off, so wait for it briefly. */
    suspend fun tagGroup(context: Context, tagName: String, numbers: List<String>, text: String, since: Long) {
        val tagId = tagId(context, tagName) ?: return
        try {
            val threadId = context.getThreadId(numbers.map { PhoneNumberUtils.normalizeNumber(it) }.toSet())
            repeat(MMS_WAIT_STEPS) {
                latestMms(context, threadId, since)?.let { (id, date) ->
                    AppDatabase.get(context).dao().addMessageTag(MessageTag(id, true, tagId, threadId, text, date))
                    return
                }
                delay(MMS_WAIT_MS)
            }
        } catch (e: Exception) {
            // Tagging is a convenience; the text was still sent.
        }
    }

    /** The tag's id, creating it if needed; null when the schedule has no tag. */
    private fun tagId(context: Context, tagName: String): Long? {
        val name = tagName.trim().removePrefix("#").trim()
        if (name.isEmpty()) return null
        val dao = AppDatabase.get(context).dao()
        return dao.tagByName(name)?.id ?: dao.insertTag(Tag(name = name))
    }

    /** (id, date in seconds) of the newest outgoing SMS in the thread since [since]. */
    private fun latestSms(context: Context, threadId: Long, since: Long): Pair<Long, Int>? =
        context.contentResolver.query(
            Sms.CONTENT_URI,
            arrayOf(Sms._ID, Sms.DATE),
            "${Sms.THREAD_ID} = ? AND ${Sms.TYPE} != ? AND ${Sms.DATE} >= ?",
            arrayOf(threadId.toString(), Sms.MESSAGE_TYPE_INBOX.toString(), (since - 5_000).toString()),
            "${Sms.DATE} DESC",
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) to (c.getLong(1) / 1000).toInt() else null }

    /** Same for MMS, whose dates are stored in seconds. */
    private fun latestMms(context: Context, threadId: Long, since: Long): Pair<Long, Int>? =
        context.contentResolver.query(
            Mms.CONTENT_URI,
            arrayOf(Mms._ID, Mms.DATE),
            "${Mms.THREAD_ID} = ? AND ${Mms.MESSAGE_BOX} != ? AND ${Mms.DATE} >= ?",
            arrayOf(threadId.toString(), Mms.MESSAGE_BOX_INBOX.toString(), (since / 1000 - 5).toString()),
            "${Mms.DATE} DESC",
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) to c.getLong(1).toInt() else null }
}
