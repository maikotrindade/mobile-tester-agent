package agent.assertion

import agent.reporting.ToolCall
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssertionsTest {
    private val evidence = Evidence(
        packageName = "com.app",
        toolCalls = listOf(
            ToolCall("startTestingScenario", mapOf("appPackage" to "com.app"), "OK: launched"),
            ToolCall("tap", mapOf("text" to "Login"), "NOT_FOUND: no element"),
            ToolCall("tap", mapOf("text" to "Sign in"), "TAPPED: (1,2)"),
            ToolCall("verifyElementVisible", mapOf("text" to "Home"), "VISIBLE: 1 match(es)")
        ),
        totalTokens = 900,
        finalOutput = "Step 1: PASS — signed in",
        screen = listOf("Home", "com.app:id/feed"),
        foreground = listOf("com.app", "com.google.android.permissioncontroller", "com.app")
    )

    private fun check(json: String, evidence: Evidence = this.evidence): AssertionResult {
        val assertions = Json.decodeFromString<List<Assertion>>("[$json]")
        assertEquals(emptyList(), Assertions.validate(assertions))
        return Assertions.evaluate(assertions, evidence).single()
    }

    private fun passes(json: String, evidence: Evidence = this.evidence) = check(json, evidence).passed

    @Test
    fun `tool_called matches name, arguments and result`() {
        assertTrue(passes("""{"type":"tool_called","tool":"tap","argsMatch":{"text":"^Sign in$"},"resultPattern":"^TAPPED"}"""))
        assertTrue(passes("""{"type":"tool_called","toolPattern":"^verify"}"""))
        assertTrue(passes("""{"type":"tool_called","tool":"tap","argsMatch":{"position":"^$"}}"""))
        assertTrue(!passes("""{"type":"tool_called","tool":"tap","argsMatch":{"text":"Login"},"resultPattern":"^TAPPED"}"""))
    }

    @Test
    fun `no_tool_called names the offending call`() {
        assertTrue(passes("""{"type":"no_tool_called","tool":"goBack"}"""))
        val failed = check("""{"id":"no-login","type":"no_tool_called","tool":"tap"}""")
        assertEquals(
            AssertionResult("no-login", "no_tool_called", false, "unexpected tap(text=Login) -> NOT_FOUND: no element", 1.0),
            failed
        )
    }

    @Test
    fun `tool_call_sequence allows gaps but not another order`() {
        assertTrue(passes("""{"type":"tool_call_sequence","sequence":[{"tool":"startTestingScenario"},{"tool":"tap"},{"tool":"verifyElementVisible"}]}"""))
        val failed = check("""{"type":"tool_call_sequence","sequence":[{"tool":"verifyElementVisible"},{"tool":"tap"}]}""")
        assertEquals("call 2 of 2 is missing: tap", failed.detail)
    }

    @Test
    fun `one call cannot satisfy two entries of a sequence`() {
        assertTrue(!passes("""{"type":"tool_call_sequence","sequence":[{"tool":"verifyElementVisible"},{"tool":"verifyElementVisible"}]}"""))
    }

    @Test
    fun `budgets include their limit`() {
        assertTrue(passes("""{"type":"tool_calls_at_most","max":4}"""))
        assertTrue(!passes("""{"type":"tool_calls_at_most","max":3}"""))
        assertTrue(passes("""{"type":"tokens_at_most","max":900}"""))
        assertTrue(!passes("""{"type":"tokens_at_most","max":899}"""))
    }

    @Test
    fun `text checks look at the summary and the screen`() {
        assertTrue(passes("""{"type":"output_contains","pattern":"(?i)SIGNED IN"}"""))
        assertTrue(passes("""{"type":"no_output_contains","pattern":"FAIL"}"""))
        assertTrue(passes("""{"type":"screen_contains","pattern":"^Home$"}"""))
        assertTrue(!passes("""{"type":"no_screen_contains","pattern":"feed"}"""))
    }

    @Test
    fun `missing evidence proves nothing, in either direction`() {
        val blind = evidence.copy(screen = null, finalOutput = null, foreground = emptyList())
        listOf("screen_contains", "no_screen_contains", "output_contains", "no_output_contains").forEach {
            assertTrue(!passes("""{"type":"$it","pattern":"x"}""", blind), it)
        }
        assertTrue(!passes("""{"type":"no_app_escape"}""", blind))
    }

    @Test
    fun `no_app_escape allows permission dialogs and listed apps`() {
        assertTrue(passes("""{"type":"no_app_escape"}"""))
        val left = evidence.copy(foreground = listOf("com.app", "com.android.chrome"))
        assertEquals("left the app for com.android.chrome", check("""{"type":"no_app_escape"}""", left).detail)
        assertTrue(passes("""{"type":"no_app_escape","allow":["com.android.chrome"]}""", left))
    }

    @Test
    fun `score follows the weights`() {
        fun result(passed: Boolean, weight: Double) = AssertionResult("a", "t", passed, "", weight)
        assertEquals(0.75, Assertions.score(listOf(result(true, 3.0), result(false, 1.0))))
        assertNull(Assertions.score(emptyList()))
    }

    @Test
    fun `validation catches what would only fail after the run`() {
        val problems = Assertions.validate(
            listOf(
                ToolCalled(id = "a"),
                ToolCalled(id = "a", tool = "tap", toolPattern = "tap"),
                OutputContains(id = "b", pattern = "("),
                ToolCallsAtMost(max = 0, weight = -1.0),
                ToolCallSequence(sequence = emptyList())
            )
        )
        assertEquals(
            listOf(
                "Assertion 'a': set either tool or toolPattern",
                "Assertion 'a': set either tool or toolPattern",
                "Assertion 'b': invalid pattern /(/: Unclosed group",
                "Assertion 'tool_calls_at_most-4': weight must be positive",
                "Assertion 'tool_calls_at_most-4': max must be positive",
                "Assertion 'tool_call_sequence-5': sequence is empty",
                "Assertion id 'a' is used more than once"
            ),
            problems
        )
    }

    @Test
    fun `reads every label of a screen dump`() {
        val xml = """<?xml version='1.0'?><hierarchy><node text="Error &amp; more" content-desc="" resource-id="com.app:id/msg"><node text="" content-desc="Close" resource-id=""/></node></hierarchy>"""
        assertEquals(listOf("Error & more", "com.app:id/msg", "Close"), FinalScreen.parse(xml))
        assertEquals(null, FinalScreen.parse("cat: no such file"))
    }
}
