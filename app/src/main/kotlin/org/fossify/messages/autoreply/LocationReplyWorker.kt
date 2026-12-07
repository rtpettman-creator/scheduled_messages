package org.fossify.messages.autoreply

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.AutoReply
import org.fossify.messages.scheduled.work.ActivityLog
import org.fossify.messages.scheduled.work.ReplyTracker
import java.util.concurrent.TimeUnit

/**
 * Sends an auto-reply after its delay, once it knows where you are: skips it if you're home
 * (for "away from home" rules) or driving (for "not driving" rules), and fills in {place}.
 */
class LocationReplyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val rule = AppDatabase.get(ctx).dao().enabledAutoReplies().firstOrNull { it.id == inputData.getLong(KEY_RULE, -1) }
            ?: return@withContext Result.success()
        val address = inputData.getString(KEY_ADDRESS) ?: return@withContext Result.success()
        val name = inputData.getString(KEY_NAME).orEmpty()
        val who = name.ifBlank { address }

        try {
            if (rule.notDriving && Driving.isDriving(ctx)) {
                AutoReplies.log(ctx, rule, ActivityLog.INFO, "Didn't reply to $who: you're driving")
                return@withContext Result.success()
            }
            val values = mutableMapOf<String, String>()
            if (rule.awayFromHome || AutoReplies.mentionsPlace(rule)) {
                val at = Whereabouts.currentLocation(ctx)
                if (at == null) {
                    AutoReplies.log(ctx, rule, ActivityLog.ERROR, "Didn't reply to $who: couldn't get your location " +
                        if (!Whereabouts.hasBackgroundPermission(ctx)) "(location isn't allowed all the time)" else "")
                    return@withContext Result.success()
                }
                if (rule.awayFromHome && Whereabouts.isHome(ctx, at)) {
                    AutoReplies.log(ctx, rule, ActivityLog.INFO, "Didn't reply to $who: you're home")
                    return@withContext Result.success()
                }
                if (AutoReplies.mentionsPlace(rule)) {
                    val place = Whereabouts.describe(ctx, at)
                    if (place == null) {
                        AutoReplies.log(ctx, rule, ActivityLog.ERROR, "Didn't reply to $who: couldn't tell where you are" +
                            (Whereabouts.lastError?.let { "\n$it" } ?: ""))
                        return@withContext Result.success()
                    }
                    values[AutoReplies.PLACE] = place
                }
            }
            AutoReplies.send(ctx, rule, address, name, values)
        } catch (e: Exception) {
            AutoReplies.log(ctx, rule, ActivityLog.ERROR, "Auto-reply to $who failed: ${e.message}")
        }
        Result.success()
    }

    companion object {
        private const val KEY_RULE = "rule"
        private const val KEY_ADDRESS = "address"
        private const val KEY_NAME = "name"

        /** One pending reply per rule and person: more texts while it waits don't stack up replies. */
        fun enqueue(context: Context, rule: AutoReply, address: String, name: String) {
            val request = OneTimeWorkRequestBuilder<LocationReplyWorker>()
                .setInitialDelay(rule.delayMinutes.toLong(), TimeUnit.MINUTES)
                .setInputData(workDataOf(KEY_RULE to rule.id, KEY_ADDRESS to address, KEY_NAME to name))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "auto-reply-${rule.id}-${ReplyTracker.key(address)}",
                ExistingWorkPolicy.KEEP,
                request,
            )
        }
    }
}
