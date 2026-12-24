package agent.exploration

import agent.tool.mobile.health.AccessibilityIssue
import agent.tool.mobile.health.AppProblem
import kotlinx.serialization.Serializable

@Serializable
enum class Severity { BLOCKER, MAJOR, MINOR, COSMETIC }

/**
 * What backs a finding besides the agent's word, strongest first. Read by the tools, never claimed by the model.
 *
 * - CRASH: Android logged a crash or ANR, and the finding is about one.
 * - MEASURED: about accessibility, and the audit of the current screen finds an issue.
 * - TEXT_ON_SCREEN: a text the finding quotes is on the current screen.
 * - SCREENSHOT: there is a picture to look at, nothing more.
 * - NONE: only the agent's word.
 */
@Serializable
enum class Evidence { CRASH, MEASURED, TEXT_ON_SCREEN, SCREENSHOT, NONE }

@Serializable
data class Finding(
    val number: Int,
    val title: String,
    val severity: Severity,
    val screen: String,
    val stepsToReproduce: String,
    val actual: String,
    val expected: String,
    val evidence: Evidence,
    val screenshotPath: String? = null
) {
    /** Applies [transform] to every text the agent wrote. */
    fun mapText(transform: (String) -> String) = copy(
        title = transform(title),
        screen = transform(screen),
        stepsToReproduce = transform(stepsToReproduce),
        actual = transform(actual),
        expected = transform(expected)
    )
}

object Findings {
    private val WORD = Regex("""[\p{L}\p{N}]{3,}""")
    // An apostrophe inside a word ("can't") does not open or close a quote.
    private val QUOTED = Regex(""""([^"]{2,})"|“([^”]{2,})”|«([^»]{2,})»|(?<!\w)'([^']{2,})'(?!\w)""")
    private val ABOUT_CRASH = Regex("""crash|clos(e|es|ed)\b|froze|freez|not respond|stops? responding|launcher|disappear""", RegexOption.IGNORE_CASE)
    private val ABOUT_ACCESSIBILITY =
        Regex("""accessib|screen reader|talkback|touch target|tap target|content description|unlabel|no label|too small""", RegexOption.IGNORE_CASE)
    private const val SAME_TITLE = 0.6

    /** The finding [title] repeats, when the two titles share most of their words. */
    fun duplicateOf(title: String, known: List<Finding>): Finding? {
        val words = words(title)
        if (words.isEmpty()) return null
        return known.firstOrNull {
            val other = words(it.title)
            (words intersect other).size.toDouble() / (words union other).size >= SAME_TITLE
        }
    }

    private fun words(text: String) = WORD.findAll(text.lowercase()).map { it.value }.toSet()

    fun evidence(
        text: String,
        problems: List<AppProblem>,
        issues: List<AccessibilityIssue>,
        screenTexts: List<String>,
        hasScreenshot: Boolean
    ): Evidence = when {
        problems.isNotEmpty() && ABOUT_CRASH.containsMatchIn(text) -> Evidence.CRASH
        issues.isNotEmpty() && ABOUT_ACCESSIBILITY.containsMatchIn(text) -> Evidence.MEASURED
        quotes(text).any { quote -> screenTexts.any { it.contains(quote, ignoreCase = true) } } -> Evidence.TEXT_ON_SCREEN
        hasScreenshot -> Evidence.SCREENSHOT
        else -> Evidence.NONE
    }

    private fun quotes(text: String) =
        QUOTED.findAll(text).map { m -> m.groupValues.drop(1).first { it.isNotEmpty() }.trim() }.filter { it.length >= 2 }

    /** The findings as Markdown, worst first, ready to paste into an issue tracker. */
    fun toMarkdown(app: String, persona: String?, findings: List<Finding>, problems: List<AppProblem>): String = buildString {
        appendLine("# Findings in ${plain(app)}")
        appendLine()
        if (persona != null) appendLine("Persona: ${plain(persona)}\n")
        if (problems.isNotEmpty()) {
            appendLine("## Logged by Android")
            appendLine()
            problems.forEach { appendLine("- ${plain(it.kind)}: ${plain(it.detail)}") }
            appendLine()
        }
        if (findings.isEmpty()) appendLine("The agent reported no finding.")
        findings.sortedBy { it.severity }.forEach {
            appendLine("## ${it.number}. ${plain(it.title)}")
            appendLine()
            appendLine("- **Severity:** ${it.severity.name.lowercase()}")
            appendLine("- **Screen:** ${plain(it.screen)}")
            appendLine("- **Evidence:** ${it.evidence.name.lowercase().replace('_', ' ')}${it.screenshotPath?.let { path -> " (`$path`)" }.orEmpty()}")
            appendLine("- **Steps:** ${plain(it.stepsToReproduce)}")
            appendLine("- **Actual:** ${plain(it.actual)}")
            appendLine("- **Expected:** ${plain(it.expected)}")
            appendLine()
        }
    }

    /** One line, with what Markdown or HTML would act on escaped: the text may come from the app under test. */
    private fun plain(text: String) = text.trim().replace(Regex("""\s+"""), " ")
        .replace("&", "&amp;").replace("<", "&lt;")
        .replace(Regex("""[\\`*_\[\]|]"""), """\\$0""")
        .replace("@", "@\u200B") // an @name from the screen must not notify anyone
}
