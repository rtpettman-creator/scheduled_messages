package org.fossify.messages.templates

import android.app.Activity
import android.content.DialogInterface.BUTTON_POSITIVE
import android.content.Intent
import android.widget.LinearLayout
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.RadioItem
import org.fossify.commons.views.MyEditText
import org.fossify.messages.scheduled.data.AppDatabase

/** The conversation screen's template button: pick a template, fill the blanks, get the text. */
object TemplatePicker {
    private const val MANAGE_ID = -1

    /** [people] are the participants' display names (blank when only a number is known). */
    fun show(activity: Activity, people: List<String>, onPicked: (String) -> Unit) {
        ensureBackgroundThread {
            val dao = AppDatabase.get(activity).dao()
            val templates = dao.templatesSync()
            val saved = dao.templateValuesSync().associate { it.name to it.value }
            activity.runOnUiThread {
                if (templates.isEmpty()) {
                    activity.startActivity(Intent(activity, TemplatesActivity::class.java))
                    return@runOnUiThread
                }
                val items = ArrayList<RadioItem>()
                templates.forEachIndexed { i, t ->
                    val preview = t.body.replace('\n', ' ').let { if (it.length > 60) it.take(60) + "…" else it }
                    items.add(RadioItem(i, "${t.name}\n$preview"))
                }
                items.add(RadioItem(MANAGE_ID, "Manage templates…"))
                RadioGroupDialog(activity, items, titleId = org.fossify.messages.R.string.templates) { picked ->
                    val index = picked as Int
                    if (index == MANAGE_ID) {
                        activity.startActivity(Intent(activity, TemplatesActivity::class.java))
                        return@RadioGroupDialog
                    }
                    val body = templates[index].body
                    val asks = TemplateFiller.askKeys(body, saved)
                    if (asks.isEmpty()) {
                        onPicked(TemplateFiller.fill(body, people, saved))
                    } else {
                        askValues(activity, asks) { answers ->
                            onPicked(TemplateFiller.fill(body, people, saved + answers))
                        }
                    }
                }
            }
        }
    }

    /** One text box per ask-each-time placeholder. */
    private fun askValues(activity: Activity, keys: List<String>, onDone: (Map<String, String>) -> Unit) {
        val textColor = activity.getProperTextColor()
        val primary = activity.getProperPrimaryColor()
        val background = activity.getProperBackgroundColor()
        val padding = (activity.resources.displayMetrics.density * 20).toInt()
        val fields = keys.associateWith { key ->
            MyEditText(activity).apply {
                hint = TemplateFiller.label(key)
                setColors(textColor, primary, background)
            }
        }
        val view = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, 0)
            fields.values.forEach { addView(it) }
        }

        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(view, this, titleText = "Fill in the blanks") { dialog ->
                    fields.values.firstOrNull()?.let { dialog.showKeyboard(it) }
                    dialog.getButton(BUTTON_POSITIVE).setOnClickListener {
                        onDone(fields.mapValues { (_, field) -> field.text.toString().trim() })
                        dialog.dismiss()
                    }
                }
            }
    }
}
