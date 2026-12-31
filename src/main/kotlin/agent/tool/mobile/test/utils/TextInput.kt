package agent.tool.mobile.test.utils

import java.io.IOException

/**
 * Types into a field, replacing what it holds, and reads the field back. Plain ASCII goes through `adb shell input`,
 * as key presses. Anything else is set by [ScreenReader], because `input` cannot type it.
 */
object TextInput {
    private const val KEY_BACK = 4
    private const val KEY_DELETE = 67
    private const val KEY_FORWARD_DELETE = 112
    private const val KEYBOARD_MS = 500L

    fun type(selector: String, text: String, selectorType: String): String {
        val target = when (val found = UiAutomatorUtils.findTarget(selector, selectorType)) {
            is TargetLookup.Problem -> return found.message
            is TargetLookup.Found -> found.match
        }
        val before = UiAutomatorUtils.lastScreen
        val tapped = UiAutomatorUtils.tapMatch(target)
        if (tapped.startsWith("ERROR")) return tapped
        Thread.sleep(KEYBOARD_MS)

        val field = UiAutomatorUtils.readElements()?.let(::focusedField)
        if (field == null && !keyboardShown()) return notAField(selector)
        // The tap did nothing and an earlier field kept the focus: typing would go to the wrong place.
        val earlier = focusedField(before)
        if (field != null && field.ref == earlier?.ref && !earlier.node.contains(target.node)) return notAField(selector)

        var shown: String? = null
        if (text.all { it in ' '..'~' }) {
            val typed = AdbUtils.runAdb("shell", clearCommand(field?.value.orEmpty()) + typeCommand(text))
            if (typed.contains("Error")) return "ERROR: input text failed: $typed"
        } else {
            try {
                shown = ScreenReader.type(text)
            } catch (e: IOException) {
                hideKeyboard()
                return "ERROR: cannot type text with accents, emoji or line breaks here: ${e.message}. Nothing was typed."
            }
        }
        hideKeyboard()
        val changes = UiAutomatorUtils.changesSince(before)
        // A ref means nothing in the report, so name the element it stands for.
        val name = if (selector.startsWith("@")) target.value else selector
        return describe(name, text, focusedField(UiAutomatorUtils.lastScreen)?.node, shown) + "\n" + changes
    }

    private fun notAField(selector: String) = "ERROR: '$selector' is not a text field: tapping it put no field in focus"

    private fun focusedField(screen: List<ScreenElement>) = screen.firstOrNull { it.node.focused && it.node.isInput }

    private fun UiNode.contains(other: UiNode) = other.cx in left..right && other.cy in top..bottom

    /** Presses Back only when a keyboard is showing. Otherwise Back would leave the screen. */
    fun hideKeyboard(): String {
        if (!keyboardShown()) return "OK: no keyboard was showing"
        val result = AdbUtils.runAdb("shell", "input", "keyevent", KEY_BACK.toString())
        Thread.sleep(KEYBOARD_MS) // wait for keyboard animation to complete before next UI query
        return if (result.contains("Error")) "ERROR: hide keyboard failed: $result" else "OK: keyboard hidden"
    }

    private fun keyboardShown() =
        AdbUtils.runAdb("shell", "dumpsys", "input_method").contains("mInputShown=true")

    /** Deletes to both sides, because the tap can put the cursor anywhere in the old text. */
    fun clearCommand(old: String): String {
        if (old.isEmpty()) return ""
        val keys = List(old.length) { KEY_DELETE } + List(old.length) { KEY_FORWARD_DELETE }
        return "input keyevent ${keys.joinToString(" ")}; "
    }

    /** `input text` turns %s into a space, so a literal %s is sent in two parts. */
    fun typeCommand(text: String): String =
        text.split("%s").let { parts ->
            parts.mapIndexed { i, part -> (if (i > 0) "s" else "") + part + (if (i < parts.lastIndex) "%" else "") }
        }.joinToString("; ") { "input text " + shellQuote(it) }

    fun shellQuote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    /**
     * Compares what was typed with what [field] shows. A password field only shows how long it is.
     *
     * @param shown the text of the field when it is known exactly. A screen dump may change characters, such as line breaks.
     */
    fun describe(selector: String, text: String, field: UiNode?, shown: String? = null): String {
        val value = shown ?: field?.text.orEmpty()
        val done = "OK: typed '$text' into '$selector'" + if (field?.password == true) " (password field)" else ""
        return when {
            field == null -> "$done. The field could not be read back."
            value == text -> done
            field.password && value.length == text.length -> done
            field.password -> "$done, but the field shows ${value.length} characters instead of ${text.length}"
            value.isEmpty() -> "ERROR: typed '$text' into '$selector', but the field is empty"
            else -> "$done, but the field shows '$value'"
        }
    }
}
