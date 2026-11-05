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
        return if (r.startMinute < 0) "$days · all day" else "$days · ${clock(r.startMinute)}–${clock(r.endMinute)}"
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
            val rule = dao.enabledAutoReplies().firstOrNull { r ->
                r.reply.isNotBlank() && isActive(r) && matches(r, body) &&
                    (!r.contactsOnly || (isContact ?: isKnownContact(context, address).also { isContact = it }))
            } ?: return

            val last = dao.lastAutoReply(rule.id, number)
            if (last != null && now - last < rule.cooldownMinutes * 60_000L) return

            val name = senderName.takeIf { it.any(Char::isLetter) }.orEmpty()
            val text = TemplateFiller.fill(rule.reply, listOf(name), emptyMap())
            dao.setAutoReplySent(AutoReplySent(rule.id, number, now))
            SmsSender.send(context, address, text)
            dao.insertLogSync(
                LogEntry(
                    scheduleName = "Auto-reply: ${rule.name.ifBlank { describeMatch(rule) }}",
                    level = ActivityLog.OK,
                    message = "Replied to ${name.ifBlank { address }} at " +
                        LocalDateTime.now().format(DateTimeFormatter.ofPattern("h:mm a")) + ":\n$text",
                )
            )
        } catch (e: Exception) {
            // An auto-reply must never get in the way of receiving the text.
        }
    }

    private fun isKnownContact(context: Context, address: String): Boolean =
        try {
            val cursor = context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
            SimpleContactsHelper(context).existsSync(address, cursor) != ContactLookupResult.NotFound
        } catch (e: Exception) {
            false // when unsure, don't auto-reply to a "contacts only" rule
        }
}
