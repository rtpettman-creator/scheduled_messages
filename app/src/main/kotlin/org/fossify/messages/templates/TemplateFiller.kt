package org.fossify.messages.templates

/**
 * Fills placeholders in a template body. Placeholders are written in braces, e.g.
 * "Hi {first_name}, see you at {location} at {time}". Names ignore case, and spaces
 * count as underscores, so {First Name} works too.
 *
 * - Contact placeholders ({first_name}, {last_name}, {name}) come from the conversation.
 * - Saved values come from the Templates screen.
 * - Anything else is asked for each time the template is used.
 */
object TemplateFiller {
    const val FIRST_NAME = "first_name"
    const val LAST_NAME = "last_name"
    const val FULL_NAME = "name"
    val CONTACT_KEYS = listOf(FIRST_NAME, LAST_NAME, FULL_NAME)

    private val placeholder = Regex("""\{\s*([A-Za-z][A-Za-z0-9_ ]{0,39}?)\s*\}""")

    fun key(name: String): String = name.trim().lowercase().replace(' ', '_')

    /** Placeholder keys in the order they first appear. */
    fun placeholders(body: String): List<String> =
        placeholder.findAll(body).map { key(it.groupValues[1]) }.distinct().toList()

    /** Placeholders that are neither contact info nor saved values, so they must be asked for. */
    fun askKeys(body: String, saved: Map<String, String>): List<String> =
        placeholders(body).filter { it !in CONTACT_KEYS && it !in saved }

    /** "first_name" → "First name", for labels and prompts. */
    fun label(key: String): String = key.replace('_', ' ').replaceFirstChar { it.uppercase() }

    /**
     * Replaces every placeholder it has a value for. [people] are the conversation's
     * participants' display names; in a group, names are joined ("Ann, Bob & Cy").
     * Unknown placeholders are left as typed so nothing silently disappears.
     */
    fun fill(body: String, people: List<String>, values: Map<String, String>): String {
        val contact = contactValues(people)
        return placeholder.replace(body) { m ->
            val k = key(m.groupValues[1])
            contact[k] ?: values[k] ?: m.value
        }
    }

    private fun contactValues(people: List<String>): Map<String, String> {
        val names = people.map { it.trim() }.filter { it.isNotEmpty() }
        fun parts(n: String) = n.split(Regex("\\s+"))
        return mapOf(
            FIRST_NAME to join(names.map { parts(it).first() }),
            LAST_NAME to join(names.map { if (parts(it).size > 1) parts(it).last() else "" }.filter { it.isNotEmpty() }),
            FULL_NAME to join(names),
        )
    }

    private fun join(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " & " + items.last()
    }
}
