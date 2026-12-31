package agent.reporting

import agent.tool.mobile.test.utils.ScreenSnapshot.LABEL_SEPARATOR
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Turns the path of a run into a Maestro flow, so it can be replayed in CI with no model.
 *
 * Taps are written by the name of the element, and by position only when it has none. Typed texts become
 * `TEXT_1`, `TEXT_2`..., because they may hold personal data. What the agent saw with `verifyElementVisible`
 * becomes an assertion. Actions that failed are left out; actions Maestro has no match for become a comment.
 */
object MaestroFlow {
    private val AT = Regex("""\((\d+),(\d+)\)""")
    val LABEL = Regex(""" on '(.*)'""", RegexOption.DOT_MATCHES_ALL)
    val TYPED_INTO = Regex("""' into '(.*?)'(?: \(password field\))?(?:, but the field shows .*|\. The field could not be read back\.)?$""", RegexOption.DOT_MATCHES_ALL)
    private val CHANGES = Regex("""\n(?=Changed on screen:\n|No visible change\.|The screen could not be read)""")
    val PRESSED = Regex("""^OK: (?:long-pressed|double-tapped) '(.*)'$""", RegexOption.DOT_MATCHES_ALL)
    private val DIALOG_BUTTON = Regex("""^OK: pressed '(.*?)' in dialog """)
    private val SCREEN = listOf(Regex("""(?:^OK:| on) (\d+)x(\d+)"""), Regex(""""w":(\d+),"h":(\d+)"""))
    private val REGEX_SPECIAL = Regex("""[\\^$.|?*+()\[\]{}]""")

    /** Tools that only look or wait: Maestro waits for each element by itself. */
    private val LOOKS = setOf(
        "findUiElementsByText", "perceiveScreen", "getScreenDump", "getScreenSize", "wait",
        "waitForElement", "checkAppHealth", "auditAccessibility", "reportFinding", "hideKeyboard", "knownPaths"
    )

    fun of(report: ReportManifest): String {
        val calls = report.events.filter { it.type == "tool" && it.toolName != null }
        val screen = calls.firstNotNullOfOrNull { call ->
            SCREEN.firstNotNullOfOrNull { it.find(call.result.orEmpty()) }
                ?.destructured?.let { (w, h) -> w.toInt() to h.toInt() }
        }
        val commands = mutableListOf<String>()
        var texts = 0
        val variables = linkedSetOf<String>()
        calls.forEach { call ->
            val args = arguments(call.args)
            val result = withoutChanges(call.result.orEmpty())
            val done = result.startsWith("OK") || result.startsWith("TAPPED") || result.startsWith("VISIBLE")
            if (!done) return@forEach
            when (call.toolName) {
                in LOOKS -> Unit
                "startTestingScenario" -> commands += "- launchApp"
                "launchAppByPackage" -> commands += "- launchApp: ${quote(args["packageName"].orEmpty())}"
                "tap" -> commands += tap(result, args["text"], screen)
                "tapByCoordinates" -> commands += tap(result, null, screen)
                "inputText" -> {
                    commands += "- tapOn:\n    ${selector(contains(field(result, args["fieldSelector"].orEmpty())))}"
                    commands += "- eraseText"
                    commands += "- inputText: \"\${TEXT_${++texts}}\""
                    commands += "- hideKeyboard"
                }
                "typeSecret" -> {
                    val variable = args["name"].orEmpty().uppercase().replace(Regex("[^A-Z0-9]"), "_")
                    variables += variable
                    commands += "- tapOn:\n    ${selector(contains(field(result, args["fieldSelector"].orEmpty())))}"
                    commands += "- eraseText"
                    commands += "- inputText: \"\${$variable}\""
                    commands += "- hideKeyboard"
                }
                "longPress", "doubleTap" -> {
                    val name = PRESSED.find(result)?.groupValues?.get(1)?.takeIf { it.isNotBlank() && !it.startsWith("@") }
                    commands += if (name == null) "# Not exported, add it by hand: a ${call.toolName} on an element with no name"
                    else "- ${if (call.toolName == "longPress") "longPressOn" else "doubleTapOn"}:\n    ${selector(whole(name))}"
                }
                "handleDialog" -> DIALOG_BUTTON.find(result)?.groupValues?.get(1)?.let {
                    // The dialog may not come back in the next run, for example once a permission is granted.
                    commands += "- tapOn:\n    ${selector(escape(it))}\n    optional: true"
                }
                "openLink" -> commands += "- openLink: ${quote(args["url"].orEmpty())}"
                "setNetwork" -> commands += "- setAirplaneMode: ${if (args["online"] == "true") "disabled" else "enabled"}"
                "rotateScreen" -> commands += "- setOrientation: ${if (args["orientation"].equals("landscape", true)) "LANDSCAPE_LEFT" else "PORTRAIT"}"
                "goBack" -> commands += "- back"
                "swipeUp" -> commands += swipe("50%,75%", "50%,15%")
                "swipeDown" -> commands += swipe("50%,25%", "50%,85%")
                "scrollUntilVisible" -> commands += "- scrollUntilVisible:\n    element:\n        ${selector(contains(args["text"].orEmpty()), args["selectorType"])}" +
                        "\n    direction: ${args["direction"].orEmpty().ifBlank { "down" }.uppercase()}"
                "verifyElementVisible" -> commands += "- assertVisible:\n    ${selector(contains(args["text"].orEmpty()), args["selectorType"])}"
                "verifyElementNotVisible" -> commands += "- assertNotVisible:\n    ${selector(contains(args["text"].orEmpty()), args["selectorType"])}"
                else -> commands += "# Not exported, add it by hand: ${call.toolName}"
            }
        }
        return buildString {
            appendLine("# Recorded from a run. Review it before you rely on it.")
            variables += (1..texts).map { "TEXT_$it" }
            if (variables.isNotEmpty()) {
                appendLine("# Typed texts are left out. Run: maestro test " + variables.joinToString(" ") { "-e $it=\"...\"" } + " flow.yaml")
            }
            appendLine("appId: ${quote(report.packageName)}")
            appendLine("name: ${quote(report.scenario)}")
            appendLine("---")
            commands.forEach(::appendLine)
        }
    }

