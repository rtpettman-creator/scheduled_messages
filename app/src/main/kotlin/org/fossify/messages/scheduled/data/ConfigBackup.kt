package org.fossify.messages.scheduled.data

import kotlinx.serialization.Serializable

/**
 * Everything the Backup & restore screen exports: the setup, not the history.
 * Folder assignments are saved by phone number because conversation ids differ per phone.
 */
@Serializable
data class ConfigBackup(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val exportedAt: Long = 0,
    val sources: List<Source> = emptyList(),
    val groups: List<RecipientGroup> = emptyList(),
    val members: List<Member> = emptyList(),
    val schedules: List<Schedule> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val rules: List<FolderRule> = emptyList(),
    val folderConversations: List<FolderConversation> = emptyList(),
    val templates: List<MessageTemplate> = emptyList(),
    val templateValues: List<TemplateValue> = emptyList(),
) {
    companion object {
        const val FORMAT = "scheduled-messages-config"
        const val VERSION = 1
    }
}

/** A conversation filed in a folder, identified by its phone number. */
@Serializable
data class FolderConversation(
    val folderId: Long,
    val phoneNumber: String,
)
