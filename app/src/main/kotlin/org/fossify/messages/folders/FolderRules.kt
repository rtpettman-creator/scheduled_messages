package org.fossify.messages.folders

import android.content.Context
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.helpers.ContactLookupResult
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.messages.helpers.VerificationCodes
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.Folder
import org.fossify.messages.scheduled.data.FolderRule
import org.fossify.messages.scheduled.data.ThreadFolder
import org.fossify.messages.scheduled.work.ReplyTracker

/**
 * Email-style filters for incoming texts. Folders hold whole conversations (Android stores
 * texts per conversation), so a matching text moves its conversation into the folder.
 * All functions block; call them off the main thread.
 */
object FolderRules {
    const val KIND_SENDER = "sender"
    const val KIND_SHORT_CODE = "short_code"
    const val KIND_NOT_CONTACT = "not_contact"
    const val KIND_CONTAINS = "contains"
    const val KIND_OTP = "otp"
    const val KIND_REGEX = "regex"

    fun describe(rule: FolderRule): String = when (rule.kind) {
        KIND_SENDER -> "Sender is ${rule.value}"
        KIND_SHORT_CODE -> "Sender is a short code or business name"
        KIND_NOT_CONTACT -> "Sender isn't in my contacts"
        KIND_CONTAINS -> "Text contains \"${rule.value}\""
        KIND_OTP -> "Text is a verification code (OTP)"
        KIND_REGEX -> "Text matches /${rule.value}/"
        else -> rule.kind
    }

    /** Case-insensitive; returns null when [pattern] isn't a valid regular expression. */
    fun compile(pattern: String): Regex? =
        try {
            Regex(pattern, RegexOption.IGNORE_CASE)
        } catch (e: Exception) {
            null
        }

    /**
     * Runs the rules for one incoming text and files its conversation. Returns the folder the
     * conversation ends up in, or null for the Inbox. A conversation already in a folder (by a
     * rule or by hand) stays there when no rule matches.
     */
    fun route(context: Context, threadId: Long, address: String, body: String): Folder? {
        val dao = AppDatabase.get(context).dao()
        val folders = dao.foldersSync()
        if (folders.isEmpty()) return null

        var isContact: Boolean? = null
        val contactCheck = {
            isContact ?: isKnownContact(context, address).also { isContact = it }
        }

        // Rules from all folders, highest priority first; the first match gets the text.
        val matched = dao.rulesSync()
            .firstOrNull { matches(it, address, body, contactCheck) }
            ?.let { rule -> folders.firstOrNull { it.id == rule.folderId } }
        if (matched != null) {
            dao.setThreadFolder(ThreadFolder(threadId, matched.id))
            return matched
        }
        return dao.folderOfThread(threadId)?.let { id -> folders.firstOrNull { it.id == id } }
    }

    /**
     * Files existing conversations by the rules, using each one's latest text. Conversations
     * no rule matches are left where they are. Returns how many were moved.
     */
    fun applyToExisting(context: Context, conversations: List<Triple<Long, String, String>>): Int {
        val dao = AppDatabase.get(context).dao()
        val folders = dao.foldersSync()
        val rules = dao.rulesSync()
        var moved = 0
        conversations.forEach { (threadId, address, snippet) ->
            val contactCheck = { isKnownContact(context, address) }
            val folder = rules.firstOrNull { matches(it, address, snippet, contactCheck) }
                ?.let { rule -> folders.firstOrNull { it.id == rule.folderId } }
                ?: return@forEach
            if (dao.folderOfThread(threadId) != folder.id) {
                dao.setThreadFolder(ThreadFolder(threadId, folder.id))
                moved++
            }
        }
        return moved
    }

    private fun matches(rule: FolderRule, address: String, body: String, isContact: () -> Boolean): Boolean =
        when (rule.kind) {
            KIND_SENDER -> sameSender(rule.value, address)
            KIND_SHORT_CODE -> isShortCode(address)
            KIND_NOT_CONTACT -> !isContact()
            KIND_CONTAINS -> rule.value.isNotBlank() && body.contains(rule.value.trim(), ignoreCase = true)
            KIND_OTP -> VerificationCodes.find(body) != null
            KIND_REGEX -> rule.value.isNotBlank() && compile(rule.value)?.containsMatchIn(body) == true
            else -> false
        }

    /** Numbers match on their last 10 digits; names like "AMAZON" match ignoring case. */
    private fun sameSender(wanted: String, address: String): Boolean {
        val wantedDigits = ReplyTracker.key(wanted)
        return if (wantedDigits.length >= 3) {
            wantedDigits == ReplyTracker.key(address)
        } else {
            wanted.isNotBlank() && wanted.trim().equals(address.trim(), ignoreCase = true)
        }
    }

    /** 3–6 digit numbers, or senders with letters (alphanumeric IDs like "AMAZON"). */
    fun isShortCode(address: String): Boolean {
        val trimmed = address.trim()
        if (trimmed.any(Char::isLetter) && !trimmed.contains('@')) return true
        val digits = trimmed.filter(Char::isDigit)
        return digits.length in 3..6 && trimmed.none { it == '+' }
    }

    private fun isKnownContact(context: Context, address: String): Boolean =
        try {
            val cursor = context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
            SimpleContactsHelper(context).existsSync(address, cursor) != ContactLookupResult.NotFound
        } catch (e: Exception) {
            true // when unsure, treat as a contact so we don't hide a real conversation
        }
}
