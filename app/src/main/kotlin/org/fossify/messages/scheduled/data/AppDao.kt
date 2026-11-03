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

    // Sent history
    @Insert
    abstract fun insertSent(rows: List<SentMessage>)

    /** Newest first. A blank [q] returns everything; otherwise matches text, names, numbers or schedule. */
    @Query(
        "SELECT * FROM sent_messages WHERE :q = '' " +
            "OR text LIKE '%' || :q || '%' OR recipients LIKE '%' || :q || '%' " +
            "OR numbers LIKE '%' || :q || '%' OR scheduleName LIKE '%' || :q || '%' " +
            "ORDER BY at DESC LIMIT 500"
    )
    abstract fun searchSent(q: String): Flow<List<SentMessage>>

    // Templates
    @Query("SELECT * FROM templates ORDER BY name COLLATE NOCASE")
    abstract fun templatesFlow(): Flow<List<MessageTemplate>>

    @Query("SELECT * FROM templates ORDER BY name COLLATE NOCASE")
    abstract fun templatesSync(): List<MessageTemplate>

    @Upsert
    abstract fun upsertTemplate(template: MessageTemplate): Long

    @Query("DELETE FROM templates WHERE id = :id")
    abstract fun deleteTemplate(id: Long)

    @Query("SELECT * FROM template_values ORDER BY name COLLATE NOCASE")
    abstract fun templateValuesFlow(): Flow<List<TemplateValue>>

    @Query("SELECT * FROM template_values ORDER BY name COLLATE NOCASE")
    abstract fun templateValuesSync(): List<TemplateValue>

    @Upsert
    abstract fun upsertTemplateValue(value: TemplateValue): Long

    @Query("DELETE FROM template_values WHERE id = :id")
    abstract fun deleteTemplateValue(id: Long)

    // Backup & restore: blocking, whole-table reads and writes
    @Query("SELECT * FROM sources") abstract fun allSources(): List<Source>
    @Query("SELECT * FROM recipient_groups") abstract fun allGroups(): List<RecipientGroup>
    @Query("SELECT * FROM members") abstract fun allMembers(): List<Member>
    @Query("SELECT * FROM schedules") abstract fun allSchedules(): List<Schedule>
    @Query("SELECT * FROM folder_rules") abstract fun allRules(): List<FolderRule>

    @Query("DELETE FROM schedules") abstract fun clearSchedules()
    @Query("DELETE FROM sources") abstract fun clearSources()
    @Query("DELETE FROM recipient_groups") abstract fun clearGroups() // members cascade
    @Query("DELETE FROM folders") abstract fun clearFolders() // rules and thread folders cascade
    @Query("DELETE FROM templates") abstract fun clearTemplates()
    @Query("DELETE FROM template_values") abstract fun clearTemplateValues()

    @Insert abstract fun insertSources(rows: List<Source>)
    @Insert abstract fun insertGroups(rows: List<RecipientGroup>)
    @Insert abstract fun insertMembersSync(rows: List<Member>)
    @Insert abstract fun insertSchedules(rows: List<Schedule>)
    @Insert abstract fun insertFolders(rows: List<Folder>)
    @Insert abstract fun insertRules(rows: List<FolderRule>)
    @Insert abstract fun insertThreadFolders(rows: List<ThreadFolder>)
    @Insert abstract fun insertTemplates(rows: List<MessageTemplate>)
    @Insert abstract fun insertTemplateValues(rows: List<TemplateValue>)

    /**
     * Replaces the whole configuration in one transaction, keeping the backup's ids so
     * schedules still point at their sources and groups, and rules at their folders.
     */
    @Transaction
    open fun replaceConfig(c: ConfigBackup, threadFolders: List<ThreadFolder>) {
        clearSchedules()
        clearSources()
        clearGroups()
        clearFolders()
        clearTemplates()
        clearTemplateValues()
        insertSources(c.sources)
        insertGroups(c.groups)
        insertMembersSync(c.members)
        insertSchedules(c.schedules)
        insertFolders(c.folders)
        insertRules(c.rules)
        insertThreadFolders(threadFolders)
        insertTemplates(c.templates)
        insertTemplateValues(c.templateValues)
    }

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
