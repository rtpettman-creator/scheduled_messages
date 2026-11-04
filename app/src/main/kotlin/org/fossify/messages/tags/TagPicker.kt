package org.fossify.messages.tags

import android.app.Activity
import android.content.DialogInterface.BUTTON_POSITIVE
import android.widget.LinearLayout
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.views.MyEditText
import org.fossify.messages.models.Message
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.ConversationTag
import org.fossify.messages.scheduled.data.MessageTag
import org.fossify.messages.scheduled.data.Tag

/**
 * Check or uncheck tags on conversations or messages. With several selected, a tag starts
 * checked only if all of them have it; unchecking removes it from all, checking adds it to all.
 */
object TagPicker {

    fun forConversations(activity: Activity, threadIds: List<Long>, onDone: () -> Unit = {}) {
        val dao = AppDatabase.get(activity).dao()
        load(activity, current = {
            val rows = dao.conversationTags(threadIds)
            rows.groupBy { it.tagId }.filterValues { it.size == threadIds.size }.keys
        }) { add, remove ->
            threadIds.forEach { t ->
                add.forEach { dao.addConversationTag(ConversationTag(t, it)) }
                remove.forEach { dao.removeConversationTag(t, it) }
            }
            onDone()
        }
    }

    fun forMessages(activity: Activity, messages: List<Message>, onDone: () -> Unit = {}) {
        val dao = AppDatabase.get(activity).dao()
        load(activity, current = {
            val rows = dao.messageTags(messages.map { it.id })
                .filter { row -> messages.any { it.id == row.messageId && it.isMMS == row.isMms } }
            rows.groupBy { it.tagId }.filterValues { it.size == messages.size }.keys
        }) { add, remove ->
            messages.forEach { m ->
                add.forEach { dao.addMessageTag(MessageTag(m.id, m.isMMS, it, m.threadId, m.body, m.date)) }
                remove.forEach { dao.removeMessageTag(m.id, m.isMMS, it) }
            }
            onDone()
        }
    }

    private fun load(activity: Activity, current: () -> Set<Long>, apply: (Set<Long>, Set<Long>) -> Unit) {
        ensureBackgroundThread {
            val tags = AppDatabase.get(activity).dao().tagsSync()
            val initial = current()
            activity.runOnUiThread {
                if (tags.isEmpty()) {
                    newTag(activity) { created -> pick(activity, listOf(created), initial, initial + created.id, apply) }
                } else {
                    pick(activity, tags, initial, initial, apply)
                }
            }
        }
    }

    private fun pick(
        activity: Activity,
        tags: List<Tag>,
        initial: Set<Long>,
        checkedNow: Set<Long>,
        apply: (Set<Long>, Set<Long>) -> Unit,
    ) {
        val checked = tags.map { it.id in checkedNow }.toBooleanArray()
        activity.getAlertDialogBuilder()
            .setTitle("Tags")
            .setMultiChoiceItems(tags.map { it.name }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton(org.fossify.commons.R.string.ok) { _, _ ->
                val selected = tags.filterIndexed { i, _ -> checked[i] }.map { it.id }.toSet()
                ensureBackgroundThread { apply(selected - initial, initial - selected) }
            }
            .setNeutralButton("New tag…") { _, _ ->
                val keep = tags.filterIndexed { i, _ -> checked[i] }.map { it.id }.toSet()
                newTag(activity) { created ->
                    ensureBackgroundThread {
                        val all = AppDatabase.get(activity).dao().tagsSync()
                        activity.runOnUiThread { pick(activity, all, initial, keep + created.id, apply) }
                    }
                }
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .show()
    }

    /** Asks for a name and creates the tag, or reuses one with the same name. */
    fun newTag(activity: Activity, onCreated: (Tag) -> Unit) {
        val padding = (activity.resources.displayMetrics.density * 20).toInt()
        val field = MyEditText(activity).apply {
            hint = "Tag name, e.g. follow up"
            setColors(activity.getProperTextColor(), activity.getProperPrimaryColor(), activity.getProperBackgroundColor())
        }
        val view = LinearLayout(activity).apply {
            setPadding(padding, padding / 2, padding, 0)
            addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(view, this, titleText = "New tag") { dialog ->
                    dialog.showKeyboard(field)
                    dialog.getButton(BUTTON_POSITIVE).setOnClickListener {
                        val name = field.text.toString().trim().removePrefix("#").trim()
                        if (name.isEmpty()) {
                            activity.toast("Type a name")
                            return@setOnClickListener
                        }
                        dialog.dismiss()
                        ensureBackgroundThread {
                            val dao = AppDatabase.get(activity).dao()
                            val tag = dao.tagByName(name) ?: Tag(id = dao.insertTag(Tag(name = name)), name = name)
                            activity.runOnUiThread { onCreated(tag) }
                        }
                    }
                }
            }
    }
}
