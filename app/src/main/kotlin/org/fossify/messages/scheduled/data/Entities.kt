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
