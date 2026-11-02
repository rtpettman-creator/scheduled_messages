package org.fossify.messages.folders

import android.content.Context
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.markThreadMessagesRead
import org.fossify.messages.scheduled.work.ReplyTracker

/** Fork-specific handling shared by SmsReceiver and MmsReceiver. Runs on a background thread. */
object IncomingTexts {

    /**
     * Files the conversation by the folder rules, logs replies to scheduled texts, and applies
     * the folder's "mark read" setting. Returns false when the notification should be skipped.
     */
    fun onReceived(context: Context, threadId: Long, address: String, senderName: String, body: String): Boolean {
        ReplyTracker.onIncoming(context, address, senderName, body)
        val folder = try {
            FolderRules.route(context, threadId, address, body)
        } catch (e: Exception) {
            null // a broken rule must never lose a text; it just stays in the Inbox
        }
        if (folder?.markRead == true) {
            context.markThreadMessagesRead(threadId)
            context.conversationsDB.markRead(threadId)
        }
        return folder?.notify != false
    }
}
