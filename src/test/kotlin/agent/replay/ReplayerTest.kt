package agent.replay

import agent.tool.mobile.test.MobileTestTools
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class ReplayerTest {
    private val calls = mutableListOf<Map<String, String>>()

    private fun perform(action: ReplayAction, patienceMs: Long = 2_000, vararg answers: String): String = runBlocking {
        val left = answers.toMutableList()
        Replayer(patienceMs) { _, args ->
            calls += args
            if (left.size > 1) left.removeFirst() else left.first()
        }.perform(action)
    }

    @Test
    fun `waits for an element that is not there yet`() {
        val tap = ReplayAction("tap", mapOf("text" to "Save"))
        assertEquals("TAPPED: (1,2) on 'Save'", perform(tap, answers = arrayOf("NOT_FOUND: no element", "TAPPED: (1,2) on 'Save'")))
        assertEquals(2, calls.size)
    }

    @Test
    fun `gives up when it never comes, and does not repeat an action that failed`() {
        val tap = ReplayAction("tap", mapOf("text" to "Save"))
        assertEquals("NOT_FOUND: x", perform(tap, patienceMs = 0, answers = arrayOf("NOT_FOUND: x")))
        calls.clear()
        assertEquals("ERROR: tap failed", perform(tap, answers = arrayOf("ERROR: tap failed")))
        assertEquals(1, calls.size)
    }

    @Test
    fun `of several matches it takes the one nearest to the recorded tap`() {
        val ambiguous = """
            AMBIGUOUS: 2 matches for 'Buy' - retry with one of these positions:
            position=0 'Buy' at (500,300)
            position=1 'Buy' at (500,900)
        """.trimIndent()
        perform(ReplayAction("tap", mapOf("text" to "Buy"), near = 510 to 880), answers = arrayOf(ambiguous, "TAPPED: (500,900) on 'Buy'"))
        assertEquals("1", calls.last()["position"])
    }

    @Test
    fun `calls a tool with the text arguments of a report`() = runBlocking {
        val caller = ToolCaller(listOf(MobileTestTools()))
        assertEquals("OK: waited 60ms", caller.call("wait", mapOf("ms" to "60")))
        assertEquals("OK: waited 500ms", caller.call("wait", emptyMap()))
        assertEquals("ERROR: tap requires a non-empty 'text' selector", caller.call("tap", mapOf("position" to "0")))
        assertEquals("ERROR: there is no tool named fly", caller.call("fly", emptyMap()))
    }
}
