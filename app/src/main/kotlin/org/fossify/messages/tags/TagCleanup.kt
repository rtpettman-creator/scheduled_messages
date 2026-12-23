package org.fossify.messages.tags

import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.helpers.GroupAvatars
import org.fossify.messages.scheduled.data.AppDatabase

/**
 * Keeps tags (and folder assignments) from pointing at deleted messages and conversations.
 * Blocking; called from Fossify's delete functions, which already run off the main thread.
 */
object TagCleanup {

    fun onMessageDeleted(context: Context, id: Long, isMms: Boolean) {
        try {
            AppDatabase.get(context).dao().removeTagsForMessage(id, isMms)
        } catch (e: Exception) {
            // Cleanup is best effort; the delete itself already happened.
        }
    }

    fun onConversationDeleted(context: Context, threadId: Long) {
        try {
            val dao = AppDatabase.get(context).dao()
            dao.removeConversationTags(threadId)
            dao.removeMessageTagsInThread(threadId)
            dao.clearThreadFolder(threadId)
            GroupAvatars.remove(context, threadId)
        } catch (e: Exception) {
            // Best effort, as above.
        }
    }

    /** Removes tags left behind by deletes made before this cleanup existed. */
    fun prune(context: Context) {
        try {
            val dao = AppDatabase.get(context).dao()
            dao.taggedThreadIds()
                .filter { context.conversationsDB.getConversationWithThreadId(it) == null && !threadExists(context, it) }
                .forEach { dao.removeConversationTags(it) }
            dao.allMessageTags()
                .filter { !messageExists(context, it.messageId, it.isMms) }
                .forEach { dao.removeTagsForMessage(it.messageId, it.isMms) }
        } catch (e: Exception) {
            // Best effort.
        }
    }

    private fun messageExists(context: Context, id: Long, isMms: Boolean): Boolean {
        val uri = if (isMms) Mms.CONTENT_URI else Sms.CONTENT_URI
        return context.contentResolver.query(uri, arrayOf("_id"), "_id = ?", arrayOf(id.toString()), null)
            ?.use { it.count > 0 } ?: true // can't tell: keep the tag
    }

    private fun threadExists(context: Context, threadId: Long): Boolean =
        context.contentResolver.query(Sms.CONTENT_URI, arrayOf("_id"), "thread_id = ?", arrayOf(threadId.toString()), null)
            ?.use { it.count > 0 } == true ||
            context.contentResolver.query(Mms.CONTENT_URI, arrayOf("_id"), "thread_id = ?", arrayOf(threadId.toString()), null)
                ?.use { it.count > 0 } == true
}
