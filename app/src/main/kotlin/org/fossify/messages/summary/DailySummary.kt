package org.fossify.messages.summary

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.messages.R
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The once-a-day summary notification: its settings, its alarm, and posting it. */
object DailySummary {
    private const val PREFS = "daily_summary"
    private const val KEY_ON = "on"
    private const val KEY_MINUTE = "minute"
    private const val OLD_CHANNEL_ID = "daily_summary"
    private const val CHANNEL_ID = "daily_summary_no_badge"
    private const val NOTIFICATION_ID = 7_301

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(context: Context) = prefs(context).getBoolean(KEY_ON, true)

    /** Minute of the day the notification is posted; 8 PM by default. */
    fun minute(context: Context) = prefs(context).getInt(KEY_MINUTE, 20 * 60)

    fun set(context: Context, on: Boolean, minute: Int) {
        prefs(context).edit { putBoolean(KEY_ON, on); putInt(KEY_MINUTE, minute) }
        schedule(context)
    }

    /** Morning summaries cover yesterday; afternoon and evening ones cover today. */
    fun coversYesterday(minute: Int) = minute < 12 * 60

    private fun alarmIntent(context: Context) = PendingIntent.getBroadcast(
        context, NOTIFICATION_ID, Intent(context, DailySummaryReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Sets the alarm for the next time the summary is due (or clears it when off). */
    fun schedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pi = alarmIntent(context)
        alarms.cancel(pi)
        if (!isOn(context) && !SummaryEmail.isReady(context)) return
        val m = minute(context)
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(m / 60, m % 60)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** Posts the summary notification. Blocking (reads messages). */
    fun post(context: Context) {
        val yesterday = coversYesterday(minute(context))
        val day = if (yesterday) LocalDate.now().minusDays(1) else LocalDate.now()
        val summary = Summaries.summarize(context, day)
        if (summary.received == 0 && summary.sent == 0 && summary.waiting.isEmpty()) return // nothing worth reporting
        if (SummaryEmail.isReady(context)) SummaryEmail.enqueue(context, day)
        if (!isOn(context)) return

        val nm = context.getSystemService(NotificationManager::class.java)
        // A summary isn't an unread text, so it mustn't add to the "unread" count on the app icon.
        // Badge settings can't change on an existing channel, so the old one is replaced.
        nm.deleteNotificationChannel(OLD_CHANNEL_ID)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Daily summary", NotificationManager.IMPORTANCE_DEFAULT).apply { setShowBadge(false) }
        )
        val open = PendingIntent.getActivity(
            context, NOTIFICATION_ID,
            Intent(context, SummaryActivity::class.java).putExtra(SummaryActivity.EXTRA_YESTERDAY, yesterday)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val details = summary.details().ifBlank { "Tap to see who texted and who you answered." }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_messenger)
            .setColor(context.getProperPrimaryColor())
            .setContentTitle(summary.headline(today = !yesterday))
            .setContentText(details)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details.replace(" · ", "\n")))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setNumber(0)
            .build()
        try {
            nm.notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // Notifications not allowed.
        }
    }
}

/** Fires at summary time: posts the notification and sets tomorrow's alarm. */
class DailySummaryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                DailySummary.post(context)
            } catch (e: Exception) {
                // Never let a summary crash the app; try again tomorrow.
            } finally {
                DailySummary.schedule(context)
                pending.finish()
            }
        }
    }
}
