package agent.tool.mobile.health

import agent.tool.mobile.test.utils.AdbUtils
import agent.tool.mobile.test.utils.UiAutomatorUtils
import org.w3c.dom.Element
import kotlin.math.roundToInt

/** @property rule "no_name" or "small_target". Sizes are in dp, the centre in pixels. */
data class AccessibilityIssue(
    val rule: String,
    val name: String,
    val widthDp: Int,
    val heightDp: Int,
    val cx: Int,
    val cy: Int
)

/**
 * Checks one screen for two barriers that can be measured from the UI tree, with no opinion of the model:
 * controls TalkBack has nothing to read for, and touch targets under Android's 48 dp minimum.
 */
object AccessibilityAudit {
    private const val MIN_TARGET_DP = 48
    /** A control this large is a container or a full-screen canvas, not a button missing its label. */
    private const val CONTAINER_SHARE = 0.4

    /** [audit] with the size and density of the connected phone, or null when they cannot be read. */
    fun auditCurrentScreen(root: Element): List<AccessibilityIssue>? {
        val (width, height) = UiAutomatorUtils.getScreenSize() ?: return null
        // The last number wins: `wm density` prints the override after the physical density.
        val density = Regex("\\d+").findAll(AdbUtils.runAdb("shell", "wm", "density")).lastOrNull()?.value?.toIntOrNull()
        if (density == null || density <= 0) return null
        return audit(root, density, width, height)
    }

    fun audit(root: Element, densityDpi: Int, screenWidth: Int, screenHeight: Int): List<AccessibilityIssue> {
        val screen = Bounds(0, 0, screenWidth, screenHeight)
        val issues = mutableListOf<AccessibilityIssue>()
        val seen = mutableSetOf<Bounds>()

        fun visit(node: Element, clips: List<Bounds>) {
            if (UiTree.isSystemUi(node)) return
            val box = UiTree.bounds(node)
            if (box != null && isControl(node) && box.cx in 0..screenWidth && box.cy in 0..screenHeight && seen.add(box)) {
                val name = UiTree.name(node)
                val width = (box.width * 160.0 / densityDpi).roundToInt()
                val height = (box.height * 160.0 / densityDpi).roundToInt()
                fun issue(rule: String) = AccessibilityIssue(rule, name, width, height, box.cx, box.cy)

                if (name.isEmpty() && box.area < CONTAINER_SHARE * screen.area) issues += issue("no_name")
                if (minOf(width, height) < MIN_TARGET_DP && clips.none { isCut(box, it) }) issues += issue("small_target")
            }
            val inner = if (box != null && node.getAttribute("scrollable") == "true") clips + box else clips
            UiTree.children(node).forEach { visit(it, inner) }
        }

        UiTree.children(root).forEach { visit(it, listOf(screen)) }
        return issues
    }

    private fun isControl(node: Element) =
        node.getAttribute("enabled") != "false" &&
                listOf("clickable", "long-clickable", "checkable").any { node.getAttribute(it) == "true" }

    /** True when the short side of [box] reaches the edge of [clip]: it may continue out of sight. */
    private fun isCut(box: Bounds, clip: Bounds) =
        if (box.height <= box.width) box.top <= clip.top || box.bottom >= clip.bottom
        else box.left <= clip.left || box.right >= clip.right

    fun describe(issues: List<AccessibilityIssue>, limit: Int = 8): String {
        val listed = issues.take(limit).joinToString("; ") {
            val label = if (it.name.isEmpty()) "unnamed control" else "'${it.name.take(40)}'"
            when (it.rule) {
                "no_name" -> "no accessible name at (${it.cx},${it.cy})"
                else -> "$label is ${it.widthDp}x${it.heightDp} dp at (${it.cx},${it.cy}), under $MIN_TARGET_DP dp"
            }
        }
        val more = if (issues.size > limit) "; and ${issues.size - limit} more" else ""
        return listed + more
    }
}
