package agent.replay

import agent.tool.mobile.test.utils.UiAutomatorUtils
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.lang.reflect.InvocationTargetException
import kotlin.math.hypot
import kotlin.reflect.full.callSuspendBy
import kotlin.reflect.full.declaredMemberFunctions
import kotlin.reflect.full.hasAnnotation
import kotlin.reflect.full.instanceParameter
import kotlin.reflect.full.valueParameters

/** Calls the agent's tools by name, with the text arguments a report keeps. */
class ToolCaller(toolSets: List<ToolSet>) {
    private val tools = toolSets.flatMap { set ->
        set::class.declaredMemberFunctions.filter { it.hasAnnotation<Tool>() }.map { it.name to (set to it) }
    }.toMap()

    suspend fun call(name: String, args: Map<String, String>): String {
        val (owner, function) = tools[name] ?: return "ERROR: there is no tool named $name"
        val values = function.valueParameters.mapNotNull { parameter ->
            val text = args[parameter.name]
            when (parameter.type.classifier) {
                Int::class -> text?.toIntOrNull()
                Boolean::class -> text?.toBooleanStrictOrNull()
                else -> text
            }?.let { parameter to it }
        }
        return try {
            function.callSuspendBy(values.toMap() + (function.instanceParameter!! to owner)).toString()
        } catch (e: InvocationTargetException) {
            (e.targetException as? CancellationException)?.let { throw it }
            "ERROR: $name failed: ${e.targetException.message}"
        } catch (e: IllegalArgumentException) {
            "ERROR: $name cannot be called with ${args.keys}: ${e.message}"
        }
    }
}

/** Repeats one action, giving the app time to catch up: no model is thinking between two actions. */
class Replayer(
    private val patienceMs: Long = 10_000,
    private val call: suspend (String, Map<String, String>) -> String
) {
    suspend fun perform(action: ReplayAction): String {
        val deadline = System.currentTimeMillis() + if (action.optional) minOf(patienceMs, OPTIONAL_MS) else patienceMs
        while (true) {
            var result = call(action.tool, action.args)
            if (result.startsWith("AMBIGUOUS") && action.near != null) {
                nearest(result, action.near)?.let { result = call(action.tool, action.args + ("position" to it)) }
            }
            // Nothing was done in these cases, so trying again is safe. Scrolling has already looked everywhere.
            val missing = result.startsWith("NOT_") || result == UiAutomatorUtils.SCREEN_UNREADABLE
            if (!missing || action.tool == "scrollUntilVisible" || System.currentTimeMillis() >= deadline) return result
            delay(RETRY_MS)
        }
    }

    private fun nearest(ambiguous: String, near: Pair<Int, Int>): String? =
        CANDIDATE.findAll(ambiguous).minByOrNull {
            hypot(it.groupValues[2].toDouble() - near.first, it.groupValues[3].toDouble() - near.second)
        }?.groupValues?.get(1)

    private companion object {
        const val RETRY_MS = 500L
        const val OPTIONAL_MS = 2_000L
        val CANDIDATE = Regex("""(?m)^position=(\d+) .* at \((\d+),(\d+)\)$""")
    }
}
