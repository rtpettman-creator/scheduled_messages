package org.fossify.messages.folders

import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.extensions.updateLastConversationMessage
import org.fossify.messages.helpers.MessagingCache
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.Folder
import org.fossify.messages.scheduled.data.LogEntry
import org.fossify.messages.scheduled.work.ActivityLog
import org.fossify.messages.tags.TagCleanup
import java.util.concurrent.TimeUnit

/**
 * Deletes texts older than a folder's "delete after" setting from the conversations filed in
 * it. Locked messages and drafts are always kept. Blocking; runs on a worker thread.
 */
object FolderCleanup {
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val WORK = "folder-cleanup"

    /** Runs the cleanup about once a day. */
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<FolderCleanupWorker>(1, TimeUnit.DAYS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun threadsIn(context: Context, folderId: Long): List<Long> =
        AppDatabase.get(context).dao().threadFoldersSync().filter { it.folderId == folderId }.map { it.threadId }

    // SMS dates are in milliseconds, MMS dates in seconds.
    private fun smsWhere(cutoffMs: Long) =
        "${Sms.THREAD_ID} = ? AND ${Sms.DATE} < $cutoffMs AND ${Sms.LOCKED} = 0 AND ${Sms.TYPE} != ${Sms.MESSAGE_TYPE_DRAFT}"

    private fun mmsWhere(cutoffMs: Long) =
        "${Mms.THREAD_ID} = ? AND ${Mms.DATE} < ${cutoffMs / 1000} AND ${Mms.LOCKED} = 0 AND ${Mms.MESSAGE_BOX} != ${Mms.MESSAGE_BOX_DRAFTS}"

    private fun ids(context: Context, uri: android.net.Uri, where: String, threadId: Long): List<Long> =
        context.contentResolver.query(uri, arrayOf("_id"), where, arrayOf(threadId.toString()), null)?.use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0)) }
        } ?: emptyList()

    /** How many texts a cleanup with [days] would delete from [folderId] right now. */
    fun countOld(context: Context, folderId: Long, days: Int): Int {
        if (days <= 0) return 0
        val cutoff = System.currentTimeMillis() - days * DAY_MS
        return threadsIn(context, folderId).sumOf { t ->
            ids(context, Sms.CONTENT_URI, smsWhere(cutoff), t).size + ids(context, Mms.CONTENT_URI, mmsWhere(cutoff), t).size
        }
    }

    /** Cleans every folder that has a "delete after" setting. Returns the number of texts deleted. */
    fun runAll(context: Context): Int =
        AppDatabase.get(context).dao().foldersSync().filter { it.autoDeleteDays > 0 }.sumOf { run(context, it) }

    /** Deletes [folder]'s old texts, logs it, and returns how many were deleted. */
    fun run(context: Context, folder: Folder): Int {
        if (folder.autoDeleteDays <= 0) return 0
        val cutoff = System.currentTimeMillis() - folder.autoDeleteDays * DAY_MS
        var deleted = 0
        var emptied = 0
        for (threadId in threadsIn(context, folder.id)) {
            val sms = ids(context, Sms.CONTENT_URI, smsWhere(cutoff), threadId)
            val mms = ids(context, Mms.CONTENT_URI, mmsWhere(cutoff), threadId)
            if (sms.isEmpty() && mms.isEmpty()) continue
            try {
                val args = arrayOf(threadId.toString())
                deleted += context.contentResolver.delete(Sms.CONTENT_URI, smsWhere(cutoff), args)
                deleted += context.contentResolver.delete(Mms.CONTENT_URI, mmsWhere(cutoff), args)
            } catch (e: Exception) {
                continue
            }
            sms.forEach { context.messagesDB.delete(it); TagCleanup.onMessageDeleted(context, it, false) }
            mms.forEach { context.messagesDB.delete(it); TagCleanup.onMessageDeleted(context, it, true) }

            val left = ids(context, Sms.CONTENT_URI, "${Sms.THREAD_ID} = ?", threadId).size +
                ids(context, Mms.CONTENT_URI, "${Mms.THREAD_ID} = ?", threadId).size
            if (left == 0) {
                // Nothing left: drop the conversation from the list. Its folder assignment
                // goes too, so the folder rules file the sender again if they text later.
                context.conversationsDB.deleteThreadId(threadId)
                context.messagesDB.deleteThreadMessages(threadId)
                MessagingCache.participantsCache.remove(threadId)
                TagCleanup.onConversationDeleted(context, threadId)
                emptied++
            } else {
                context.updateLastConversationMessage(threadId)
            }
        }
        if (deleted > 0) {
            AppDatabase.get(context).dao().insertLogSync(
                LogEntry(
                    scheduleName = "Folder cleanup: ${folder.name}",
                    level = ActivityLog.INFO,
                    message = "Deleted $deleted text${if (deleted == 1) "" else "s"} older than ${folder.autoDeleteDays} days" +
                        if (emptied > 0) " · removed $emptied empty conversation${if (emptied == 1) "" else "s"}" else "",
                )
            )
        }
        return deleted
    }
}

class FolderCleanupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            FolderCleanup.runAll(applicationContext)
        } catch (e: Exception) {
            // Try again tomorrow.
        }
        return Result.success()
    }
}
