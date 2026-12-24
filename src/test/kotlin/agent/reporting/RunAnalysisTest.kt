package agent.reporting

import agent.assertion.AssertionResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RunAnalysisTest {
    private fun run(outcome: Outcome?, vararg steps: Pair<String, Verdict>) = manifest("id").apply {
        this.outcome = outcome
        this.steps = steps.mapIndexed { i, (text, verdict) -> StepVerdict(i + 1, text, verdict) }
    }

    @Test
    fun `finds the check that broke, even when steps moved`() {
        val before = run(Outcome.PASSED, "A" to Verdict.PASS, "B" to Verdict.PASS)
        val after = run(Outcome.FAILED, "A" to Verdict.PASS, "new" to Verdict.PASS, "B" to Verdict.FAIL)
        val result = compareRuns(before, after)
        assertTrue(result.regressed)
        assertEquals(
            listOf(CheckChange("Step: B", Verdict.PASS, Verdict.FAIL), CheckChange("Step: new", null, Verdict.PASS)),
            result.changes
        )
    }

    @Test
    fun `tells repeated steps apart and compares assertions`() {
        val before = run(Outcome.FAILED, "Next" to Verdict.PASS, "Next" to Verdict.FAIL)
        val after = run(Outcome.PASSED, "Next" to Verdict.PASS, "Next" to Verdict.PASS)
        before.assertions = listOf(AssertionResult("shown", "screen_contains", true, "", 1.0))
        after.assertions = listOf(AssertionResult("shown", "screen_contains", false, "", 1.0))
        val result = compareRuns(before, after)
        assertEquals(listOf("Step: Next (2)", "Assertion: shown"), result.changes.map { it.check })
        assertTrue(result.regressed)
    }

    @Test
    fun `removing a check is no regression`() {
        val result = compareRuns(run(Outcome.PASSED, "A" to Verdict.PASS, "B" to Verdict.PASS), run(Outcome.PASSED, "A" to Verdict.PASS))
        assertFalse(result.regressed)
    }

    @Test
    fun `reports cost differences`() {
        val before = run(Outcome.PASSED).apply { durationMs = 1000; usage = TokenUsage(totalTokens = 50); toolCalls = mapOf("tap" to 2, "wait" to 1) }
        val after = run(Outcome.PASSED).apply { usage = TokenUsage(totalTokens = 80); toolCalls = mapOf("tap" to 5, "wait" to 1) }
        val result = compareRuns(before, after)
        assertNull(result.durationMsDelta)
        assertEquals(30, result.totalTokensDelta)
        assertEquals(mapOf("tap" to 3), result.toolCallsDelta)
    }

    @Test
    fun `trend ignores runs in progress and counts flips`() {
        val newestFirst = listOf(null, Outcome.PASSED, Outcome.INCONCLUSIVE, Outcome.PASSED, Outcome.PASSED)
            .mapIndexed { i, outcome -> run(outcome).apply { durationMs = i * 100L }.summary() }
        val trend = trendOf(newestFirst)
        assertEquals(0.75, trend.passRate)
        assertEquals(2, trend.flips)
        assertEquals(200, trend.medianDurationMs)
        assertEquals(4, trend.runs.size)
        assertNull(trendOf(emptyList()).passRate)
    }
}
