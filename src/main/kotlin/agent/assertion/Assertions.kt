package agent.assertion

import agent.reporting.ToolCall
import java.util.regex.PatternSyntaxException

/** What the assertions are checked against. */
data class Evidence(
    val packageName: String,
    val toolCalls: List<ToolCall>,
    val totalTokens: Int,
    val finalOutput: String?,
    /** Every label on the final screen, or null when it was not or could not be read. */
    val screen: List<String>?,
    /** The app in front after each tool call. */
    val foreground: List<String>
)

object Assertions {
    private val PERMISSION_DIALOGS = setOf(
        "com.android.permissioncontroller", "com.google.android.permissioncontroller", "com.android.packageinstaller"
    )

    fun needScreen(assertions: List<Assertion>) = assertions.any { it is ScreenContains || it is NoScreenContains }

    fun needForeground(assertions: List<Assertion>) = assertions.any { it is NoAppEscape }

    /** Problems that make the list unusable, found before a run is started. */
    fun validate(assertions: List<Assertion>): List<String> {
        val problems = assertions.flatMapIndexed { index, assertion ->
            val name = nameOf(assertion, index)
            buildList {
                if (!assertion.weight.isFinite() || assertion.weight <= 0) add("weight must be positive")
                when (assertion) {
                    is ToolCalled -> addAll(problemsOf(assertion.call))
                    is NoToolCalled -> addAll(problemsOf(assertion.call))
                    is ToolCallSequence -> {
                        if (assertion.sequence.isEmpty()) add("sequence is empty")
                        assertion.sequence.forEach { addAll(problemsOf(it)) }
                    }
                    is ToolCallsAtMost -> if (assertion.max < 1) add("max must be positive")
                    is TokensAtMost -> if (assertion.max < 1) add("max must be positive")
                    is OutputContains -> addAll(problemsOf(assertion.pattern))
                    is NoOutputContains -> addAll(problemsOf(assertion.pattern))
                    is ScreenContains -> addAll(problemsOf(assertion.pattern))
                    is NoScreenContains -> addAll(problemsOf(assertion.pattern))
                    is NoAppEscape -> Unit
                }
            }.map { "Assertion '$name': $it" }
        }
        val duplicates = assertions.mapIndexed { i, a -> nameOf(a, i) }.groupingBy { it }.eachCount()
            .filterValues { it > 1 }.keys.map { "Assertion id '$it' is used more than once" }
        return problems + duplicates
    }

    fun evaluate(assertions: List<Assertion>, evidence: Evidence): List<AssertionResult> =
        assertions.mapIndexed { index, assertion ->
            val (passed, detail) = check(assertion, evidence)
            AssertionResult(nameOf(assertion, index), typeOf(assertion), passed, detail, assertion.weight)
        }

    /** Share of the total weight that passed, from 0 to 1, or null when nothing was asserted. */
    fun score(results: List<AssertionResult>): Double? =
        if (results.isEmpty()) null
        else results.filter { it.passed }.sumOf { it.weight } / results.sumOf { it.weight }

    private fun check(assertion: Assertion, evidence: Evidence): Pair<Boolean, String> = when (assertion) {
        is ToolCalled -> evidence.toolCalls.firstOrNull { assertion.call.matches(it) }
            ?.let { true to "found ${it.describe()}" }
            ?: (false to "no call matched ${assertion.call.describe()}")

        is NoToolCalled -> evidence.toolCalls.firstOrNull { assertion.call.matches(it) }
            ?.let { false to "unexpected ${it.describe()}" }
            ?: (true to "no call matched ${assertion.call.describe()}")

        is ToolCallSequence -> checkSequence(assertion.sequence, evidence.toolCalls)

        is ToolCallsAtMost -> atMost(evidence.toolCalls.size, assertion.max, "tool calls")
        is TokensAtMost -> atMost(evidence.totalTokens, assertion.max, "tokens")

        is OutputContains -> contains(assertion.pattern, evidence.finalOutput?.let(::listOf), "the final summary", true)
        is NoOutputContains -> contains(assertion.pattern, evidence.finalOutput?.let(::listOf), "the final summary", false)
        is ScreenContains -> contains(assertion.pattern, evidence.screen, "the final screen", true)
        is NoScreenContains -> contains(assertion.pattern, evidence.screen, "the final screen", false)

        is NoAppEscape -> {
            val allowed = PERMISSION_DIALOGS + assertion.allow + evidence.packageName
            val others = evidence.foreground.filter { it !in allowed }.distinct()
            when {
                evidence.foreground.isEmpty() -> false to "the app in front was never read"
                others.isEmpty() -> true to "the app stayed in front"
                else -> false to "left the app for ${others.joinToString()}"
            }
        }
    }

