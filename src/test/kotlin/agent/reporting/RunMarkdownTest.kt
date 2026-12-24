package agent.reporting

import agent.assertion.AssertionResult
import agent.exploration.Evidence
import agent.exploration.Finding
import agent.exploration.Severity
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class RunMarkdownTest {
    @Test
    fun `shows the outcome, the steps and the assertions`() {
        val page = manifest("id").apply {
            durationMs = 61_500
            score = 0.5
            assertions = listOf(AssertionResult("shown", "screen_contains", false, "not on the final screen", 1.0))
            toolCalls = mapOf("wait" to 1, "tap" to 4)
        }.toMarkdown()
        assertContains(page, "# Login works: PASSED\n")
        assertContains(page, "- **Duration:** 61 s\n")
        assertContains(page, "- **Score:** 50%\n")
        assertContains(page, "| 1 | Open | PASS |  |\n")
        assertContains(page, "| shown | FAIL | not on the final screen |\n")
        assertContains(page, "- tap: 4\n- wait: 1\n")
    }

    @Test
    fun `text from the screen cannot break the page`() {
        val page = manifest("id", scenario = "a | b\n# <img>").toMarkdown()
        assertContains(page, "# a \\| b # &lt;img>: PASSED\n")
        assertFalse("<img" in page)
    }

    @Test
    fun `lists the findings of an exploration, worst first`() {
        val minor = Finding(1, "Label cut", Severity.MINOR, "Home", "1. Open", "cut", "whole", Evidence.SCREENSHOT)
        val page = manifest("id").apply {
            findings += listOf(minor, minor.copy(number = 2, title = "Save | crashes", severity = Severity.BLOCKER))
        }.toMarkdown()
        assertContains(
            page,
            "| BLOCKER | Save \\| crashes | Home | cut | whole | SCREENSHOT |\n| MINOR | Label cut | Home | cut | whole | SCREENSHOT |\n"
        )
    }

    @Test
    fun `leaves out what the run does not have`() {
        val page = manifest("id").toMarkdown()
        listOf("Assertions", "Findings", "Persona", "Score", "Error", "Tool calls\n").forEach { assertFalse(it in page, it) }
    }
}
