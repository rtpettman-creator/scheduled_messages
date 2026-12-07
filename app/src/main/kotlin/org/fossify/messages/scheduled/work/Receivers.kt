package org.fossify.messages.scheduled.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.messages.scheduled.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.fossify.messages.autoreply.Driving
import org.fossify.messages.reminders.Reminders
import org.fossify.messages.summary.DailySummary

/** Fires at send time: queues the send job and sets the next alarm. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(Schedules.EXTRA_ID, -1)
        if (id < 0) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val s = AppDatabase.get(context).dao().schedule(id)
                if (s != null && s.enabled) {
                    Schedules.enqueueSend(context, s, test = false)
                    Schedules.schedule(context, s) // next occurrence
                    val next = ActivityLog.nextRunLabel(s)
                    ActivityLog.add(context, s, ActivityLog.INFO,
                        "Alarm fired" + (next?.let { " · next send $it" } ?: ""))
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Alarms are cleared on reboot, app update, and clock or time zone changes; restore them. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reason = when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> "phone restarted"
            Intent.ACTION_MY_PACKAGE_REPLACED -> "app updated"
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> "clock or time zone changed"
            else -> "alarm permission changed"
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Schedules.rescheduleAll(context)
                Reminders.rescheduleAll(context)
                Driving.sync(context) // Play Services forgets the registration on reboot and update
                DailySummary.schedule(context)
                ActivityLog.add(context, null, ActivityLog.INFO, "Alarms restored ($reason)")
            } finally {
                pending.finish()
            }
        }
    }
}
