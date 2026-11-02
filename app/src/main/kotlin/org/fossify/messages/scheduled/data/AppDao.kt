package org.fossify.messages.scheduled.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class AppDao {

    // Schedules
    @Query("SELECT * FROM schedules ORDER BY name COLLATE NOCASE")
    abstract fun schedules(): Flow<List<Schedule>>

    @Query("SELECT * FROM schedules WHERE id = :id")
    abstract suspend fun schedule(id: Long): Schedule?

    @Query("SELECT * FROM schedules WHERE id = :id")
    abstract fun scheduleFlow(id: Long): Flow<Schedule?>

    @Query("SELECT * FROM schedules WHERE enabled = 1")
    abstract suspend fun enabledSchedules(): List<Schedule>

    /** Returns the new row id on insert, or -1 on update. */
    @Upsert
    abstract suspend fun upsertSchedule(schedule: Schedule): Long

    @Query("DELETE FROM schedules WHERE id = :id")
    abstract suspend fun deleteSchedule(id: Long)

    @Query("UPDATE schedules SET lastStatus = :status, lastOk = :ok WHERE id = :id")
    abstract suspend fun setScheduleStatus(id: Long, status: String, ok: Boolean)

    // Sources
    @Query("SELECT * FROM sources ORDER BY name COLLATE NOCASE")
    abstract fun sources(): Flow<List<Source>>

    @Query("SELECT * FROM sources WHERE id = :id")
    abstract suspend fun source(id: Long): Source?

    @Upsert
    abstract suspend fun upsertSource(source: Source): Long

    @Query("DELETE FROM sources WHERE id = :id")
    abstract suspend fun deleteSource(id: Long)

    @Query("UPDATE sources SET lastStatus = :status, lastOk = :ok WHERE id = :id")
    abstract suspend fun setSourceStatus(id: Long, status: String, ok: Boolean)

    // Groups and members
    @Query(
        "SELECT g.id AS id, g.name AS name, COUNT(m.id) AS count FROM recipient_groups g " +
            "LEFT JOIN members m ON m.groupId = g.id GROUP BY g.id ORDER BY g.name COLLATE NOCASE"
    )
    abstract fun groups(): Flow<List<GroupWithCount>>

    @Query("SELECT * FROM recipient_groups WHERE id = :id")
    abstract suspend fun group(id: Long): RecipientGroup?

    @Upsert
    abstract suspend fun upsertGroup(group: RecipientGroup): Long

    @Query("DELETE FROM recipient_groups WHERE id = :id")
    abstract suspend fun deleteGroup(id: Long)

    @Query("SELECT * FROM members WHERE groupId = :groupId ORDER BY id")
    abstract suspend fun members(groupId: Long): List<Member>

    @Query("DELETE FROM members WHERE groupId = :groupId")
    abstract suspend fun clearMembers(groupId: Long)

    @Insert
    abstract suspend fun insertMembers(members: List<Member>)

    // Activity log
    @Insert
    abstract suspend fun insertLog(entry: LogEntry)

    @Query("SELECT * FROM log ORDER BY at DESC, id DESC LIMIT 1000")
    abstract fun logs(): Flow<List<LogEntry>>

    @Query("DELETE FROM log WHERE id NOT IN (SELECT id FROM log ORDER BY at DESC, id DESC LIMIT 1000)")
    abstract suspend fun pruneLog()

    @Query("DELETE FROM log")
    abstract suspend fun clearLog()

    /** Saves a group and replaces its member list. Returns the group id. */
    @Transaction
    open suspend fun saveGroup(group: RecipientGroup, members: List<Member>): Long {
        val newId = upsertGroup(group)
        val id = if (group.id == 0L) newId else group.id
        clearMembers(id)
        insertMembers(members.map { it.copy(id = 0, groupId = id) })
        return id
    }
}
