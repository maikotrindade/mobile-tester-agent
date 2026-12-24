package agent.tool.mobile.health

/**
 * Stops an agent that goes round in circles. Each time the screen is read after an action, its content is
 * compared with every screen seen in the run. At [WARN_AFTER] actions in a row with nothing new, one action
 * is refused with a warning. At [STOP_AFTER], every further action is refused, so the agent has to conclude.
 *
 * Reading the screen is never refused: the agent can still verify and write its summary.
 */
object LoopGuard {
    const val WARN_AFTER = 6
    const val STOP_AFTER = 12

    private val seen = mutableSetOf<String>()
    private var active = false
    private var acted = false
    private var warned = false
    private var withoutNew = 0

    /** True once the run was cut short. Stays readable after [finish]. */
    @get:Synchronized
    var stopped = false
        private set

    @Synchronized
    fun start() {
        seen.clear()
        active = true
        acted = false
        warned = false
        withoutNew = 0
        stopped = false
    }

    /** Outside an agent run nothing is counted or refused. */
    @Synchronized
    fun finish() {
        active = false
    }

    /** Call before an action. Returns why it is refused, or null to go on. */
    @Synchronized
    fun refuse(): String? {
        if (!active) return null
        if (withoutNew >= STOP_AFTER) {
            stopped = true
            return "Error: STOP - the last $withoutNew actions showed no new screen, so no more actions are performed. " +
                    "Conclude now with what you have, and say where you got stuck."
        }
        if (withoutNew >= WARN_AFTER && !warned) {
            warned = true
            return "Error: LOOP - the last $withoutNew actions showed no new screen, so this action was not performed. " +
                    "Try something different. After $STOP_AFTER, no more actions are performed."
        }
        acted = true
        return null
    }

    /** Call with each raw UI dump. Dumps with no action since the last one do not count. */
    @Synchronized
    fun onScreen(xml: String) {
        if (!active) return
        val state = stateOf(xml) ?: return
        val isNew = seen.add(state)
        if (isNew) {
            withoutNew = 0
            warned = false
        } else if (acted) {
            withoutNew++
        }
        acted = false
    }

    /** The content of the app's screen, without the system bars: the clock would make each one new. */
    private fun stateOf(xml: String): String? {
        val root = UiTree.parse(xml) ?: return null
        val attributes = listOf("text", "content-desc", "bounds", "checked", "selected", "focused")
        return UiTree.descendants(root).filterNot { UiTree.isSystemUi(it) }
            .joinToString("\n") { node -> attributes.joinToString("|") { node.getAttribute(it) } }
    }
}
