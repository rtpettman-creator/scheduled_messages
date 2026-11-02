package org.fossify.messages.scheduled.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.Schedule
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Alarm scheduling and send-job queueing. */
object Schedules {
    const val EXTRA_ID = "scheduleId"

    /** Next run strictly after [from], or null when no day is selected. */
    fun nextDateTime(daysMask: Int, hour: Int, minute: Int, from: ZonedDateTime): ZonedDateTime? {
        if (daysMask == 0) return null
        for (offset in 0..7) {
            val date = from.toLocalDate().plusDays(offset.toLong())
            val dayIndex = date.dayOfWeek.value % 7 // Sunday = 0
            if (daysMask and (1 shl dayIndex) == 0) continue
            val candidate = date.atTime(hour, minute).atZone(from.zone) // handles DST shifts
            if (candidate.isAfter(from)) return candidate
        }
        return null
    }

    fun nextTrigger(s: Schedule, from: ZonedDateTime = ZonedDateTime.now()): Long? =
        nextDateTime(s.daysMask, s.hour, s.minute, from)?.toInstant()?.toEpochMilli()

    fun upcoming(s: Schedule, count: Int): List<ZonedDateTime> {
        val out = mutableListOf<ZonedDateTime>()
        var from = ZonedDateTime.now()
        repeat(count) {
            val next = nextDateTime(s.daysMask, s.hour, s.minute, from) ?: return out
            out += next
            from = next
        }
        return out
    }

    /** (Re)sets the alarm for the schedule's next run, or cancels it when disabled. */
    fun schedule(context: Context, s: Schedule) {
        cancel(context, s.id)
        if (!s.enabled) return
        val at = nextTrigger(s) ?: return
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pi = pendingIntent(context, s.id)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun cancel(context: Context, id: Long) {
        context.getSystemService(AlarmManager::class.java).cancel(pendingIntent(context, id))
    }

    suspend fun rescheduleAll(context: Context) {
        AppDatabase.get(context).dao().enabledSchedules().forEach { schedule(context, it) }
    }

    /** Queues the fetch-and-send job. Test sends skip the lateness check. */
    fun enqueueSend(context: Context, s: Schedule, test: Boolean) {
        val constraints = Constraints.Builder().apply {
            if (s.retryOffline || test) setRequiredNetworkType(NetworkType.CONNECTED)
        }.build()
        val request = OneTimeWorkRequestBuilder<SendWorker>()
            .setInputData(
                workDataOf(
                    SendWorker.KEY_ID to s.id,
                    SendWorker.KEY_TEST to test,
                    SendWorker.KEY_DUE to System.currentTimeMillis(),
                )
            )
            .setConstraints(constraints)
            // Run right away instead of whenever Android gets around to it.
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        val name = if (test) "test-${s.id}" else "send-${s.id}"
        val policy = if (test) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        WorkManager.getInstance(context).enqueueUniqueWork(name, policy, request)
    }

    fun cancelWork(context: Context, id: Long) {
        WorkManager.getInstance(context).apply {
            cancelUniqueWork("send-$id")
            cancelUniqueWork("test-$id")
        }
    }

    private fun pendingIntent(context: Context, id: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            id.toInt(),
            Intent(context, AlarmReceiver::class.java).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
