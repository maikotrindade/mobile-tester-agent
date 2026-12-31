package agent.knowledge

import agent.reporting.MaestroFlow
import agent.reporting.Redactor
import agent.reporting.ReportManifest
import agent.tool.mobile.test.utils.ScreenSnapshot.LABEL_SEPARATOR

/** The [taps] that led from the start screen to one that shows [labels]. */
data class Route(val taps: List<String>, val labels: List<String>)

/** Works out from the reports of earlier runs which taps lead to which screen. */
object AppMap {
    private const val MAX_ROUTES = 40
    private const val MAX_LABELS = 5
    private const val MAX_LABEL = 40

    /** Fewer changes than this are a switch or a menu, not another screen. */
    private const val NEW_SCREEN = 3

    private val ADDED = Regex("""^\+ @e\d+ \[\w+] "(.*?)"(?= [a-z(])""", RegexOption.MULTILINE)
    private val GONE = Regex("""^- (\d+) gone""", RegexOption.MULTILINE)
    private val UP = setOf("back", "navigate up", "close")

    /** Actions after which the app is still on the same screen. */
    private val STAYS = setOf("inputText", "typeSecret", "swipeUp", "swipeDown", "scrollUntilVisible", "scrollVertically", "scrollHorizontally", "hideKeyboard")

    /** @param runs newest first: where they disagree, the newest is right. */
    fun of(runs: List<ReportManifest>): List<Route> {
        val seen = runs.flatMap(::routes).groupBy { it.taps }
        return seen.values.sortedByDescending { it.size }.take(MAX_ROUTES).map { it.first() }.sortedBy { it.taps.joinToString("\n") }
    }

    fun render(routes: List<Route>) = routes.joinToString("\n") { (taps, labels) ->
        "start > ${taps.joinToString(" > ") { "'$it'" }}: shows ${labels.joinToString { "'$it'" }}"
    }

    private fun routes(run: ReportManifest): List<Route> = buildList {
        // Null when it is not clear how to get to the current screen from the start.
        var path: List<String>? = null
        for (call in run.events.filter { it.type == "tool" }) {
            val result = call.result.orEmpty()
            val changed = "\nChanged on screen:" in result
            val here = path
            path = when (call.toolName) {
                "startTestingScenario" -> if (result.startsWith("OK")) emptyList() else null
                in STAYS -> here
                "goBack" -> if (changed) here?.takeIf { it.isNotEmpty() }?.dropLast(1) else here
                "tap" -> {
                    val name = MaestroFlow.LABEL.find(MaestroFlow.withoutChanges(result))?.groupValues?.get(1)?.let(::short)
                    val labels = ADDED.findAll(result).map { short(it.groupValues[1]) }.filter(::usable).distinct().toList()
                    val gone = GONE.find(result)?.groupValues?.get(1)?.toInt() ?: 0
                    when {
                        !changed || here == null || labels.size < NEW_SCREEN || gone < NEW_SCREEN -> here
                        name == null || !usable(name) -> null
                        name.lowercase() in UP -> here.takeIf { it.isNotEmpty() }?.dropLast(1)
                        // Tapping a tab twice would grow the path for ever.
                        name in here -> here.take(here.indexOf(name) + 1)
                        else -> (here + name).also { add(Route(it, labels.filter { l -> l.lowercase() !in UP }.take(MAX_LABELS))) }
                    }
                }
                else -> if (changed) null else here
            }
        }
    }

    private fun usable(label: String) = label.isNotBlank() && !label.startsWith("@") && Redactor.MASK !in label

    private fun short(label: String) = label.substringBefore(LABEL_SEPARATOR).replace(Regex("\\s+"), " ").take(MAX_LABEL)
}
