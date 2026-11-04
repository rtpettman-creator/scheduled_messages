package org.fossify.messages.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.R
import org.fossify.messages.activities.ThreadActivity
import org.fossify.messages.helpers.THREAD_ID
import org.fossify.messages.helpers.THREAD_TITLE
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.Reminder
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Alarms and notifications for reply reminders and to-dos. Blocking; call off the main thread. */
object Reminders {
    const val EXTRA_ID = "reminderId"
    private const val CHANNEL_ID = "reminders"
    private const val SNOOZE_MS = 60 * 60 * 1000L

    /** Quick picks shown when setting a reminder. */
    fun quickTimes(now: ZonedDateTime = ZonedDateTime.now()): List<Pair<String, ZonedDateTime>> {
        val evening = now.toLocalDate().atTime(18, 0).atZone(now.zone)
        val tomorrow = now.toLocalDate().plusDays(1).atTime(8, 0).atZone(now.zone)
        return listOfNotNull(
            "In 1 hour" to now.plusHours(1),
            "In 3 hours" to now.plusHours(3),
            if (evening.isAfter(now.plusMinutes(30))) "This evening (6 PM)" to evening else null,
            "Tomorrow morning (8 AM)" to tomorrow,
        )
    }

    fun label(at: Long): String =
        Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEE, MMM d 'at' h:mm a"))

    fun save(context: Context, reminder: Reminder): Reminder {
        val dao = AppDatabase.get(context).dao()
        val id = dao.upsertReminder(reminder)
        val saved = if (reminder.id == 0L) reminder.copy(id = id) else reminder
        schedule(context, saved)
        return saved
    }

    fun markDone(context: Context, id: Long) {
        val dao = AppDatabase.get(context).dao()
        dao.reminderSync(id)?.let { dao.upsertReminder(it.copy(done = true)) }
        cancel(context, id)
    }

    fun delete(context: Context, id: Long) {
        cancel(context, id)
        AppDatabase.get(context).dao().deleteReminder(id)
    }

    fun rescheduleAll(context: Context) {
        AppDatabase.get(context).dao().pendingReminders().forEach { schedule(context, it) }
    }

    private fun schedule(context: Context, r: Reminder) {
        cancel(context, r.id)
        if (r.done) return
        val alarms = context.getSystemService(AlarmManager::class.java)
        val at = maxOf(r.at, System.currentTimeMillis() + 1000) // a missed time (e.g. after reboot) fires right away
        val pi = alarmIntent(context, r.id)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun cancel(context: Context, id: Long) {
        context.getSystemService(AlarmManager::class.java).cancel(alarmIntent(context, id))
        context.getSystemService(NotificationManager::class.java).cancel(notificationId(id))
    }

    private fun alarmIntent(context: Context, id: Long) = PendingIntent.getBroadcast(
        context,
        id.toInt(),
        Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notificationId(id: Long) = (0x52000000 + id).toInt()

    fun show(context: Context, r: Reminder) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Reminders", NotificationManager.IMPORTANCE_HIGH)
        )
        val open = if (r.threadId != null) {
            Intent(context, ThreadActivity::class.java)
                .putExtra(THREAD_ID, r.threadId)
                .putExtra(THREAD_TITLE, r.title)
        } else {
            Intent(context, RemindersActivity::class.java)
        }
        val code = r.id.toInt()
        val openPi = PendingIntent.getActivity(
            context, code, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        fun action(action: String) = PendingIntent.getBroadcast(
            context,
            code,
            Intent(context, ReminderReceiver::class.java).setAction(action).putExtra(EXTRA_ID, r.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (r.threadId != null) "Reply to ${r.title}" else r.title
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_messenger)
            .setColor(context.getProperPrimaryColor())
            .setContentTitle(title)
            .setContentText(r.note.ifBlank { null })
            .setStyle(NotificationCompat.BigTextStyle().bigText(r.note.ifBlank { null }))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .addAction(0, "Done", action(ReminderReceiver.ACTION_DONE))
            .addAction(0, "Snooze 1 hour", action(ReminderReceiver.ACTION_SNOOZE))
            .build()
        nm.notify(notificationId(r.id), notification)
    }

    fun snooze(context: Context, id: Long) {
        val r = AppDatabase.get(context).dao().reminderSync(id) ?: return
        save(context, r.copy(at = System.currentTimeMillis() + SNOOZE_MS, done = false))
    }
}

/** Fires the reminder notification, and handles its Done and Snooze buttons. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(Reminders.EXTRA_ID, -1)
        if (id < 0) return
        val pending = goAsync()
        ensureBackgroundThread {
            try {
                when (intent.action) {
                    ACTION_DONE -> Reminders.markDone(context, id)
                    ACTION_SNOOZE -> Reminders.snooze(context, id)
                    else -> AppDatabase.get(context).dao().reminderSync(id)
                        ?.takeIf { !it.done }
                        ?.let { Reminders.show(context, it) }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_DONE = "org.fossify.messages.reminders.DONE"
        const val ACTION_SNOOZE = "org.fossify.messages.reminders.SNOOZE"
    }
}
