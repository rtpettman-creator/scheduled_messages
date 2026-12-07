package org.fossify.messages.autoreply

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.LogEntry
import org.fossify.messages.scheduled.work.ActivityLog

/**
 * Knows whether you're driving, using Google Play Services' activity transitions: entering
 * IN_VEHICLE starts driving; leaving it, or starting to walk, ends it. Detection is only
 * registered while some enabled auto-reply needs it.
 */
object Driving {
    private const val PREFS = "driving"
    private const val KEY_SINCE = "since"
    private const val KEY_TEST_UNTIL = "test_until"

    /** If the "stopped" signal never arrives, stop counting as driving after this long. */
    private const val MAX_DRIVE_MS = 4 * 60 * 60 * 1000L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    /** When the current drive started (detected or test), or null when not driving. */
    fun drivingSince(context: Context): Long? {
        val p = prefs(context)
        val now = System.currentTimeMillis()
        val testUntil = p.getLong(KEY_TEST_UNTIL, 0)
        if (testUntil > now) return testUntil - TEST_MS
        val since = p.getLong(KEY_SINCE, 0)
        return since.takeIf { it > 0 && now - it < MAX_DRIVE_MS }
    }

    fun isDriving(context: Context): Boolean = drivingSince(context) != null

    const val TEST_MS = 10 * 60 * 1000L

    /** Counts as driving for the next 10 minutes, to try a "while driving" reply. */
    fun startTest(context: Context) = prefs(context).edit { putLong(KEY_TEST_UNTIL, System.currentTimeMillis() + TEST_MS) }

    fun stopTest(context: Context) = prefs(context).edit { remove(KEY_TEST_UNTIL) }

    fun isTesting(context: Context): Boolean = prefs(context).getLong(KEY_TEST_UNTIL, 0) > System.currentTimeMillis()

    internal fun setDriving(context: Context, driving: Boolean) {
        val wasDriving = prefs(context).getLong(KEY_SINCE, 0) > 0
        if (driving == wasDriving) return
        prefs(context).edit { if (driving) putLong(KEY_SINCE, System.currentTimeMillis()) else remove(KEY_SINCE) }
        AppDatabase.get(context).dao().insertLogSync(
            LogEntry(
                scheduleName = "Driving",
                level = ActivityLog.INFO,
                message = if (driving) "Driving detected · \"while driving\" auto-replies are on" else "Stopped driving",
            )
        )
    }

    private fun pendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, DrivingReceiver::class.java),
            // Play Services fills in the result, so this one must be mutable.
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )

    /**
     * Turns detection on when an enabled rule needs it and the permission is granted, off
     * otherwise. Blocking (reads the rules); call off the main thread. Safe to call often:
     * the registration is lost on reboot and app update, so this runs then too.
     */
    @SuppressLint("MissingPermission") // checked by hasPermission()
    fun sync(context: Context) {
        val needed = try {
            AppDatabase.get(context).dao().enabledAutoReplies().any { it.whileDriving || it.notDriving }
        } catch (e: Exception) {
            false
        }
        val client = ActivityRecognition.getClient(context)
        try {
            if (needed && hasPermission(context)) {
                val transitions = listOf(
                    transition(DetectedActivity.IN_VEHICLE, ActivityTransition.ACTIVITY_TRANSITION_ENTER),
                    transition(DetectedActivity.IN_VEHICLE, ActivityTransition.ACTIVITY_TRANSITION_EXIT),
                    transition(DetectedActivity.WALKING, ActivityTransition.ACTIVITY_TRANSITION_ENTER),
                    transition(DetectedActivity.ON_FOOT, ActivityTransition.ACTIVITY_TRANSITION_ENTER),
                )
                client.requestActivityTransitionUpdates(ActivityTransitionRequest(transitions), pendingIntent(context))
            } else {
                client.removeActivityTransitionUpdates(pendingIntent(context))
                prefs(context).edit { remove(KEY_SINCE) }
            }
        } catch (e: Exception) {
            // No Play Services or no permission: "while driving" rules just never fire.
        }
    }

    fun syncAsync(context: Context) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch { sync(app) }
    }

    private fun transition(activity: Int, type: Int) =
        ActivityTransition.Builder().setActivityType(activity).setActivityTransition(type).build()
}

/** Receives Play Services' "started / stopped driving" transitions. */
class DrivingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!ActivityTransitionResult.hasResult(intent)) return
        val last = ActivityTransitionResult.extractResult(intent)?.transitionEvents?.lastOrNull() ?: return
        val driving = last.activityType == DetectedActivity.IN_VEHICLE &&
            last.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Driving.setDriving(context, driving)
            } finally {
                pending.finish()
            }
        }
    }
}
