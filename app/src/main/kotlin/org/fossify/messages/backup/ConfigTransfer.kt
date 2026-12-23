package org.fossify.messages.backup

import android.content.Context
import android.provider.Telephony
import android.util.Base64
import kotlinx.serialization.json.Json
import org.fossify.messages.autoreply.Driving
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.helpers.GroupAvatars
import org.fossify.messages.helpers.PINNED_CONVERSATIONS
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.models.Conversation
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.BackupExtras
import org.fossify.messages.scheduled.data.ConfigBackup
import org.fossify.messages.scheduled.data.ConversationRef
import org.fossify.messages.scheduled.data.ConversationTag
import org.fossify.messages.scheduled.data.CustomTitle
import org.fossify.messages.scheduled.data.FolderConversation
import org.fossify.messages.scheduled.data.GroupPicture
import org.fossify.messages.scheduled.data.MessageTag
import org.fossify.messages.scheduled.data.PrefEntry
import org.fossify.messages.scheduled.data.TaggedConversation
import org.fossify.messages.scheduled.data.TaggedMessage
import org.fossify.messages.scheduled.data.ThreadFolder
import org.fossify.messages.scheduled.work.ReplyTracker
import org.fossify.messages.scheduled.work.Schedules
import org.fossify.messages.summary.DailySummary

