package agent.prompt

import agent.replay.ReplayAction

/** Added to [SCENARIO_PROMPT] when the agent takes over a replay. */
val HEALING_RULES = """

    TAKING OVER A REPLAY (overrides LIFECYCLE where they differ):
      The app is already running, and the steps before the first one you are given are done.
      Do NOT call startTestingScenario. Look at the screen with perceiveScreen first.
      Each step is an action that worked when the test was recorded. The app may have changed since.
        - An action (tap, type, scroll, ...) may be done in another way, or left out when its result is
          already there: PASS it when you reach what it was for, and say what is different now.
        - A check (verify..., waitForElement) must hold as written. If it does not, it is a FAIL, even when something
          similar is on screen.
      Never repeat steps that are done. Summarise only the steps you are given, with their numbers.
""".trimEnd()

/** What the agent needs to go on with a replay. [from] is the index of the action that no longer worked. */
fun healingBrief(goal: String, actions: List<ReplayAction>, from: Int, reason: String) = buildString {
    appendLine("Goal: $goal")
    appendLine("Done, for context:")
    actions.take(from).forEach { appendLine("- ${it.describe()}") }
    appendLine("Step ${from + 1} no longer works as recorded: $reason")
    appendLine("Steps:")
    actions.drop(from).forEachIndexed { i, action ->
        append("Step ${from + i + 1}. ${action.describe()}")
        val typed = action.args["text"].takeIf { action.tool == "inputText" }
        when {
            action.private -> append(" (the text is private: if you have to type it, FAIL this step)")
            typed != null -> append(", text '$typed'")
        }
        appendLine()
    }
}
