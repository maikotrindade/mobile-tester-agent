package agent.reporting

import agent.assertion.AssertionResult
import kotlin.test.Test
import kotlin.test.assertEquals

class StepVerdictsTest {

    @Test
    fun `reads one verdict per step`() {
        val verdicts = StepVerdicts.parse("Step 1: PASS — login shown\nStep 2: FAIL — no button", listOf("open", "tap"))
        assertEquals(
            listOf(
                StepVerdict(1, "open", Verdict.PASS, "login shown"),
                StepVerdict(2, "tap", Verdict.FAIL, "no button")
            ),
            verdicts
        )
    }

    @Test
    fun `tolerates markdown and past tense`() {
        val verdicts = StepVerdicts.parse("- **Step 1:** PASSED - done\n* Step 2: **FAILED** - timed out", listOf("a", "b"))
        assertEquals(listOf(Verdict.PASS, Verdict.FAIL), verdicts.map { it.verdict })
        assertEquals(listOf("done", "timed out"), verdicts.map { it.reason })
    }

    @Test
    fun `a step the summary skips is missing, and an extra one is ignored`() {
        val verdicts = StepVerdicts.parse("Step 2: PASS\nStep 9: FAIL", listOf("a", "b"))
        assertEquals(listOf(Verdict.MISSING, Verdict.PASS), verdicts.map { it.verdict })
    }

    @Test
    fun `a step reported both ways fails`() {
        val verdicts = StepVerdicts.parse("Step 1: FAIL — first try\nStep 1: PASS — later", listOf("a"))
        assertEquals(StepVerdict(1, "a", Verdict.FAIL, "first try"), verdicts.single())
    }

    @Test
    fun `only a completed run with every step passed is PASSED`() {
        val pass = StepVerdict(1, "a", Verdict.PASS)
        val fail = StepVerdict(2, "b", Verdict.FAIL)
        val missing = StepVerdict(2, "b", Verdict.MISSING)

        assertEquals(Outcome.PASSED, outcomeOf("completed", listOf(pass)))
        assertEquals(Outcome.FAILED, outcomeOf("completed", listOf(pass, fail)))
        assertEquals(Outcome.INCONCLUSIVE, outcomeOf("completed", listOf(pass, missing)))
        assertEquals(Outcome.INCONCLUSIVE, outcomeOf("stopped", listOf(pass)))
        assertEquals(Outcome.INCONCLUSIVE, outcomeOf("completed", emptyList()))
    }

    @Test
    fun `a failed assertion fails a completed run, whatever the agent says`() {
        val pass = StepVerdict(1, "a", Verdict.PASS)
        val broken = AssertionResult("x", "tool_called", false, "", 1.0)
        assertEquals(Outcome.FAILED, outcomeOf("completed", listOf(pass), listOf(broken)))
        assertEquals(Outcome.INCONCLUSIVE, outcomeOf("stopped", listOf(pass), listOf(broken)))
    }
}