/** Turns the app's setup into a JSON file and back. Blocking; call off the main thread. */
object ConfigTransfer {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true // newer backups still import into older builds
    }

    /** The app's own settings file (Fossify's), then the feature settings files. */
    private const val APP_PREFS = "Prefs"
    private val PREF_FILES = listOf(APP_PREFS, "whereabouts", "daily_summary", "summary_email", "quick_filters")

    /**
     * App settings that belong to this install or this phone rather than to you: storage paths, run counts,
     * one-time prompts, the launcher icon (its colour is tied to enabled components), and app lock.
     * Pinned conversations are saved separately because they're stored by conversation id.
     */
    private fun skipAppPref(key: String): Boolean =
        key == PINNED_CONVERSATIONS || key == "app_id" || key == "internal_storage_path" ||
            key == "app_run_count" || key == "app_sideloading_status" || key == "soft_keyboard_height" ||
            key == "is_archive_available" || key == "app_icon_color" ||
            listOf("sd_card_path", "otg", "tree_uri", "was_", "last_", "support_prompt").any { key.startsWith(it) } ||
            listOf("password", "protection").any { key.contains(it) }

    data class Summary(
        val sources: Int,
        val groups: Int,
        val schedules: Int,
        val folders: Int,
        val rules: Int,
        val filed: Int,
        val templates: Int,
        val values: Int,
        val autoReplies: Int = 0,
        val places: Int = 0,
        val tags: Int = 0,
        val tagged: Int = 0,
        val pinned: Int = 0,
        val renamed: Int = 0,
        val settings: Int = 0,
        val pictures: Int = 0,
    ) {
        override fun toString() = (
            listOf(
                "$schedules schedule(s)", "$sources source(s)", "$groups group(s)", "$folders folder(s)",
                "$rules rule(s)", "$filed filed conversation(s)", "$templates template(s)", "$values saved value(s)",
            ) + listOfNotNull(
                "$autoReplies auto-reply(s)".takeIf { autoReplies > 0 },
                "$places place(s)".takeIf { places > 0 },
                "$tags tag(s) on $tagged item(s)".takeIf { tags > 0 },
                "$pinned pinned conversation(s)".takeIf { pinned > 0 },
                "$renamed renamed conversation(s)".takeIf { renamed > 0 },
                "$pictures group picture(s)".takeIf { pictures > 0 },
                "$settings setting(s)".takeIf { settings > 0 },
            )
            ).joinToString(", ")
    }

    fun export(context: Context): Pair<String, Summary> {
        val dao = AppDatabase.get(context).dao()
        val conversations = allConversations(context)
        fun ref(threadId: Long): ConversationRef? = conversations[threadId]?.let {
            ConversationRef(threadId, it.phoneNumber, it.isGroupConversation)
        }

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
            autoReplies = dao.allAutoReplies(),
            savedPlaces = dao.savedPlacesSync(),
            tags = dao.tagsSync(),
            conversationTags = dao.allConversationTags().mapNotNull { ct ->
                ref(ct.threadId)?.let { TaggedConversation(ct.tagId, it) }
            },
            messageTags = dao.allMessageTags().map { mt ->
                TaggedMessage(
                    mt.tagId, mt.messageId, mt.isMms,
                    ref(mt.threadId) ?: ConversationRef(mt.threadId, "", false), mt.body, mt.date,
                )
            },
            pinned = context.config.pinnedConversations.mapNotNull { it.toLongOrNull()?.let(::ref) },
            customTitles = conversations.values.filter { it.usesCustomTitle }.mapNotNull { c ->
                ref(c.threadId)?.let { CustomTitle(it, c.title) }
            },
            groupPictures = GroupAvatars.all(context).mapNotNull { (threadId, file) ->
                ref(threadId)?.let { GroupPicture(it, Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)) }
            },
            settings = PREF_FILES.associateWith { readPrefs(context, it) }.filterValues { it.isNotEmpty() },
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

        val conversations = allConversations(context)
        val byNumber = conversations.values
            .filter { !it.isGroupConversation }
            .associateBy { ReplyTracker.key(it.phoneNumber) }

        /** The same conversation on this phone: by id when restoring on the same phone, else by number. */
        fun resolve(ref: ConversationRef): Long? {
            conversations[ref.threadId]?.let { c ->
                val sameNumber = ref.phoneNumber.isBlank() || ReplyTracker.key(c.phoneNumber) == ReplyTracker.key(ref.phoneNumber)
                if (sameNumber && c.isGroupConversation == ref.isGroup) return c.threadId
            }
            if (ref.isGroup || ref.phoneNumber.isBlank()) return null
            return byNumber[ReplyTracker.key(ref.phoneNumber)]?.threadId
        }

        // Match filed conversations to this phone's conversations by number.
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

        val extras = if (!backup.hasExtras) null else {
            val tagIds = backup.tags.map { it.id }.toSet()
            BackupExtras(
                conversationTags = backup.conversationTags
                    .filter { it.tagId in tagIds }
                    .mapNotNull { t -> resolve(t.conversation)?.let { ConversationTag(it, t.tagId) } }
                    .distinct(),
                messageTags = backup.messageTags
                    .filter { it.tagId in tagIds }
                    .mapNotNull { t ->
                        val thread = resolve(t.conversation) ?: return@mapNotNull null
                        val id = when {
                            thread == t.conversation.threadId -> t.messageId
                            !t.isMms -> findSms(context, thread, t.body, t.date)
                            else -> null
                        } ?: return@mapNotNull null
                        MessageTag(id, t.isMms, t.tagId, thread, t.body, t.date)
                    },
            )
        }

        try {
            dao.replaceConfig(clean, threadFolders, extras)
        } finally {
            // On failure the transaction rolled back, so this re-arms the old schedules.
            Schedules.rescheduleAll(context)
        }

        var pinned = 0
        var renamed = 0
        var pictures = 0
        if (backup.hasExtras) {
            backup.settings.forEach { (file, entries) -> if (file in PREF_FILES) writePrefs(context, file, entries) }

            val pins = backup.pinned.mapNotNull { resolve(it) }.map { it.toString() }.toSet()
            context.config.pinnedConversations = pins
            pinned = pins.size

            backup.customTitles.forEach { t ->
                val id = resolve(t.conversation) ?: return@forEach
                val c = context.conversationsDB.getConversationWithThreadId(id) ?: return@forEach
                context.conversationsDB.insertOrUpdate(c.copy(title = t.title, usesCustomTitle = true))
                renamed++
            }

            backup.groupPictures.forEach { p ->
                val id = resolve(p.conversation) ?: return@forEach
                val jpeg = try {
                    Base64.decode(p.jpeg, Base64.DEFAULT)
                } catch (_: IllegalArgumentException) {
                    return@forEach
                }
                if (GroupAvatars.set(context, id, jpeg)) pictures++
            }

            // Settings that start background work take effect now, not at the next reboot.
            DailySummary.schedule(context)
            Driving.sync(context)
        }
        refreshConversations()
        return summarize(clean, threadFolders.size).copy(
            tagged = (extras?.conversationTags?.size ?: 0) + (extras?.messageTags?.size ?: 0),
            pinned = pinned,
            renamed = renamed,
            pictures = pictures,
        )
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
        autoReplies = b.autoReplies.size,
        places = b.savedPlaces.size,
        tags = b.tags.size,
        tagged = b.conversationTags.size + b.messageTags.size,
        pinned = b.pinned.size,
        renamed = b.customTitles.size,
        pictures = b.groupPictures.size,
        settings = b.settings.values.sumOf { it.size },
    )

    private fun allConversations(context: Context): Map<Long, Conversation> =
        (context.conversationsDB.getNonArchived() + context.conversationsDB.getAllArchived()).associateBy { it.threadId }

    /** A text in [threadId] with this body sent or received in that second; used on a different phone. */
    private fun findSms(context: Context, threadId: Long, body: String, dateSeconds: Int): Long? = try {
        val ms = dateSeconds * 1000L
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID),
            "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.DATE} >= ? AND ${Telephony.Sms.DATE} < ? AND ${Telephony.Sms.BODY} = ?",
            arrayOf(threadId.toString(), ms.toString(), (ms + 1000).toString(), body), null,
        )?.use { if (it.moveToFirst()) it.getLong(0) else null }
    } catch (_: Exception) {
        null
    }

    private fun readPrefs(context: Context, file: String): List<PrefEntry> =
        context.getSharedPreferences(file, Context.MODE_PRIVATE).all.mapNotNull { (key, v) ->
            if (file == APP_PREFS && skipAppPref(key)) return@mapNotNull null
            when (v) {
                is Boolean -> PrefEntry(key, "b", v.toString())
                is Int -> PrefEntry(key, "i", v.toString())
                is Long -> PrefEntry(key, "l", v.toString())
                is Float -> PrefEntry(key, "f", v.toString())
                is String -> PrefEntry(key, "s", v)
                is Set<*> -> PrefEntry(key, "set", values = v.filterIsInstance<String>())
                else -> null
            }
        }.sortedBy { it.key }

    /** Feature settings files are replaced as a whole; app settings are merged, keeping this install's own keys. */
    private fun writePrefs(context: Context, file: String, entries: List<PrefEntry>) {
        val editor = context.getSharedPreferences(file, Context.MODE_PRIVATE).edit()
        if (file != APP_PREFS) editor.clear()
        entries.forEach { e ->
            if (file == APP_PREFS && skipAppPref(e.key)) return@forEach
            try {
                when (e.type) {
                    "b" -> editor.putBoolean(e.key, e.value.toBoolean())
                    "i" -> editor.putInt(e.key, e.value.toInt())
                    "l" -> editor.putLong(e.key, e.value.toLong())
                    "f" -> editor.putFloat(e.key, e.value.toFloat())
                    "s" -> editor.putString(e.key, e.value)
                    "set" -> editor.putStringSet(e.key, e.values.toSet())
                }
            } catch (_: NumberFormatException) {
            }
        }
        editor.commit()
    }
}
