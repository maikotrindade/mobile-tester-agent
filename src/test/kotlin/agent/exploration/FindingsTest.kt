package agent.exploration

import agent.reporting.Redactor
import agent.tool.mobile.health.AccessibilityIssue
import agent.tool.mobile.health.AppProblem
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FindingsTest {
    private fun finding(title: String, number: Int = 1, severity: Severity = Severity.MINOR) =
        Finding(number, title, severity, "Home", "1. Open", "actual", "expected", Evidence.NONE)

    private val crash = AppProblem("crash", "crash-1", "boom")
    private val issue = AccessibilityIssue("no_name", "", 20, 20, 1, 1)

    private fun evidence(
        text: String,
        problems: List<AppProblem> = emptyList(),
        issues: List<AccessibilityIssue> = emptyList(),
        texts: List<String> = emptyList(),
        shot: Boolean = true
    ) = Findings.evidence(text, problems, issues, texts, shot)

    @Test
    fun `finds a title that repeats another in other order`() {
        val known = listOf(finding("Save button is cut off on the profile screen"))
        assertNotNull(Findings.duplicateOf("On the profile screen the Save button is cut off", known))
        assertNull(Findings.duplicateOf("Search returns nothing for accents", known))
    }

    @Test
    fun `a logged crash only backs a finding about a crash`() {
        assertEquals(Evidence.CRASH, evidence("App crashes on Save", problems = listOf(crash)))
        assertEquals(Evidence.SCREENSHOT, evidence("Label is cut", problems = listOf(crash)))
    }

    @Test
    fun `a measured issue only backs a finding about accessibility`() {
        assertEquals(Evidence.MEASURED, evidence("Touch target of Help is small", issues = listOf(issue)))
        assertEquals(Evidence.SCREENSHOT, evidence("Total is wrong", issues = listOf(issue)))
    }

    @Test
    fun `a quoted text must be on the screen`() {
        val texts = listOf("Get started now")
        assertEquals(Evidence.TEXT_ON_SCREEN, evidence("\"Get started\" stays in English", texts = texts))
        assertEquals(Evidence.SCREENSHOT, evidence("\"Continue\" stays in English", texts = texts))
        assertEquals(Evidence.SCREENSHOT, evidence("Can't start and can't go back", texts = listOf("t start and can")))
        assertEquals(Evidence.NONE, evidence("Nothing to show", shot = false))
    }

    @Test
    fun `masks a secret in every text of a finding`() {
        val secret = "hunter2"
        val leaky = Finding(1, secret, Severity.MINOR, secret, secret, secret, secret, Evidence.NONE)
        assertFalse(secret in leaky.mapText(Redactor(listOf(secret))::redact).toString())
    }

    @Test
    fun `markdown lists the worst first and defuses text from the app`() {
        val text = Findings.toMarkdown(
            "com.app", null,
            listOf(finding("Small typo"), finding("Ping @someone <img src=x> [link](u)", 2, Severity.BLOCKER)), listOf(crash)
        )
        assertTrue(text.indexOf("Ping") < text.indexOf("Small typo"))
        assertContains(text, "crash: boom")
        assertFalse("@someone" in text)
        assertFalse("<img" in text)
        assertFalse("[link](u)" in text)
    }
}
