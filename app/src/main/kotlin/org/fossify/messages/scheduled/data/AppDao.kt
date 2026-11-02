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

    // Reply tracking. Blocking calls: these run from SMS receivers on a background thread.
    @Insert
    abstract fun insertSentTo(rows: List<SentTo>)

    @Query("SELECT * FROM sent_to WHERE number = :number AND at >= :since ORDER BY at DESC LIMIT 1")
    abstract fun latestSentTo(number: String, since: Long): SentTo?

    @Query("DELETE FROM sent_to WHERE at < :before")
    abstract fun pruneSentTo(before: Long)

    @Query("SELECT * FROM schedules WHERE id = :id")
    abstract fun scheduleSync(id: Long): Schedule?

    @Insert
    abstract fun insertLogSync(entry: LogEntry)

    // Folders
    @Query("SELECT * FROM folders ORDER BY position, id")
    abstract fun foldersFlow(): Flow<List<Folder>>

    @Query("SELECT * FROM folders ORDER BY position, id")
    abstract fun foldersSync(): List<Folder>

    @Query("SELECT * FROM folders WHERE id = :id")
    abstract fun folderSync(id: Long): Folder?

    @Upsert
    abstract fun upsertFolder(folder: Folder): Long

    @Query("DELETE FROM folders WHERE id = :id")
    abstract fun deleteFolder(id: Long)

    /** All rules in priority order: the first one that matches gets the text. */
    @Query("SELECT * FROM folder_rules ORDER BY position, id")
    abstract fun rulesSync(): List<FolderRule>

    @Query(
        "SELECT r.id, r.folderId, r.kind, r.value, r.position, f.name AS folderName " +
            "FROM folder_rules r JOIN folders f ON f.id = r.folderId ORDER BY r.position, r.id"
    )
    abstract fun rulesWithFolderFlow(): Flow<List<RuleWithFolder>>

    @Query("SELECT COALESCE(MAX(position), 0) FROM folder_rules")
    abstract fun maxRulePosition(): Int

    @Query("UPDATE folder_rules SET position = :position WHERE id = :id")
    abstract fun setRulePosition(id: Long, position: Int)

    @Query("SELECT * FROM folder_rules WHERE folderId = :folderId ORDER BY id")
    abstract fun rulesFlow(folderId: Long): Flow<List<FolderRule>>

    @Insert
    abstract fun insertRule(rule: FolderRule): Long

    @Query("DELETE FROM folder_rules WHERE id = :id")
    abstract fun deleteRule(id: Long)

    @Query("SELECT * FROM thread_folders")
    abstract fun threadFoldersSync(): List<ThreadFolder>

    @Query("SELECT folderId FROM thread_folders WHERE threadId = :threadId")
    abstract fun folderOfThread(threadId: Long): Long?

    @Upsert
    abstract fun setThreadFolder(row: ThreadFolder)

    @Query("DELETE FROM thread_folders WHERE threadId = :threadId")
    abstract fun clearThreadFolder(threadId: Long)

    @Query("SELECT COUNT(*) FROM thread_folders WHERE folderId = :folderId")
    abstract fun threadCount(folderId: Long): Int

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
