package agent.assertion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A check on what the run really did, decided by code instead of by the LLM.
 * Patterns are regular expressions that may match anywhere; start one with `(?i)` to ignore case.
 */
@Serializable
sealed interface Assertion {
    /** Names the check in the report. Defaults to its type and position. */
    val id: String?
    val weight: Double
}

/** Selects tool calls by exact name or by pattern (one of the two is required), arguments and result. */
@Serializable
data class CallMatcher(
    val tool: String? = null,
    val toolPattern: String? = null,
    val argsMatch: Map<String, String> = emptyMap(),
    val resultPattern: String? = null
)

@Serializable
@SerialName("tool_called")
data class ToolCalled(
    override val id: String? = null,
    override val weight: Double = 1.0,
    val tool: String? = null,
    val toolPattern: String? = null,
    val argsMatch: Map<String, String> = emptyMap(),
    val resultPattern: String? = null
) : Assertion {
    val call get() = CallMatcher(tool, toolPattern, argsMatch, resultPattern)
}

@Serializable
@SerialName("no_tool_called")
data class NoToolCalled(
    override val id: String? = null,
    override val weight: Double = 1.0,
    val tool: String? = null,
    val toolPattern: String? = null,
    val argsMatch: Map<String, String> = emptyMap(),
    val resultPattern: String? = null
) : Assertion {
    val call get() = CallMatcher(tool, toolPattern, argsMatch, resultPattern)
}

/** The calls happened in this order. Other calls may come in between. */
@Serializable
@SerialName("tool_call_sequence")
data class ToolCallSequence(
    override val id: String? = null,
    override val weight: Double = 1.0,
    val sequence: List<CallMatcher>
) : Assertion

@Serializable
@SerialName("tool_calls_at_most")
data class ToolCallsAtMost(
    override val id: String? = null,
    override val weight: Double = 1.0,
    val max: Int
) : Assertion

@Serializable
@SerialName("tokens_at_most")
data class TokensAtMost(
    override val id: String? = null,
    override val weight: Double = 1.0,
    val max: Int
) : Assertion

@Serializable
@SerialName("output_contains")
data class OutputContains(
    override val id: String? = null,
    override val weight: Double = 1.0,
    val pattern: String
) : Assertion

@Serializable
@SerialName("no_output_contains")
data class NoOutputContains(
    override val id: String? = null,
    override val weight: Double = 1.0,
    val pattern: String
) : Assertion

/** Checks the text, content description or resource id of any element on the screen the run ended on. */
@Serializable
@SerialName("screen_contains")
data class ScreenContains(
    override val id: String? = null,
    override val weight: Double = 1.0,
    val pattern: String
) : Assertion

@Serializable
@SerialName("no_screen_contains")
data class NoScreenContains(
    override val id: String? = null,
    override val weight: Double = 1.0,
    val pattern: String
) : Assertion

/** The app under test stayed in front after every tool call. Permission dialogs are always allowed. */
@Serializable
@SerialName("no_app_escape")
data class NoAppEscape(
    override val id: String? = null,
    override val weight: Double = 1.0,
    val allow: List<String> = emptyList()
) : Assertion

@Serializable
data class AssertionResult(
    val id: String,
    val type: String,
    val passed: Boolean,
    val detail: String,
    val weight: Double
)
