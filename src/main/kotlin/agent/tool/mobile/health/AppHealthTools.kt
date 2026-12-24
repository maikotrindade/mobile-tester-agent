package agent.tool.mobile.health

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
}
