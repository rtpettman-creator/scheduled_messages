package org.fossify.messages.scheduled.data

import kotlinx.serialization.Serializable

/**
 * Everything the Backup & restore screen exports: the setup, not the history.
 * Conversations are saved by phone number (plus the thread id, which matches when restoring on the
 * same phone) because conversation ids differ between phones.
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
    // --- version 2 ---
    val autoReplies: List<AutoReply> = emptyList(),
    val savedPlaces: List<SavedPlace> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val conversationTags: List<TaggedConversation> = emptyList(),
    val messageTags: List<TaggedMessage> = emptyList(),
    val pinned: List<ConversationRef> = emptyList(),
    val customTitles: List<CustomTitle> = emptyList(),
    val groupPictures: List<GroupPicture> = emptyList(),
    /** Settings by preference file: app settings, Home and places key, daily summary, email, quick filters. */
    val settings: Map<String, List<PrefEntry>> = emptyMap(),
) {
    /** Version 1 files don't have the newer parts; importing one leaves those parts alone. */
    val hasExtras: Boolean get() = version >= 2

    companion object {
        const val FORMAT = "scheduled-messages-config"
        const val VERSION = 2
    }
}

/** A conversation filed in a folder, identified by its phone number. */
@Serializable
data class FolderConversation(
    val folderId: Long,
    val phoneNumber: String,
)

/** A conversation: its id on the phone it came from, and its number (first member for a group). */
@Serializable
data class ConversationRef(
    val threadId: Long,
    val phoneNumber: String,
    /** Group texts only match on the same phone, by thread id. */
    val isGroup: Boolean = false,
)

@Serializable
data class TaggedConversation(
    val tagId: Long,
    val conversation: ConversationRef,
)

/** A tagged message; found again by id on the same phone, or by its text and time on another. */
@Serializable
data class TaggedMessage(
    val tagId: Long,
    val messageId: Long,
    val isMms: Boolean,
    val conversation: ConversationRef,
    val body: String,
    val date: Int,
)

/** A name you gave a conversation in place of the contact's. */
@Serializable
data class CustomTitle(
    val conversation: ConversationRef,
    val title: String,
)

/** A picture you chose for a group text, as a base64 JPEG. */
@Serializable
data class GroupPicture(
    val conversation: ConversationRef,
    val jpeg: String,
)

/** One saved preference. [type]: b, i, l, f, s or set; [values] is used for set. */
@Serializable
data class PrefEntry(
    val key: String,
    val type: String,
    val value: String = "",
    val values: List<String> = emptyList(),
)

/** The tag rows of a version 2 backup, matched to this phone's conversations; null for older files. */
class BackupExtras(val conversationTags: List<ConversationTag>, val messageTags: List<MessageTag>)
