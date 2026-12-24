package agent.reporting

import ai.koog.serialization.JSONElement
import ai.koog.serialization.JSONObject
import ai.koog.serialization.kotlinx.toKotlinxJsonElement
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** One tool call as the agent made it. Text values are unquoted; anything else keeps its JSON form. */
data class ToolCall(val name: String, val args: Map<String, String>, val result: String) {
    companion object {
        fun of(name: String, args: JSONObject, result: JSONElement?) =
            of(name, args, result?.toKotlinxJsonElement()?.asText().orEmpty())

        fun of(name: String, args: JSONObject, result: String) =
            ToolCall(name, args.entries.mapValues { it.value.toKotlinxJsonElement().asText() }, result)

        private fun JsonElement.asText() = if (this is JsonPrimitive) content else toString()
    }
}

@Serializable
data class TokenUsage(
    val llmCalls: Int = 0,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val totalTokens: Int = 0
) {
    /** Providers may leave any count out; a missing total is the sum of the other two. */
    fun plus(input: Int?, output: Int?, total: Int?) = TokenUsage(
        llmCalls = llmCalls + 1,
        inputTokens = inputTokens + (input ?: 0),
        outputTokens = outputTokens + (output ?: 0),
        totalTokens = totalTokens + (total ?: ((input ?: 0) + (output ?: 0)))
    )
}

/** Everything the run did, kept in memory even when event logs are turned off. */
class RunTrace {
    val toolCalls = mutableListOf<ToolCall>()
    var usage = TokenUsage()

    /** The app in front after each tool call, read only when an assertion needs it. */
    val foreground = mutableListOf<String>()

    fun toolCounts(): Map<String, Int> = toolCalls.groupingBy { it.name }.eachCount().toSortedMap()
}
