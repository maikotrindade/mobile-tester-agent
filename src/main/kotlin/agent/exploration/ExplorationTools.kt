package agent.exploration

import agent.reporting.ReportRecorder
import agent.tool.mobile.health.AccessibilityAudit
import agent.tool.mobile.health.CrashMonitor
import agent.tool.mobile.health.UiTree
import agent.tool.mobile.test.utils.UiAutomatorUtils
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet

/** Tools of an exploratory run only. */
class ExplorationTools : ToolSet {

    @Tool
    @LLMDescription(
        "Record one problem you found in the app. Call it while the problem is still on screen: " +
                "the tool takes a screenshot and checks the screen to back the finding. One call per problem. " +
                "Quote on-screen text in double quotes, exactly as shown. " +
                "Returns 'OK: finding <n> recorded ...', 'OK: already recorded as finding <n>' or 'ERROR: ...'."
    )
    fun reportFinding(
        @LLMDescription("What is wrong, in one short sentence. Required.") title: String = "",
        @LLMDescription("BLOCKER (the goal cannot be reached), MAJOR, MINOR or COSMETIC. Required.") severity: String = "",
        @LLMDescription("Name of the screen, e.g. 'Sign-up'. Required.") screen: String = "",
        @LLMDescription("Numbered actions from app launch to the problem. Required.") stepsToReproduce: String = "",
        @LLMDescription("What happened. Required.") actual: String = "",
        @LLMDescription("What should have happened. Required.") expected: String = ""
    ): String {
        val fields = mapOf(
            "title" to title, "screen" to screen, "stepsToReproduce" to stepsToReproduce,
            "actual" to actual, "expected" to expected
        )
        fields.entries.firstOrNull { it.value.isBlank() }?.let { return "ERROR: reportFinding requires '${it.key}'" }
        val level = Severity.entries.find { it.name.equals(severity.trim(), ignoreCase = true) }
            ?: return "ERROR: severity must be one of ${Severity.entries.joinToString()}"
        Findings.duplicateOf(title, ReportRecorder.findings())?.let {
            return "OK: already recorded as finding ${it.number}"
        }

        val screenshot = ReportRecorder.captureScreenshot("finding")
        val root = UiTree.parse(UiAutomatorUtils.dumpUiHierarchyRaw())
        val issues = root?.let { AccessibilityAudit.auditCurrentScreen(it) }.orEmpty()
        val texts = root?.let { r ->
            UiTree.descendants(r).flatMap { sequenceOf(it.getAttribute("text"), it.getAttribute("content-desc")) }
                .filter { it.isNotBlank() }.toList()
        }.orEmpty()
        val evidence = Findings.evidence("$title $actual", CrashMonitor.all(), issues, texts, screenshot != null)
        val number = ReportRecorder.addFinding { n ->
            Finding(n, title.trim(), level, screen.trim(), stepsToReproduce.trim(), actual.trim(), expected.trim(), evidence, screenshot)
        } ?: return "ERROR: no run in progress"
        return "OK: finding $number recorded (evidence: ${evidence.name})"
    }
}
