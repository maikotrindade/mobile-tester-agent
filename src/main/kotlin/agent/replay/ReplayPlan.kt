package agent.replay

import agent.reporting.MaestroFlow
import agent.reporting.Redactor
import agent.reporting.ReportManifest
import agent.tool.mobile.test.utils.ScreenSnapshot.LABEL_SEPARATOR

/**
 * One recorded tool call, ready to be made again.
 *
 * @property near where the recorded tap landed, to choose between elements with the same name.
 * @property private an argument was masked in the report, so it must not reach the model.
 * @property optional the element may be missing this time, like a permission dialog that was answered before.
 */
data class ReplayAction(
    val tool: String,
    val args: Map<String, String>,
    val near: Pair<Int, Int>? = null,
    val optional: Boolean = false,
    val private: Boolean = false
) {
    /** Typed text is left out: it may be private. */
    fun describe(): String {
        val shown = args.filterKeys { it != "selectorType" && it != "position" && !(tool == "inputText" && it == "text") }
        return (listOf(tool) + shown.values.filter { it.isNotBlank() }.map { "'$it'" }).joinToString(" ")
    }
}

class ReplayException(message: String) : IllegalArgumentException(message)

/** Turns a report into the actions that worked, without the ones that only looked at the screen. */
object ReplayPlan {
    /** The replay waits for each element by itself, and inputText hides the keyboard. */
    private val SKIPPED = setOf(
        "findUiElementsByText", "perceiveScreen", "getScreenDump", "getScreenSize",
        "checkAppHealth", "auditAccessibility", "reportFinding", "hideKeyboard", "knownPaths"
    )
    private val STATE_OF = Regex("""^OK: '(.*)' is \S+$""", RegexOption.DOT_MATCHES_ALL)
    private val DRAGGED = Regex("""^OK: dragged '(.*)' onto '(.*)'$""", RegexOption.DOT_MATCHES_ALL)

    /**
     * @param values what the report masked, in the order it was used.
     * @throws ReplayException when the report does not hold enough to repeat the run.
     */
    fun of(report: ReportManifest, values: List<String> = emptyList()): List<ReplayAction> {
        val recorded = report.events.filter { it.type == "tool" && it.toolName != null && it.toolName !in SKIPPED }
            .map { Triple(it.toolName!!, MaestroFlow.arguments(it.args), MaestroFlow.withoutChanges(it.result.orEmpty())) }
            .filter { (tool, args, result) -> succeeded(result) && !(tool == "handleDialog" && args["action"] !in ANSWERS) }
        if (recorded.isEmpty()) throw ReplayException("The report has no actions: was logging disabled?")

        // Leaving it out could turn a check nobody made into a pass.
        if (recorded.any { (tool) -> tool == "askScreen" }) {
            throw ReplayException("The run used askScreen, which needs a model, so it cannot be replayed")
        }

        val masked = recorded.sumOf { (_, args) -> args.values.count { Redactor.MASK in it } }
        if (masked != values.size) {
            throw ReplayException("The report masks $masked value(s), and ${values.size} were sent. Send them in 'values', in the order they were used")
        }
        val next = values.iterator()
        return recorded.map { (tool, args, result) ->
            action(tool, args.mapValues { if (Redactor.MASK in it.value) next.next() else it.value }, result)
                .copy(private = args.values.any { Redactor.MASK in it })
        }
    }

    private val ANSWERS = setOf("accept", "dismiss")

    fun succeeded(result: String) = result.startsWith("OK") || result.startsWith("TAPPED") || result.startsWith("VISIBLE")

    /** Refs such as "@e5" mean nothing in another run, so each one is replaced by the name it stood for. */
    private fun action(tool: String, args: Map<String, String>, result: String): ReplayAction = when (tool) {
        "tap" -> {
            val at = MaestroFlow.position(result)
            val name = if (args["text"].isRef()) nameIn(MaestroFlow.LABEL, result) else args["text"]
            when {
                name != null -> ReplayAction(tool, args + ("text" to name) - if (at != null) "position" else "", at)
                at != null -> ReplayAction("tapByCoordinates", mapOf("x" to "${at.first}", "y" to "${at.second}"))
                else -> unnamed(tool)
            }
        }
        "inputText" -> ReplayAction(tool, args.named(tool, "fieldSelector", MaestroFlow.TYPED_INTO, result))
        "typeSecret" -> ReplayAction(tool, args.named(tool, "fieldSelector", MaestroFlow.TYPED_INTO, result))
        "longPress", "doubleTap" -> ReplayAction(tool, args.named(tool, "text", MaestroFlow.PRESSED, result))
        "verifyElementState" -> ReplayAction(tool, args.named(tool, "text", STATE_OF, result))
        "drag" -> ReplayAction(tool, args.named(tool, "from", DRAGGED, result).named(tool, "to", DRAGGED, result, group = 2))
        "scrollUntilVisible" -> ReplayAction(tool, args.filterValues { !it.isRef() })
        "handleDialog" -> ReplayAction(tool, args, optional = true)
        else -> ReplayAction(tool, args)
    }

    private fun String?.isRef() = this != null && startsWith("@")

    private fun Map<String, String>.named(tool: String, arg: String, pattern: Regex, result: String, group: Int = 1) =
        if (!this[arg].isRef()) this else this + (arg to (nameIn(pattern, result, group) ?: unnamed(tool)))

    private fun nameIn(pattern: Regex, result: String, group: Int = 1): String? =
        pattern.find(result)?.groupValues?.get(group)
            ?.substringBefore(LABEL_SEPARATOR)?.removeSuffix("…")?.takeIf { it.isNotBlank() && !it.isRef() }

    private fun unnamed(tool: String): Nothing =
        throw ReplayException("The report has a $tool on an element with no name, which cannot be found again")
}
