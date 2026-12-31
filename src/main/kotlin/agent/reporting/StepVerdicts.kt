package agent.reporting

import agent.assertion.AssertionResult
import kotlinx.serialization.Serializable

/**
 * What was concluded about one step. MISSING means the agent's summary never mentioned the step,
 * DISPUTED that the agent passed it and [VerdictCheck] found no proof.
 */
@Serializable
data class StepVerdict(
    val step: Int, // 1-based
    val text: String,
    val verdict: Verdict,
    val reason: String = ""
)

@Serializable
enum class Verdict { PASS, FAIL, MISSING, DISPUTED }

object StepVerdicts {
    // Tolerates markdown emphasis, list markers and past tense: "- **Step 1:** PASSED - reason".
    private val LINE = Regex(
        """\bstep[ \t]*(\d+)\b[ \t:*_.\-–—]*(pass|fail)(?:ed)?\b[ \t:*_\-–—]*(.*)""",
        RegexOption.IGNORE_CASE
    )

    /** Reads the agent's closing summary. A step reported both ways counts as FAIL. */
    fun parse(summary: String, steps: List<String>): List<StepVerdict> {
        val found = LINE.findAll(summary).groupBy { it.groupValues[1].toIntOrNull() }
        return steps.mapIndexed { index, text ->
            val matches = found[index + 1].orEmpty()
            val match = matches.firstOrNull { it.isFail() } ?: matches.lastOrNull()
            StepVerdict(
                step = index + 1,
                text = text,
                verdict = when {
                    match == null -> Verdict.MISSING
                    match.isFail() -> Verdict.FAIL
                    else -> Verdict.PASS
                },
                reason = match?.groupValues?.get(3)?.trim().orEmpty()
            )
        }
    }

    /** @param disputes why a step is not proven, by its number */
    fun dispute(steps: List<StepVerdict>, disputes: Map<Int, String>): List<StepVerdict> = steps.map {
        val why = disputes[it.step]
        if (it.verdict != Verdict.PASS || why == null) it
        else it.copy(verdict = Verdict.DISPUTED, reason = "$why (the agent said: ${it.reason.ifBlank { "passed" }})")
    }

    /** The steps in the format of the agent's summary. Callers that look for PASS do not find it on a disputed step. */
    fun summary(steps: List<StepVerdict>) = steps.joinToString("\n") { "Step ${it.step}: ${it.verdict} — ${it.reason}" }

    private fun MatchResult.isFail() = groupValues[2].equals("fail", ignoreCase = true)
}

/** The answer to "did the test pass?", which a finished agent alone does not give. */
@Serializable
enum class Outcome {
    PASSED, FAILED, INCONCLUSIVE,

    /** A replay in which every step passed, but only because the agent took over. The app no longer follows the recording. */
    HEALED
}

fun outcomeOf(status: String, steps: List<StepVerdict>, assertions: List<AssertionResult> = emptyList()): Outcome = when {
    steps.any { it.verdict == Verdict.FAIL } -> Outcome.FAILED
    // An unfinished run never had the chance to meet its assertions, so they decide only a completed one.
    status == "completed" && assertions.any { !it.passed } -> Outcome.FAILED
    status == "completed" && steps.isNotEmpty() && steps.all { it.verdict == Verdict.PASS } -> Outcome.PASSED
    else -> Outcome.INCONCLUSIVE
}
