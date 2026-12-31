package agent.tool.mobile.test

import agent.knowledge.AppMap
import agent.knowledge.Route
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet

class KnowledgeTools(private val routes: List<Route>) : ToolSet {
    @Tool
    @LLMDescription(
        "List which taps led to which screen in earlier runs of this app. Call it once, when a step needs a screen " +
                "that you do not see a way to, instead of trying out menus. " +
                "It only helps to find the way: the app may have changed, so it never proves that a step passes. " +
                "Returns 'OK: ...'."
    )
    fun knownPaths(): String = "OK: ${routes.size} path(s) from the start screen\n${AppMap.render(routes)}"
}
