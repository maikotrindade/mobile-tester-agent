package agent.model

import kotlinx.serialization.json.Json

/** Values the agent can type by name. Neither the model nor the report gets to see them. */
class Credentials(private val values: Map<String, String> = emptyMap()) {
    val names: Set<String> get() = values.keys

    operator fun get(name: String): String? = values[name]

    // Longest first, so a value that holds another one is replaced as a whole.
    private val patterns = values.entries.sortedByDescending { it.value.length }.flatMap { (name, value) ->
        val whole = setOf(value, xml(value))
        // A long label is cut off with "…", which leaves the start of the value.
        val cut = (value.length - 1 downTo MIN_LENGTH).map { value.take(it) + "…" }
        // Tool results reach the model as JSON strings.
        (whole + cut).flatMap { setOf(it, Json.encodeToString(it).removeSurrounding("\"")) }.map { it to "<$name>" }
    }

    /** [text] with each value replaced by its name in angle brackets. */
    fun hide(text: String): String =
        patterns.fold(text) { out, (value, name) -> out.replace(value, name, ignoreCase = true) }

    /** As a value looks in a raw screen dump. */
    private fun xml(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;")

    companion object {
        private const val MIN_LENGTH = 4
        val NAME = Regex("""[A-Za-z][A-Za-z0-9_.-]*""")

        /** What is wrong with [values], given the [texts] that are sent to the model. Never quotes a value. */
        fun errors(values: Map<String, String>, texts: List<String>): List<String> = buildList {
            values.forEach { (name, value) ->
                when {
                    !NAME.matches(name) -> add("Invalid credential name: $name")
                    // Shorter values also turn up in coordinates and ordinary words, so they cannot be hidden.
                    value.trim().length < MIN_LENGTH -> add("The value of $name is too short to hide: it needs at least $MIN_LENGTH characters")
                    texts.any { it.contains(value, ignoreCase = true) } ->
                        add("The value of $name is in the goal or a step, which the model reads. Write the name instead")
                }
            }
        }
    }
}
