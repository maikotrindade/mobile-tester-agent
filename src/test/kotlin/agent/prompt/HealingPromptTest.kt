package agent.prompt

import agent.replay.ReplayPlan
import agent.reporting.Redactor
import agent.reporting.ReportEvent
import agent.reporting.ReportManifest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class HealingPromptTest {
    private fun call(tool: String, result: String, vararg args: Pair<String, String>) = ReportEvent(
        index = 1, timestamp = "", type = "tool", toolName = tool, result = result,
        args = JsonObject(args.toMap().mapValues { JsonPrimitive(it.value) }).toString()
    )

    @Test
    fun `gives the steps that are left, and never a private value`() {
        val report = ReportManifest(
            startedAt = "", scenario = "Sign in", packageName = "com.app", logsEnabled = true, screenshotsEnabled = false,
            recordingEnabled = false, events = mutableListOf(
                call("startTestingScenario", "OK: launched", "appPackage" to "com.app"),
                call("tap", "TAPPED: (1,2) on 'Sign in'", "text" to "Sign in"),
                call("inputText", "OK: typed 'sam' into 'Name'", "fieldSelector" to "Name", "text" to "sam"),
                call("inputText", "OK: typed", "fieldSelector" to "Password", "text" to Redactor.MASK)
            )
        )
        val brief = healingBrief(report.scenario, ReplayPlan.of(report, listOf("hunter2")), from = 1, reason = "NOT_FOUND: no element")

        assertContains(brief, "- startTestingScenario 'com.app'")
        assertContains(brief, "Step 2 no longer works as recorded: NOT_FOUND: no element")
        assertContains(brief, "Step 2. tap 'Sign in'")
        assertContains(brief, "Step 3. inputText 'Name', text 'sam'")
        assertContains(brief, "Step 4. inputText 'Password' (the text is private")
        assertFalse("hunter2" in brief)
        assertFalse("Step 1." in brief)
    }
}
