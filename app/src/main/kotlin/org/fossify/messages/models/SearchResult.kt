package org.fossify.messages.models

/** [messageId] is -1 for a whole-conversation result. [isMms] tells which table a message is in. */
data class SearchResult(
    val messageId: Long,
    val title: String,
    val snippet: String,
    val date: String,
    val threadId: Long,
    var photoUri: String,
    val isMms: Boolean = false,
)
