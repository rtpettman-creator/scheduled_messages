package org.fossify.messages.backup

import android.content.Context
import kotlinx.serialization.json.Json
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.ConfigBackup
import org.fossify.messages.scheduled.data.FolderConversation
import org.fossify.messages.scheduled.data.ThreadFolder
import org.fossify.messages.scheduled.work.ReplyTracker
import org.fossify.messages.scheduled.work.Schedules

/** Turns the app's setup into a JSON file and back. Blocking; call off the main thread. */
object ConfigTransfer {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true // newer backups still import into older builds
    }

    data class Summary(
        val sources: Int,
        val groups: Int,
        val schedules: Int,
        val folders: Int,
        val rules: Int,
        val filed: Int,
        val templates: Int,
        val values: Int,
    ) {
        override fun toString() = listOf(
            "$schedules schedule(s)", "$sources source(s)", "$groups group(s)", "$folders folder(s)",
            "$rules rule(s)", "$filed filed conversation(s)", "$templates template(s)", "$values saved value(s)",
        ).joinToString(", ")
    }

    fun export(context: Context): Pair<String, Summary> {
        val dao = AppDatabase.get(context).dao()
        val conversations = allConversations(context)
        val filed = dao.threadFoldersSync().mapNotNull { tf ->
            val c = conversations[tf.threadId] ?: return@mapNotNull null
            if (c.isGroupConversation || c.phoneNumber.isBlank()) null else FolderConversation(tf.folderId, c.phoneNumber)
        }
        val backup = ConfigBackup(
            exportedAt = System.currentTimeMillis(),
            sources = dao.allSources(),
            groups = dao.allGroups(),
            members = dao.allMembers(),
            schedules = dao.allSchedules(),
            folders = dao.foldersSync(),
            rules = dao.allRules(),
            folderConversations = filed,
            templates = dao.templatesSync(),
            templateValues = dao.templateValuesSync(),
        )
        return json.encodeToString(ConfigBackup.serializer(), backup) to summarize(backup, filed.size)
    }

    /** Reads a backup without changing anything, so the user can confirm what it holds. */
    fun parse(text: String): ConfigBackup {
        val backup = try {
            json.decodeFromString(ConfigBackup.serializer(), text)
        } catch (e: Exception) {
            throw IllegalArgumentException("That file isn't a Scheduled Messages backup.", e)
        }
        require(backup.format == ConfigBackup.FORMAT) { "That file isn't a Scheduled Messages backup." }
        return backup
    }

    /** Replaces the current setup with [backup] and re-arms the schedule alarms. */
    suspend fun import(context: Context, backup: ConfigBackup): Summary {
        val dao = AppDatabase.get(context).dao()

        // Stop the old schedules first so none fire with stale settings.
        dao.allSchedules().forEach {
            Schedules.cancel(context, it.id)
            Schedules.cancelWork(context, it.id)
        }

        // Match filed conversations to this phone's conversations by number.
        val byNumber = allConversations(context).values
            .filter { !it.isGroupConversation }
            .associateBy { ReplyTracker.key(it.phoneNumber) }
        val folderIds = backup.folders.map { it.id }.toSet()
        val threadFolders = backup.folderConversations
            .filter { it.folderId in folderIds }
            .mapNotNull { fc -> byNumber[ReplyTracker.key(fc.phoneNumber)]?.let { ThreadFolder(it.threadId, fc.folderId) } }
            .distinctBy { it.threadId }

        // Drop rows that point at something the backup doesn't contain, rather than failing.
        val groupIds = backup.groups.map { it.id }.toSet()
        val clean = backup.copy(
            members = backup.members.filter { it.groupId in groupIds },
            rules = backup.rules.filter { it.folderId in folderIds },
        )
        try {
            dao.replaceConfig(clean, threadFolders)
        } finally {
            // On failure the transaction rolled back, so this re-arms the old schedules.
            Schedules.rescheduleAll(context)
        }
        refreshConversations()
        return summarize(clean, threadFolders.size)
    }

    fun summarize(b: ConfigBackup, filed: Int = b.folderConversations.size) = Summary(
        sources = b.sources.size,
        groups = b.groups.size,
        schedules = b.schedules.size,
        folders = b.folders.size,
        rules = b.rules.size,
        filed = filed,
        templates = b.templates.size,
        values = b.templateValues.size,
    )

    private fun allConversations(context: Context) =
        (context.conversationsDB.getNonArchived() + context.conversationsDB.getAllArchived()).associateBy { it.threadId }
}
