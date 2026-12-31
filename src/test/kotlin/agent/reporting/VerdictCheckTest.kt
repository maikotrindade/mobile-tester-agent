package agent.reporting

import agent.model.Credentials
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VerdictCheckTest {
    private val claims = StepVerdicts.parse("Step 1: PASS — tapped\nStep 2: PASS — profile shown", listOf("Tap Login", "Verify Profile"))

    @Test
    fun `only a step with a clear answer is proven`() {
        assertEquals(emptyMap(), VerdictCheck.parse("**Step 1:** PROVEN — tapped\n- Step 2: proven", 2))
        assertEquals(mapOf(2 to "still on Login"), VerdictCheck.parse("Step 1: PROVEN\nStep 2: UNPROVEN — still on Login", 2))
        assertEquals(mapOf(1 to "the verdict check did not mention it"), VerdictCheck.parse("Step 2: PROVEN — ok", 2))
        assertEquals(setOf(1, 2), VerdictCheck.parse("Looks good to me!", 2).keys)
        assertEquals(setOf(1), VerdictCheck.parse("Step 1: PROVEN\nStep 1: UNPROVEN — no", 1).keys)
    }

    @Test
    fun `a disputed step is no pass, in the report or in the response`() {
        val steps = StepVerdicts.dispute(claims, mapOf(2 to "still on Login"))
        assertEquals(listOf(Verdict.PASS, Verdict.DISPUTED), steps.map { it.verdict })
        assertEquals("still on Login (the agent said: profile shown)", steps[1].reason)
        assertEquals(Outcome.INCONCLUSIVE, outcomeOf("completed", steps))

        val response = StepVerdicts.parse(StepVerdicts.summary(steps), listOf("Tap Login", "Verify Profile"))
        assertEquals(listOf(Verdict.PASS, Verdict.MISSING), response.map { it.verdict })
    }

    @Test
    fun `the brief holds claims, results and the screen, and long runs are cut`() {
        val calls = List(400) { ToolCall("perceiveScreen", emptyMap(), "OK: " + "x".repeat(5_000)) } + ToolCall("tap", mapOf("text" to "Login"), "TAPPED: Login")
        val brief = VerdictCheck.brief("Sign in", claims, calls, listOf("Profile", "Sam"))
        assertContains(brief, "Step 2. Verify Profile\n  claim: profile shown")
        assertContains(brief, "401. tap {text=Login} -> TAPPED: Login")
        assertContains(brief, "Final screen: Profile | Sam")
        assertTrue(brief.length < 90_000)
        assertContains(VerdictCheck.brief("Sign in", claims, calls, null), "Final screen: could not be read")
    }

    @Test
    fun `the brief holds no credential, also when the screen shortened it or changed its case`() {
        val credentials = Credentials(mapOf("login.user" to "samantha@example.com"))
        val calls = listOf(ToolCall("perceiveScreen", emptyMap(), "OK: 'samanth…' button, 'SAMANTHA@example.com' text"))
        val brief = VerdictCheck.brief("Sign in", claims, calls, listOf("x".repeat(7_990), "samantha@example.com"), credentials)
        assertFalse("samant" in brief.lowercase())
        assertContains(brief, "<login.user>")
    }
}
