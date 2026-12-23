package org.fossify.messages.quickfilters

import android.content.Context
import android.provider.Telephony
import androidx.core.net.toUri
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.fossify.messages.extensions.getThreadPhoneNumbers
import org.fossify.messages.extensions.getThreadRecipientIds
import org.fossify.messages.models.Conversation
import org.fossify.messages.scheduled.work.ReplyTracker

/** A person in a quick filter. */
@Serializable
data class FilterPerson(val number: String, val name: String = "")

/**
 * A named set of people and keywords. Picking its chip under its tab shows only the conversations there
 * with one of its people, or with a text (or a name) containing one of its keywords.
 */
@Serializable
data class QuickFilter(
    val id: Long,
    val name: String,
    val people: List<FilterPerson> = emptyList(),
    /** The tab this chip shows under: a folder id, or null for Inbox. */
    val folderId: Long? = null,
    /** Words or phrases, matched anywhere in a text, ignoring case. */
    val keywords: List<String> = emptyList(),
)

/** Quick filters live in preferences: they're a view setting, not message data. */
object QuickFilters {
    private const val PREFS = "quick_filters"
    private const val KEY = "filters"
    private val json = Json { ignoreUnknownKeys = true }

    fun load(context: Context): List<QuickFilter> = try {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        if (raw == null) emptyList() else json.decodeFromString<List<QuickFilter>>(raw)
    } catch (_: Exception) {
        emptyList()
    }

    fun save(context: Context, filters: List<QuickFilter>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, json.encodeToString(filters)).apply()
    }

    fun keys(filter: QuickFilter): Set<String> =
        filter.people.map { ReplyTracker.key(it.number) }.filter { it.isNotEmpty() }.toSet()

    /** "microsoft, chase" → ["microsoft", "chase"]. */
    fun parseKeywords(text: String): List<String> =
        text.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

    /** Group members by thread, cached because looking them up costs a query per member. */
    private val groupMembers = HashMap<Long, Set<String>>()

    /**
     * The threads that [filter] picks out of [conversations]: anyone in its people (a group text counts
     * when any member is), or a keyword in any of the thread's texts or in its name. Blocking; call off
     * the main thread.
     */
    fun matchingThreads(context: Context, filter: QuickFilter, conversations: List<Conversation>): Set<Long> {
        val wanted = keys(filter)
        val keywords = filter.keywords.map { it.lowercase() }
        val inTexts = if (keywords.isEmpty()) emptySet() else threadsWithText(context, keywords)
        return conversations.filter { c ->
            c.threadId in inTexts ||
                keywords.any { c.title.lowercase().contains(it) } ||
                (wanted.isNotEmpty() && hasPerson(context, c, wanted))
        }.map { it.threadId }.toSet()
    }

    private fun hasPerson(context: Context, c: Conversation, wanted: Set<String>): Boolean {
        if (!c.isGroupConversation) return ReplyTracker.key(c.phoneNumber) in wanted
        val members = synchronized(groupMembers) { groupMembers[c.threadId] } ?: try {
            context.getThreadPhoneNumbers(context.getThreadRecipientIds(c.threadId))
                .map(ReplyTracker::key).toSet()
                .also { synchronized(groupMembers) { groupMembers[c.threadId] = it } }
        } catch (_: Exception) {
            emptySet()
        }
        return members.any { it in wanted }
    }

    /** Threads with an SMS, or an MMS text part, containing any of [keywords] (case ignored). */
    private fun threadsWithText(context: Context, keywords: List<String>): Set<Long> {
        val threads = HashSet<Long>()
        val like = keywords.joinToString(" OR ") { "%s LIKE ? ESCAPE '\\'" }
        val args = keywords.map { "%" + it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%" }.toTypedArray()
        val resolver = context.contentResolver

        try {
            resolver.query(
                Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms.THREAD_ID),
                like.format(*Array(keywords.size) { Telephony.Sms.BODY }), args, null,
            )?.use { c -> while (c.moveToNext()) threads.add(c.getLong(0)) }
        } catch (_: Exception) {
        }

        try {
            val mmsIds = HashSet<Long>()
            resolver.query(
                "content://mms/part".toUri(), arrayOf("mid"),
                "ct = 'text/plain' AND (" + like.format(*Array(keywords.size) { "text" }) + ")", args, null,
            )?.use { c -> while (c.moveToNext()) mmsIds.add(c.getLong(0)) }
            if (mmsIds.isNotEmpty()) {
                resolver.query(
                    Telephony.Mms.CONTENT_URI, arrayOf(Telephony.Mms._ID, Telephony.Mms.THREAD_ID),
                    "${Telephony.Mms._ID} IN (${mmsIds.joinToString(",")})", null, null,
                )?.use { c -> while (c.moveToNext()) threads.add(c.getLong(1)) }
            }
        } catch (_: Exception) {
        }
        return threads
    }
}
