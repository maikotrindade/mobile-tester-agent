package agent.tool.mobile.test

import agent.tool.mobile.test.utils.UiAutomatorUtils
import agent.tool.mobile.test.utils.UiMatch
import agent.tool.mobile.test.utils.UiNode
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet

/** Handles dialogs that Android draws, whose buttons have known ids in every language. */
class DialogTools : ToolSet {

    @Tool
    @LLMDescription(
        "Handle a system dialog that covers the app: a permission request, a 'not responding' dialog, or a standard alert. " +
                "Follow the step when it says what to answer; otherwise accept what the step needs to go on. " +
                "Returns 'OK: ...' with the dialog's text and what changed on screen, or 'NOT_FOUND: ...' when no such dialog is open."
    )
    fun handleDialog(
        @LLMDescription("'read' (default) only returns the dialog's text and buttons. 'accept' presses allow, OK or wait. 'dismiss' presses deny, cancel or close.")
        action: String = "read"
    ): String {
        val wanted = action.trim().lowercase()
        if (wanted !in listOf("read", "accept", "dismiss")) return "ERROR: action must be read, accept, or dismiss"
        val nodes = UiAutomatorUtils.readScreen() ?: return UiAutomatorUtils.SCREEN_UNREADABLE
        val dialog = SystemDialog.find(nodes)
            ?: return "NOT_FOUND: no system dialog is open. For a dialog of the app itself, tap its button"
        if (wanted == "read") return "OK: ${dialog.describe()}"
        val button = (if (wanted == "accept") dialog.accept else dialog.dismiss)
            ?: return "NOT_FOUND: nothing to $wanted in this dialog: ${dialog.describe()}"
        val tapped = UiAutomatorUtils.tapMatch(UiMatch(button, button.text, exact = true))
        if (!tapped.startsWith("TAPPED")) return tapped
        return UiAutomatorUtils.withChanges("OK: pressed '${button.text}' in ${dialog.describe()}")
    }
}

data class SystemDialog(val message: String, val buttons: List<UiNode>, val accept: UiNode?, val dismiss: UiNode?) {

    fun describe() = "dialog '$message' with buttons ${buttons.joinToString { "'${it.text}'" }}"

    companion object {
        /** Best answer first: the narrowest permission that lets the app go on. */
        private val ACCEPT = listOf(
            "permission_allow_foreground_only_button", "permission_allow_button", "permission_allow_all_button",
            "permission_allow_one_time_button", "aerr_wait", "button1"
        )
        private val DISMISS = listOf(
            "permission_deny_button", "permission_deny_and_dont_ask_again_button",
            "permission_no_upgrade_button", "permission_no_upgrade_and_dont_ask_again_button",
            "aerr_close", "aerr_app_info", "button2", "button3"
        )

        /** `android:id/button1` and up belong to the platform's alert; the rest to its own dialogs. */
        private fun UiNode.buttonId(): String? {
            val name = id.substringAfterLast('/')
            val known = name in ACCEPT || name in DISMISS
            val isPlatform = id.startsWith("android:id/") || "permissioncontroller:id/" in id || "packageinstaller:id/" in id
            return name.takeIf { known && isPlatform && hasArea }
        }

        fun find(nodes: List<UiNode>): SystemDialog? {
            val byId = nodes.mapNotNull { node -> node.buttonId()?.let { it to node } }.toMap()
            if (byId.isEmpty()) return null
            val window = nodes.first { it.index == root(nodes, byId.values.first()) }
            val buttons = byId.values.toList()
            val message = nodes.filter { root(nodes, it) == window.index && it.text.isNotBlank() && !it.clickable && it !in buttons }
                .joinToString(" ") { it.text.trim().replace(Regex("\\s+"), " ") }
            fun best(ids: List<String>) = ids.firstNotNullOfOrNull { byId[it] }
            return SystemDialog(message.take(300), buttons, best(ACCEPT), best(DISMISS))
        }

        private fun root(nodes: List<UiNode>, node: UiNode): Int =
            generateSequence(node) { nodes.getOrNull(it.parent) }.last().index
    }
}
