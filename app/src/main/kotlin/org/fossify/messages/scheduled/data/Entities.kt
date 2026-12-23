package org.fossify.messages.scheduled.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** An Apps Script web app endpoint that returns the message to send. */
@Entity(tableName = "sources")
@Serializable
data class Source(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
    val url: String = "",
    val fn: String = "",
    val token: String = "",
    /** Extra query parameters, one `key=value` per line. */
    val extraParams: String = "",
    /** true = read [jsonField] from a JSON response, false = use the plain-text body. */
    val jsonMode: Boolean = true,
    val jsonField: String = "message",
    val lastStatus: String? = null,
    val lastOk: Boolean = true,
)

@Entity(tableName = "recipient_groups")
@Serializable
data class RecipientGroup(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
)

@Entity(
    tableName = "members",
    foreignKeys = [ForeignKey(
        entity = RecipientGroup::class,
        parentColumns = ["id"],
        childColumns = ["groupId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("groupId")],
)
@Serializable
data class Member(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupId: Long = 0,
    val name: String = "",
    val number: String = "",
)

/** A weekly schedule. Bit i of [daysMask] is set for each day it runs (0 = Sunday … 6 = Saturday). */
@Entity(tableName = "schedules")
@Serializable
data class Schedule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
    val sourceId: Long? = null,
    val groupId: Long? = null,
    val daysMask: Int = 1,
    val hour: Int = 8,
    val minute: Int = 0,
    val enabled: Boolean = true,
    val skipIfBlank: Boolean = true,
    val retryOffline: Boolean = true,
    /** true = one group MMS to the whole group, false = a separate text to each number. */
    val sendAsGroup: Boolean = false,
    /** Tag name put on every text this schedule sends (created if needed); blank for none. */
    val tag: String = "",
    val lastStatus: String? = null,
    val lastOk: Boolean = true,
)

/** Query result: a group plus how many numbers it holds. */
data class GroupWithCount(
    val id: Long,
    val name: String,
    val count: Int,
)

/** One line in the Activity log. [level] is "info", "ok" or "error". */
@Entity(tableName = "log")
data class LogEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long = System.currentTimeMillis(),
    val scheduleId: Long? = null,
    val scheduleName: String = "",
    val level: String = "info",
    val message: String = "",
)

/**
 * One number a schedule texted, so a reply from that number can be logged against it.
 * [number] holds only the last 10 digits, which is how incoming senders are matched.
 */
@Entity(tableName = "sent_to", indices = [Index("number")])
data class SentTo(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scheduleId: Long = 0,
    val number: String = "",
    val name: String = "",
    val at: Long = System.currentTimeMillis(),
)

/** One text a schedule sent, kept so sends can be searched. A group MMS is one row. */
@Entity(tableName = "sent_messages", indices = [Index("at")])
data class SentMessage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scheduleId: Long = 0,
    val scheduleName: String = "",
    val at: Long = System.currentTimeMillis(),
    /** Display names (or numbers when there's no name), comma-separated. */
    val recipients: String = "",
    /** Numbers as sent, comma-separated; used to open the conversation. */
    val numbers: String = "",
    val text: String = "",
    val isGroup: Boolean = false,
    val isTest: Boolean = false,
)

/**
 * A reminder to reply to a conversation ([threadId] set) or a standalone to-do ([threadId] null).
 * [title] is the conversation's name or the to-do itself.
 */
@Entity(tableName = "reminders", indices = [Index("at")])
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val threadId: Long? = null,
    val title: String = "",
    val note: String = "",
    val at: Long = 0,
    val done: Boolean = false,
)

/**
 * Replies automatically to incoming texts that match. [daysMask] uses the schedule bit order
 * (bit 0 = Sunday). [startMinute]/[endMinute] are minutes after midnight; -1 for both means all
 * day, and an end before the start means overnight (e.g. 22:00 to 07:00).
 */
@Entity(tableName = "auto_replies")
@Serializable
data class AutoReply(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
    val enabled: Boolean = true,
    /** One of AutoReplies.MATCH_* */
    val matchKind: String = "contains",
    val pattern: String = "",
    val daysMask: Int = 0b1111111,
    val startMinute: Int = -1,
    val endMinute: Int = -1,
    val reply: String = "",
    /** Reply to the same person under this rule at most once per this many minutes. */
    val cooldownMinutes: Int = 60,
    val contactsOnly: Boolean = false,
    /** Only reply while motion detection says you're in a moving vehicle. */
    val whileDriving: Boolean = false,
    /** Only reply when motion detection says you're NOT driving. */
    val notDriving: Boolean = false,
    /** Only reply when you're away from the Home spot set on the Auto-replies screen. */
    val awayFromHome: Boolean = false,
    /** Wait this long before replying (lets the location settle). */
    val delayMinutes: Int = 0,
    /** If not blank, only these people get the reply: one "number|name" per line. */
    val fromPeople: String = "",
    /** Rules are checked in this order; the first match replies. */
    val position: Int = 0,
)

