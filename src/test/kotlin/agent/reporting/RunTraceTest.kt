package agent.reporting

import ai.koog.serialization.JSONObject
import ai.koog.serialization.JSONPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class RunTraceTest {

    @Test
    fun `tool call keeps plain text, without JSON quoting`() {
        val args = JSONObject(mapOf("text" to JSONPrimitive("Say \"hi\""), "position" to JSONPrimitive(2)))
        val call = ToolCall.of("tap", args, JSONPrimitive("TAPPED: (1,2)"))
        assertEquals(ToolCall("tap", mapOf("text" to "Say \"hi\"", "position" to "2"), "TAPPED: (1,2)"), call)
    }

    @Test
    fun `usage adds up, and derives a missing total`() {
        val usage = TokenUsage().plus(100, 20, 120).plus(50, 10, null).plus(null, null, null)
        assertEquals(TokenUsage(llmCalls = 3, inputTokens = 150, outputTokens = 30, totalTokens = 180), usage)
    }

    @Test
    fun `counts calls per tool`() {
        val trace = RunTrace()
        listOf("tap", "wait", "tap").forEach { trace.toolCalls.add(ToolCall(it, emptyMap(), "OK")) }
        assertEquals(mapOf("tap" to 2, "wait" to 1), trace.toolCounts())
    }
}
