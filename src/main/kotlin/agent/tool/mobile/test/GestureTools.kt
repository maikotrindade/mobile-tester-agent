package agent.tool.mobile.test

import agent.tool.mobile.test.utils.AdbUtils
import agent.tool.mobile.test.utils.TargetLookup
import agent.tool.mobile.test.utils.UiAutomatorUtils
import agent.tool.mobile.test.utils.UiMatch
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet

/** Touch gestures other than a tap and a scroll. Targets are chosen like in `tap`. */
class GestureTools : ToolSet {

    @Tool
    @LLMDescription(
        "Press and hold an element, e.g. to open a context menu or start a selection. " +
                "Returns 'OK: ...' with what changed on screen, 'NOT_FOUND: ...', 'AMBIGUOUS: ...', or 'ERROR: ...'."
    )
    fun longPress(
        @LLMDescription("A ref from perceiveScreen ('@e5'), or a text, content-desc, or resource-id. Required.")
        text: String = "",
        @LLMDescription("0-based index from an AMBIGUOUS result. Leave out on the first try.") position: Int = -1,
        @LLMDescription("How long to hold in ms (500..5000).") durationMs: Int = 1000
    ): String = onTarget("longPress", text, position) { target ->
        val at = "${target.node.cx} ${target.node.cy}"
        gesture("input swipe $at $at ${durationMs.coerceIn(500, 5000)}", "long-pressed '${target.value}'")
    }

    @Tool
    @LLMDescription(
        "Tap an element twice quickly, e.g. to like a photo or to zoom. " +
                "Returns 'OK: ...' with what changed on screen, 'NOT_FOUND: ...', 'AMBIGUOUS: ...', or 'ERROR: ...'."
    )
    fun doubleTap(
        @LLMDescription("A ref from perceiveScreen ('@e5'), or a text, content-desc, or resource-id. Required.")
        text: String = "",
        @LLMDescription("0-based index from an AMBIGUOUS result. Leave out on the first try.") position: Int = -1
    ): String = onTarget("doubleTap", text, position) { target ->
        val tap = "input tap ${target.node.cx} ${target.node.cy}"
        // Started together: one after the other is slower than the 300 ms Android allows between the taps.
        gesture("$tap & sleep 0.1; $tap; wait", "double-tapped '${target.value}'")
    }

    @Tool
    @LLMDescription(
        "Hold an element, move it onto another one and let go, e.g. to reorder a list. Not for scrolling. " +
                "Returns 'OK: ...' with what changed on screen, 'NOT_FOUND: ...', 'AMBIGUOUS: ...', or 'ERROR: ...'."
    )
    fun drag(
        @LLMDescription("What to drag: a ref ('@e5'), text, content-desc, or resource-id. Required.") from: String = "",
        @LLMDescription("Where to drop it: a ref ('@e7'), text, content-desc, or resource-id. Required.") to: String = ""
    ): String = onTarget("drag", from) { source ->
        onTarget("drag", to) { target ->
            gesture(
                "input draganddrop ${source.node.cx} ${source.node.cy} ${target.node.cx} ${target.node.cy} 1500",
                "dragged '${source.value}' onto '${target.value}'"
            )
        }
    }

    private fun onTarget(tool: String, text: String, position: Int = -1, act: (UiMatch) -> String): String {
        if (text.isBlank()) return "ERROR: $tool requires a non-empty selector"
        return when (val found = UiAutomatorUtils.findTarget(text, position = position)) {
            is TargetLookup.Problem -> found.message
            is TargetLookup.Found -> act(found.match)
        }
    }

    private fun gesture(command: String, done: String): String {
        val result = AdbUtils.runAdb("shell", command)
        return if (result.contains("Error")) "ERROR: gesture failed: $result" else UiAutomatorUtils.withChanges("OK: $done")
    }
}
