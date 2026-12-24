package agent.tool.mobile.test

import agent.tool.mobile.test.utils.AdbUtils
import agent.tool.mobile.test.utils.ScreenSnapshot
import agent.tool.mobile.test.utils.TargetLookup
import agent.tool.mobile.test.utils.UiAutomatorUtils
import agent.tool.mobile.test.utils.UiHierarchy
import agent.tool.mobile.test.utils.UiNode
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import kotlinx.coroutines.delay

/** Tools that keep looking until something is on screen, so the agent does not spend a turn per look. */
class WaitTools : ToolSet {

    @Tool
    @LLMDescription(
        "Wait until an element appears, or until it is gone. Use instead of wait(ms) when something loads: " +
                "it returns as soon as the screen is ready. " +
                "Returns 'VISIBLE: ...', 'OK: ... is gone', or 'TIMEOUT: ...'."
    )
    suspend fun waitForElement(
        @LLMDescription("Text, content-desc, or resource-id to look for. Required.") text: String = "",
        @LLMDescription("true to wait until the element is gone, e.g. a loading message.") gone: Boolean = false,
        @LLMDescription("How long to wait at most (1000..60000).") timeoutMs: Int = 10000,
        @LLMDescription("Attribute to match on: 'text', 'content-desc', 'resource-id', or 'any' (default).")
        selectorType: String = "any"
    ): String {
        if (text.isBlank()) return "ERROR: waitForElement requires a non-empty 'text' selector"
        val start = System.currentTimeMillis()
        val limit = timeoutMs.coerceIn(1000, 60000)
        var readable = false
        while (true) {
            val matches = UiAutomatorUtils.findUiElementsByText(text, selectorType)
            val waited = System.currentTimeMillis() - start
            if (matches != null) {
                readable = true
                if (gone && matches.isEmpty()) return "OK: '$text' is gone after ${waited}ms"
                if (!gone && matches.isNotEmpty()) return "VISIBLE: ${matches.size} match(es) for '$text' after ${waited}ms"
            }
            if (waited >= limit) {
                return if (!readable) UiAutomatorUtils.SCREEN_UNREADABLE
                else "TIMEOUT: '$text' is ${if (gone) "still" else "not"} on screen after ${waited}ms"
            }
            delay(POLL_MS)
        }
    }

    @Tool
    @LLMDescription(
        "Scroll until an element is on screen. Use for anything further down or up a list, instead of repeated swipes. " +
                "Stops at the end of the list. " +
                "Returns 'VISIBLE: ...' with what changed on screen, or 'NOT_FOUND: ...' when the end was reached."
    )
    fun scrollUntilVisible(
        @LLMDescription("Text, content-desc, or resource-id to look for. Required.") text: String = "",
        @LLMDescription("Where the element is from here: 'down' (default), 'up', 'right' or 'left'.") direction: String = "down",
        @LLMDescription("Ref of the area to scroll ('@e12'), when the screen has several. Leave out for the whole screen.")
        area: String = "",
        @LLMDescription("Attribute to match on: 'text', 'content-desc', 'resource-id', or 'any' (default).")
        selectorType: String = "any"
    ): String {
        if (text.isBlank()) return "ERROR: scrollUntilVisible requires a non-empty 'text' selector"
        val way = Direction.entries.firstOrNull { it.name.equals(direction.trim(), ignoreCase = true) }
            ?: return "ERROR: direction must be one of ${Direction.entries.joinToString { it.name.lowercase() }}"
        val before = UiAutomatorUtils.lastScreen
        val box = if (area.isBlank()) wholeScreen() else when (val found = UiAutomatorUtils.findTarget(area)) {
            is TargetLookup.Problem -> return found.message
            is TargetLookup.Found -> found.match.node.let { Box(it.left, it.top, it.right, it.bottom) }
        }
        var nodes = UiAutomatorUtils.readScreen() ?: return UiAutomatorUtils.SCREEN_UNREADABLE

        for (swipes in 0..MAX_SWIPES) {
            if (UiHierarchy.find(nodes, text, selectorType).isNotEmpty()) {
                val done = "VISIBLE: '$text' is on screen after $swipes swipe(s) $direction"
                return if (swipes == 0) done else "$done\n${UiAutomatorUtils.changesSince(before)}"
            }
            if (swipes == MAX_SWIPES) break
            val swiped = swipe(box, way)
            if (swiped.contains("Error")) return "ERROR: swipe failed: $swiped"
            val next = UiAutomatorUtils.readScreen() ?: return UiAutomatorUtils.SCREEN_UNREADABLE
            if (next.positions() == nodes.positions()) {
                return "NOT_FOUND: '$text' is not there. Reached the end after $swipes swipe(s) $direction"
            }
            nodes = next
        }
        return "NOT_FOUND: '$text' did not show up in $MAX_SWIPES swipes $direction, and the end was not reached"
    }

    enum class Direction(val dx: Int, val dy: Int) { DOWN(0, 1), UP(0, -1), RIGHT(1, 0), LEFT(-1, 0) }

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private fun wholeScreen(): Box {
        val (w, h) = UiAutomatorUtils.getScreenSize() ?: (1080 to 1920)
        return Box(0, 0, w, h)
    }

    /**
     * Moves the content by half of [box]. The finger stops before it lifts: `input swipe` would let go in
     * motion, and the momentum would carry elements past unseen.
     */
    private fun swipe(box: Box, way: Direction): String {
        val (cx, cy) = (box.left + box.right) / 2 to (box.top + box.bottom) / 2
        val x = way.dx * (box.right - box.left) / 4
        val y = way.dy * (box.bottom - box.top) / 4
        fun at(step: Int) = "${cx + x - 2 * x * step / DRAG_STEPS} ${cy + y - 2 * y * step / DRAG_STEPS}"
        val moves = (1..DRAG_STEPS).map { "input motionevent MOVE ${at(it)}" }
        val end = at(DRAG_STEPS)
        val events = listOf("input motionevent DOWN ${at(0)}") + moves +
                listOf("sleep 0.2", "input motionevent MOVE $end", "input motionevent UP $end")
        return AdbUtils.runAdb("shell", events.joinToString("; "))
    }

    private fun List<UiNode>.positions() =
        filter { it.packageName != ScreenSnapshot.SYSTEM_UI }.map { listOf(it.text, it.desc, it.left, it.top) }

    private companion object {
        const val POLL_MS = 300L
        const val DRAG_STEPS = 6
        const val MAX_SWIPES = 15
    }
}
