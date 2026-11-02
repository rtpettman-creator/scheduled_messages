package org.fossify.messages.scheduled.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** An Apps Script web app endpoint that returns the message to send. */
@Entity(tableName = "sources")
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
data class Member(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupId: Long = 0,
    val name: String = "",
    val number: String = "",
)

/** A weekly schedule. Bit i of [daysMask] is set for each day it runs (0 = Sunday … 6 = Saturday). */
@Entity(tableName = "schedules")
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

/** A folder that conversations can be moved into, by hand or by its rules. */
@Entity(tableName = "folders")
data class Folder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
    /** Tab order on the main screen. */
    val position: Int = 0,
    /** false = new texts in this folder arrive silently. */
    val notify: Boolean = true,
    /** true = new texts in this folder are marked read right away. */
    val markRead: Boolean = false,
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
