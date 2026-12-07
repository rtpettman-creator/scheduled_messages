package org.fossify.messages.autoreply

import android.content.Context
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.helpers.ContactLookupResult
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.messages.folders.FolderRules
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.AutoReply
import org.fossify.messages.scheduled.data.AutoReplySent
import org.fossify.messages.scheduled.data.LogEntry
import org.fossify.messages.scheduled.work.ActivityLog
import org.fossify.messages.scheduled.work.ReplyTracker
import org.fossify.messages.scheduled.work.SmsSender
import org.fossify.messages.templates.TemplateFiller
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Automatic replies to incoming texts. Blocking; runs on the receivers' background thread. */
object AutoReplies {
    const val MATCH_ANY = "any"
    const val MATCH_CONTAINS = "contains"
    const val MATCH_REGEX = "regex"

    fun describeMatch(r: AutoReply): String = when (r.matchKind) {
        MATCH_ANY -> "Any text"
        MATCH_REGEX -> "Matches /${r.pattern}/"
        else -> "Contains \"${r.pattern}\""
    }

    private val dayNames = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

    fun describeWhen(r: AutoReply): String {
        val days = when (r.daysMask and 0b1111111) {
            0b1111111 -> "Every day"
            0b0111110 -> "Weekdays"
            0b1000001 -> "Weekends"
            else -> dayNames.indices.filter { r.daysMask and (1 shl it) != 0 }.joinToString(", ") { dayNames[it] }
        }
        val hours = if (r.startMinute < 0) "$days · all day" else "$days · ${clock(r.startMinute)}–${clock(r.endMinute)}"
        val extras = listOfNotNull(
            "While driving".takeIf { r.whileDriving },
            "Not driving".takeIf { r.notDriving },
            "Away from home".takeIf { r.awayFromHome },
            people(r).takeIf { it.isNotEmpty() }?.let { p -> if (p.size == 1) "Only ${p[0].second.ifBlank { p[0].first }}" else "${p.size} people" },
            "after ${r.delayMinutes} min".takeIf { r.delayMinutes > 0 },
        )
        return (extras + hours).joinToString(" · ")
    }

    fun clock(minute: Int): String {
        val h = minute / 60
        return "${(h + 11) % 12 + 1}:${"%02d".format(minute % 60)} ${if (h < 12) "AM" else "PM"}"
    }

    /** Whether [now] falls in the rule's days and hours, including overnight windows. */
    fun isActive(r: AutoReply, now: LocalDateTime = LocalDateTime.now()): Boolean {
        fun on(day: Int) = r.daysMask and (1 shl day) != 0
        val today = now.dayOfWeek.value % 7 // Sunday = 0
        val yesterday = (today + 6) % 7
        val minute = now.hour * 60 + now.minute
        return when {
            r.startMinute < 0 || r.endMinute < 0 -> on(today)
            r.startMinute <= r.endMinute -> on(today) && minute >= r.startMinute && minute < r.endMinute
            // Overnight, e.g. 10 PM–7 AM: the early-morning part belongs to the night it started.
            else -> (on(today) && minute >= r.startMinute) || (on(yesterday) && minute < r.endMinute)
        }
    }

    fun matches(r: AutoReply, body: String): Boolean = when (r.matchKind) {
        MATCH_ANY -> true
        MATCH_REGEX -> r.pattern.isNotBlank() && FolderRules.compile(r.pattern)?.containsMatchIn(body) == true
        else -> r.pattern.isNotBlank() && body.contains(r.pattern.trim(), ignoreCase = true)
    }

    /**
     * Sends the first matching rule's reply to a one-to-one text. Group texts, short codes and
     * business senders never get an automatic reply, and each person gets at most one reply per
     * rule per cooldown, so two auto-replying phones can't loop.
     */
    fun onIncoming(context: Context, address: String, senderName: String, body: String, isGroup: Boolean) {
        if (isGroup || FolderRules.isShortCode(address)) return
        val number = ReplyTracker.key(address)
        if (number.length < 7) return
        try {
            val dao = AppDatabase.get(context).dao()
            val now = System.currentTimeMillis()
            var isContact: Boolean? = null
            val driving = Driving.isDriving(context)
            val rule = dao.enabledAutoReplies().firstOrNull { r ->
                r.reply.isNotBlank() && isActive(r) && drivingOk(r, driving) && isFromPerson(r, number) &&
                    matches(r, body) &&
                    (!r.contactsOnly || (isContact ?: isKnownContact(context, address).also { isContact = it }))
            } ?: return

            val last = dao.lastAutoReply(rule.id, number)
            if (last != null && now - last < rule.cooldownMinutes * 60_000L) return

            val name = senderName.takeIf { it.any(Char::isLetter) }.orEmpty()
            if (needsWorker(rule)) {
                LocationReplyWorker.enqueue(context, rule, address, name)
            } else {
                send(context, rule, address, name, emptyMap())
            }
        } catch (e: Exception) {
            // An auto-reply must never get in the way of receiving the text.
        }
    }

    const val PLACE = "place"

    fun mentionsPlace(r: AutoReply): Boolean = PLACE in TemplateFiller.placeholders(r.reply)

    /** Rules that wait, or need to know where you are, reply from a background job. */
    fun needsWorker(r: AutoReply): Boolean = r.delayMinutes > 0 || r.awayFromHome || mentionsPlace(r)

    fun drivingOk(r: AutoReply, driving: Boolean): Boolean = (!r.whileDriving || driving) && (!r.notDriving || !driving)

    /** The people a rule is limited to, as (number, name); empty means everyone. */
    fun people(r: AutoReply): List<Pair<String, String>> =
        r.fromPeople.lines().filter { it.isNotBlank() }.map { it.substringBefore('|') to it.substringAfter('|', "") }

    fun isFromPerson(r: AutoReply, numberKey: String): Boolean {
        val people = people(r)
        return people.isEmpty() || people.any { ReplyTracker.key(it.first) == numberKey }
    }

    /** Fills in the reply, sends it, starts the cooldown and logs it. Blocking. */
    fun send(context: Context, rule: AutoReply, address: String, name: String, values: Map<String, String>) {
        val dao = AppDatabase.get(context).dao()
        val text = TemplateFiller.fill(rule.reply, listOf(name), values)
        dao.setAutoReplySent(AutoReplySent(rule.id, ReplyTracker.key(address), System.currentTimeMillis()))
        SmsSender.send(context, address, text)
        log(context, rule, ActivityLog.OK, "Replied to ${name.ifBlank { address }} at " +
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("h:mm a")) + ":\n$text")
    }

    fun log(context: Context, rule: AutoReply, level: String, message: String) {
        AppDatabase.get(context).dao().insertLogSync(
            LogEntry(scheduleName = "Auto-reply: ${rule.name.ifBlank { describeMatch(rule) }}", level = level, message = message)
        )
    }

    private fun isKnownContact(context: Context, address: String): Boolean =
        try {
            val cursor = context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
            SimpleContactsHelper(context).existsSync(address, cursor) != ContactLookupResult.NotFound
        } catch (e: Exception) {
            false // when unsure, don't auto-reply to a "contacts only" rule
        }
}