    /** Missing evidence fails both the positive and the negative check: nothing was proven. */
    private fun contains(pattern: String, texts: List<String>?, where: String, expected: Boolean): Pair<Boolean, String> {
        if (texts == null) return false to "$where could not be read"
        val match = texts.firstNotNullOfOrNull { Regex(pattern).find(it) }
        val detail = if (match != null) "'${match.value.take(80)}' is in $where" else "/$pattern/ is not in $where"
        return ((match != null) == expected) to detail
    }

    private fun atMost(actual: Int, max: Int, unit: String) = (actual <= max) to "$actual $unit, at most $max allowed"

    private fun checkSequence(sequence: List<CallMatcher>, calls: List<ToolCall>): Pair<Boolean, String> {
        var next = 0
        sequence.forEachIndexed { index, matcher ->
            val found = (next until calls.size).firstOrNull { matcher.matches(calls[it]) }
                ?: return false to "call ${index + 1} of ${sequence.size} is missing: ${matcher.describe()}"
            next = found + 1
        }
        return true to "all ${sequence.size} calls happened in order"
    }

    private fun CallMatcher.matches(call: ToolCall): Boolean =
        (tool == null || tool == call.name) &&
                (toolPattern == null || Regex(toolPattern).containsMatchIn(call.name)) &&
                argsMatch.all { (name, pattern) -> Regex(pattern).containsMatchIn(call.args[name].orEmpty()) } &&
                (resultPattern == null || Regex(resultPattern).containsMatchIn(call.result))

    private fun CallMatcher.describe() = buildString {
        append(tool ?: "/$toolPattern/")
        if (argsMatch.isNotEmpty()) append(argsMatch.entries.joinToString(", ", "(", ")") { "${it.key} ~ /${it.value}/" })
        if (resultPattern != null) append(" -> /$resultPattern/")
    }

    private fun ToolCall.describe() =
        "$name(${args.entries.joinToString { "${it.key}=${it.value.take(60)}" }}) -> ${result.take(80)}"

    private fun problemsOf(matcher: CallMatcher) = buildList {
        if ((matcher.tool == null) == (matcher.toolPattern == null)) add("set either tool or toolPattern")
        (listOfNotNull(matcher.toolPattern, matcher.resultPattern) + matcher.argsMatch.values)
            .forEach { addAll(problemsOf(it)) }
    }

    private fun problemsOf(pattern: String): List<String> =
        if (pattern.isEmpty()) listOf("pattern is empty")
        else when (val e = runCatching { Regex(pattern) }.exceptionOrNull()) {
            null -> emptyList()
            else -> listOf("invalid pattern /$pattern/: ${(e as? PatternSyntaxException)?.description ?: e.message}")
        }

    private fun nameOf(assertion: Assertion, index: Int) =
        assertion.id?.takeIf { it.isNotBlank() } ?: "${typeOf(assertion)}-${index + 1}"

    private fun typeOf(assertion: Assertion) = when (assertion) {
        is ToolCalled -> "tool_called"
        is NoToolCalled -> "no_tool_called"
        is ToolCallSequence -> "tool_call_sequence"
        is ToolCallsAtMost -> "tool_calls_at_most"
        is TokensAtMost -> "tokens_at_most"
        is OutputContains -> "output_contains"
        is NoOutputContains -> "no_output_contains"
        is ScreenContains -> "screen_contains"
        is NoScreenContains -> "no_screen_contains"
        is NoAppEscape -> "no_app_escape"
    }
}
