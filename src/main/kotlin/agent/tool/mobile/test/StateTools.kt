package agent.tool.mobile.test

import agent.tool.mobile.test.utils.AdbUtils
import agent.tool.mobile.test.utils.TargetLookup
import agent.tool.mobile.test.utils.TextInput
import agent.tool.mobile.test.utils.UiAutomatorUtils
import agent.tool.mobile.test.utils.UiNode
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet

class StateTools : ToolSet {

    @Tool
    @LLMDescription(
        "Verify the state of a switch, checkbox, tab, button or field, e.g. that a switch is on or a button is disabled. " +
                "Use when a step is about a state: that an element is visible does not prove it. " +
                "Returns 'OK: ...' when the state is as expected, 'ERROR: ...' with the real state when not, or 'NOT_FOUND: ...'."
    )
    fun verifyElementState(
        @LLMDescription("A ref from perceiveScreen ('@e5'), or a text, content-desc, or resource-id. Required.")
        text: String = "",
        @LLMDescription("Expected state: 'checked' (on), 'unchecked' (off), 'selected', 'unselected', 'enabled', 'disabled', or 'focused'. Required.")
        state: String = "",
        @LLMDescription("0-based index from an AMBIGUOUS result. Leave out on the first try.") position: Int = -1
    ): String {
        if (text.isBlank()) return "ERROR: verifyElementState requires a non-empty 'text' selector"
        val expected = state.trim().lowercase()
        if (expected !in ElementState.ALL) return "ERROR: state must be one of ${ElementState.ALL.joinToString()}"
        val target = when (val found = UiAutomatorUtils.findTarget(text, position = position)) {
            is TargetLookup.Problem -> return found.message
            is TargetLookup.Found -> found.match
        }
        val actual = ElementState.of(UiAutomatorUtils.lastNodes, target.node)
        return when {
            expected in actual -> "OK: '${target.value}' is $expected"
            expected in ElementState.CHECK && actual.none { it in ElementState.CHECK } ->
                "ERROR: '${target.value}' cannot be checked or unchecked. It is ${actual.joinToString()}"
            else -> "ERROR: '${target.value}' is not $expected. It is ${actual.joinToString()}"
        }
    }

    @Tool
    @LLMDescription(
        "Open a deep link or web address on the device, as if the user followed it. " +
                "Use only when a step gives the link. " +
                "Returns 'OK: ...' with what changed on screen, or 'ERROR: ...' when no app can open it."
    )
    fun openLink(
        @LLMDescription("The full link, e.g. 'myapp://orders/42' or 'https://example.com/orders/42'. Required.") url: String = "",
        @LLMDescription("Package that must open it. Leave out to let Android choose.") packageName: String = ""
    ): String {
        if (!URL_RE.matches(url)) return "ERROR: openLink requires a full link with a scheme, e.g. myapp://orders/42"
        if (packageName.isNotBlank() && !PACKAGE_RE.matches(packageName)) return "ERROR: '$packageName' is not a package name"
        val result = AdbUtils.runAdb(
            "shell", "am start -W -a android.intent.action.VIEW -d ${TextInput.shellQuote(url)} $packageName".trim()
        )
        if (result.contains("Error")) return "ERROR: could not open $url: ${result.lines().first { "Error" in it }}"
        return UiAutomatorUtils.withChanges("OK: opened $url")
    }

    private companion object {
        val URL_RE = Regex("""[a-zA-Z][a-zA-Z0-9+.-]*:\S+""")
        val PACKAGE_RE = Regex("""[A-Za-z0-9_.]+""")
    }
}

object ElementState {
    val CHECK = listOf("checked", "unchecked")
    val ALL = CHECK + listOf("selected", "unselected", "enabled", "disabled", "focused")

    /**
     * The states of [node]. A row such as "Wi-Fi [switch]" is not checkable itself, so its switch counts
     * when it is the only one inside. The same goes for a selected tab around or inside its label.
     */
    fun of(nodes: List<UiNode>, node: UiNode): List<String> {
        fun chain(from: UiNode) = generateSequence(from) { nodes.getOrNull(it.parent) }
        val control = chain(node).firstOrNull { it.clickable || it.checkable } ?: node
        val within = nodes.filter { child -> chain(child).any { it.index == control.index } }
        val check = if (control.checkable) control else within.filter { it.checkable }.singleOrNull()
        return buildList {
            check?.let { add(if (it.checked) "checked" else "unchecked") }
            add(if (within.any { it.selected }) "selected" else "unselected")
            add(if (control.enabled && node.enabled) "enabled" else "disabled")
            if (control.focused || node.focused) add("focused")
        }
    }
}