    private fun tap(result: String, asked: String?, screen: Pair<Int, Int>?): String {
        // "@e5" is a reference to one snapshot of the screen: it means nothing in another run.
        val name = label(result) ?: asked?.takeIf { it.isNotBlank() && !it.startsWith("@") }?.let(::contains)
        if (name != null) return "- tapOn:\n    ${selector(name)}"
        val (x, y) = position(result) ?: return "# Not exported, add it by hand: a tap with no position"
        val point = screen?.let { (w, h) -> "${x * 100 / w}%,${y * 100 / h}%" } ?: "$x,$y"
        return "- tapOn:\n    point: ${quote(point)} # no name: breaks when the layout moves"
    }

    /** Actions also list what changed on screen: only the first part is about the action itself. */
    fun withoutChanges(result: String) = CHANGES.split(result, 2).first()

    fun position(result: String) = AT.find(result)?.destructured?.let { (x, y) -> x.toInt() to y.toInt() }

    private fun swipe(start: String, end: String) = "- swipe:\n    start: ${quote(start)}\n    end: ${quote(end)}"

    /** The name of the tapped element, as a pattern for the whole text. */
    private fun label(result: String) = LABEL.find(result)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }?.let(::whole)

    private fun field(result: String, asked: String) =
        if (asked.startsWith("@")) TYPED_INTO.find(result)?.groupValues?.get(1)?.substringBefore(LABEL_SEPARATOR) ?: asked else asked

    /**
     * A pattern for the whole text of an element. A control that holds several labels is known by the first one:
     * the others are elements of their own, and often change, like the "100%" of "Battery · 100%".
     */
    private fun whole(label: String): String {
        val first = label.substringBefore(LABEL_SEPARATOR)
        return if (first == label) escape(label) else "${escape(first)}($LABEL_SEPARATOR.*)?"
    }

    private fun contains(text: String) = ".*${escape(text)}.*"

    /** Maestro reads selectors as regular expressions, on the whole text and ignoring case. */
    private fun escape(text: String) = text.trim().split(Regex("""\s+"""))
        .joinToString("""\s+""") { word -> REGEX_SPECIAL.replace(word) { "\\" + it.value } }
        .replace("""\s+""", if (text.contains('\n')) """\s+""" else " ")

    private fun selector(pattern: String, type: String? = null) =
        if (type == "resource-id" || ":id/" in pattern) "id: ${quote(pattern)}" else "text: ${quote(pattern)}"

    /** A YAML double-quoted scalar: JSON strings are valid ones. */
    private fun quote(text: String) = Json.encodeToString(text)

    fun arguments(json: String?): Map<String, String> = try {
        Json.parseToJsonElement(json.orEmpty()).jsonObject.mapValues { it.value.jsonPrimitive.contentOrNull.orEmpty() }
    } catch (_: IllegalArgumentException) {
        emptyMap()
    }
}
