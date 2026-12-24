package agent.tool.mobile.health

import agent.tool.mobile.test.utils.AdbUtils
import agent.tool.mobile.test.utils.UiAutomatorUtils
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet

class AppHealthTools : ToolSet {

    @Tool
    @LLMDescription(
        "Check whether the app under test crashed or stopped responding since the run started, from the system log. " +
                "Call when the app disappears, the launcher shows up, or a verification fails for no visible reason. " +
                "Returns 'OK: no crash logged' or 'ERROR: <n> problem(s): ...'. " +
                "A step that made the app crash is a FAIL: put the crash in its reason."
    )
    fun checkAppHealth(): String {
        val problems = CrashMonitor.all()
        if (problems.isEmpty()) return "OK: no crash logged"
        return "ERROR: ${problems.size} problem(s): " + problems.joinToString("; ") {
            it.kind + if (it.detail.isEmpty()) "" else " (${it.detail})"
        }
    }

    @Tool
    @LLMDescription(
        "Measure accessibility barriers on the current screen: controls with no name for a screen reader, " +
                "and touch targets under 48 dp. Call when a step asks about accessibility, once per screen. " +
                "Returns 'OK: no issue found', 'OK: <n> issue(s): ...' or 'ERROR: ...'. " +
                "Issues alone do not fail a step, unless the step asks for an accessible screen."
    )
    fun auditAccessibility(): String {
        val xml = UiAutomatorUtils.dumpUiHierarchyRaw()
        if (xml.startsWith("ERROR:")) return xml
        val root = UiTree.parse(xml) ?: return "ERROR: could not read the UI hierarchy"
        val (width, height) = UiAutomatorUtils.getScreenSize() ?: return "ERROR: could not read screen size"
        // The last number wins: `wm density` prints the override after the physical density.
        val density = Regex("\\d+").findAll(AdbUtils.runAdb("shell", "wm", "density")).lastOrNull()?.value?.toIntOrNull()
        if (density == null || density <= 0) return "ERROR: could not read screen density"
        val issues = AccessibilityAudit.audit(root, density, width, height)
        if (issues.isEmpty()) return "OK: no issue found"
        return "OK: ${issues.size} issue(s): ${AccessibilityAudit.describe(issues)}"
    }
}