/** When a rule last replied to a number, for the cooldown. [number] is the last 10 digits. */
@Entity(tableName = "auto_reply_sent", primaryKeys = ["ruleId", "number"])
data class AutoReplySent(
    val ruleId: Long,
    val number: String,
    val at: Long,
)

/** A label you can put on conversations and on single messages, then search by. */
@Entity(tableName = "tags", indices = [Index("name", unique = true)])
@Serializable
data class Tag(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
)

@Entity(
    tableName = "conversation_tags",
    primaryKeys = ["threadId", "tagId"],
    foreignKeys = [ForeignKey(entity = Tag::class, parentColumns = ["id"], childColumns = ["tagId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("tagId")],
)
data class ConversationTag(
    val threadId: Long,
    val tagId: Long,
)

/**
 * A tagged message. The text and date are copied when tagging so the Tags screen can list
 * them without reading every conversation; the message itself stays in the conversation.
 */
@Entity(
    tableName = "message_tags",
    primaryKeys = ["messageId", "isMms", "tagId"],
    foreignKeys = [ForeignKey(entity = Tag::class, parentColumns = ["id"], childColumns = ["tagId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("tagId")],
)
data class MessageTag(
    val messageId: Long,
    val isMms: Boolean,
    val tagId: Long,
    val threadId: Long,
    val body: String,
    /** Seconds since 1970, like Message.date. */
    val date: Int,
)

/** Query result: a tag plus how many conversations and messages carry it. */
data class TagWithCounts(
    val id: Long,
    val name: String,
    val conversations: Int,
    val messages: Int,
)

/** A folder that conversations can be moved into, by hand or by its rules. */
@Entity(tableName = "folders")
@Serializable
data class Folder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
    /** Tab order on the main screen. */
    val position: Int = 0,
    /** false = new texts in this folder arrive silently. */
    val notify: Boolean = true,
    /** true = new texts in this folder are marked read right away. */
    val markRead: Boolean = false,
    /** Texts older than this many days are deleted from this folder's conversations daily; 0 = keep forever. */
    val autoDeleteDays: Int = 0,
)

/** One condition that sends a matching incoming text's conversation to [folderId]. */
@Entity(
    tableName = "folder_rules",
    foreignKeys = [ForeignKey(
        entity = Folder::class,
        parentColumns = ["id"],
        childColumns = ["folderId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("folderId")],
)
@Serializable
data class FolderRule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val folderId: Long = 0,
    /** One of the FolderRules.KIND_* values. */
    val kind: String = "",
    /** The number, phrase or pattern for KIND_SENDER, KIND_CONTAINS and KIND_REGEX; unused otherwise. */
    val value: String = "",
    /** Rules from every folder are checked in this order; the first match gets the text. */
    val position: Int = 0,
)

/** Query result: a rule plus the name of the folder it files into. */
data class RuleWithFolder(
    val id: Long,
    val folderId: Long,
    val kind: String,
    val value: String,
    val position: Int,
    val folderName: String,
) {
    fun toRule() = FolderRule(id = id, folderId = folderId, kind = kind, value = value, position = position)
}

/** A reusable message. [body] may contain placeholders like {first_name} or {location}. */
@Entity(tableName = "templates")
@Serializable
data class MessageTemplate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
    val body: String = "",
)

/** A saved placeholder value, e.g. name "location", value "Ward building". */
@Entity(tableName = "template_values", indices = [Index("name", unique = true)])
@Serializable
data class TemplateValue(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
    val value: String = "",
)

/** Which folder a conversation is in. Conversations with no row are in the Inbox. */
@Entity(
    tableName = "thread_folders",
    foreignKeys = [ForeignKey(
        entity = Folder::class,
        parentColumns = ["id"],
        childColumns = ["folderId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("folderId")],
)
data class ThreadFolder(
    @PrimaryKey val threadId: Long = 0,
    val folderId: Long = 0,
)

/** A spot you named yourself, e.g. "the bishop's office"; {place} uses it when you're within [radiusM]. */
@Entity(tableName = "saved_places")
@Serializable
data class SavedPlace(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val radiusM: Double = 15.0,
)
