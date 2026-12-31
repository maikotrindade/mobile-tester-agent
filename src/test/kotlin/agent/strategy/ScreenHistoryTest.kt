package agent.strategy

import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.message.RequestMetaInfo
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScreenHistoryTest {
    private val screen = List(20) { "@e$it [button] \"Row $it\" (1,2)" }.joinToString("\n")
    private fun result(tool: String, text: String) =
        Message.User(listOf(MessagePart.Tool.Result(tool, tool, listOf(MessagePart.Text(text)))), RequestMetaInfo.Empty)

    private fun output(message: Message) = (message.parts.single() as MessagePart.Tool.Result).output

    @Test
    fun `shortens every screen but the last, and nothing else`() {
        val before = prompt("p") { system("s"); user("Steps") }.messages + listOf(
            result("tap", "TAPPED: (1,2) on 'Apps'\nChanged on screen:\n$screen"),
            result("verifyElementVisible", "VISIBLE: 1 match(es) for 'Apps'"),
            result("perceiveScreen", "OK: 20 element(s)\n$screen"),
            result("tap", "NOT_FOUND: no element")
        )
        val after = ScreenHistory.trim(before)
        assertEquals("TAPPED: (1,2) on 'Apps'", output(after[2]).lines().first())
        assertTrue("Row" !in output(after[2]))
        assertEquals(before.filterIndexed { i, _ -> i != 2 }, after.filterIndexed { i, _ -> i != 2 })
        assertEquals(after, ScreenHistory.trim(after))
    }

    @Test
    fun `keeps the JSON form of a result, and cuts a dump of one line`() {
        val json = ScreenHistory.shorten("perceiveScreen", "\"OK: 2 element(s)\\n${"x".repeat(300)}\"")!!
        assertTrue(json.startsWith("\"OK: 2 element(s)\\n[older") && json.endsWith("\""))
        assertTrue(ScreenHistory.shorten("getScreenDump", "<hierarchy>" + "<node/>".repeat(100))!!.length < 250)
        assertNull(ScreenHistory.shorten("goBack", "OK: pressed back\nNo visible change."))
        assertContains(ScreenHistory.shorten("goBack", "OK: pressed back\nChanged on screen:\n$screen")!!, "OK: pressed back")
    }
}
