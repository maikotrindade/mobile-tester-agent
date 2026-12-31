package agent.replay

import agent.reporting.ReportEvent
import agent.reporting.ReportManifest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class ReplayPlanTest {
    private fun call(tool: String, result: String, vararg args: Pair<String, String>) = ReportEvent(
        index = 1, timestamp = "", type = "tool", toolName = tool, result = result,
        args = JsonObject(args.toMap().mapValues { JsonPrimitive(it.value) }).toString()
    )

    private fun report(vararg events: ReportEvent) = ReportManifest(
        startedAt = "", scenario = "s", packageName = "com.app", logsEnabled = true,
        screenshotsEnabled = false, recordingEnabled = false, events = events.toMutableList()
    )

    private fun plan(vararg events: ReportEvent, values: List<String> = emptyList()) = ReplayPlan.of(report(*events), values)

    @Test
    fun `keeps what worked and drops what failed or only looked`() {
        val tools = plan(
            call("startTestingScenario", "OK: launched com.app", "appPackage" to "com.app"),
            call("perceiveScreen", "OK: 3 element(s)"),
            call("tap", "NOT_FOUND: no element", "text" to "x"),
            call("handleDialog", "OK: dialog 'Allow?' with buttons 'Allow'", "action" to "read"),
            call("verifyElementVisible", "VISIBLE: 1 match(es) for 'Home'", "text" to "Home")
        ).map { it.tool }
        assertEquals(listOf("startTestingScenario", "verifyElementVisible"), tools)
    }

    @Test
    fun `a ref becomes the first label of its element`() {
        val tap = plan(call("tap", "TAPPED: (540,1669) on 'Battery · 100%'\nNo visible change.", "text" to "@e14", "position" to "0")).single()
        assertEquals(ReplayAction("tap", mapOf("text" to "Battery"), near = 540 to 1669), tap)

        val typed = plan(call("inputText", "OK: typed 'a' into 'Name · Required'", "fieldSelector" to "@e1", "text" to "a")).single()
        assertEquals(mapOf("fieldSelector" to "Name", "text" to "a"), typed.args)

        val drag = plan(call("drag", "OK: dragged 'A' onto 'B'", "from" to "@e1", "to" to "@e2")).single()
        assertEquals(mapOf("from" to "A", "to" to "B"), drag.args)

        val state = plan(call("verifyElementState", "OK: 'Wi-Fi · Home' is checked", "text" to "@e3", "state" to "checked")).single()
        assertEquals(mapOf("text" to "Wi-Fi", "state" to "checked"), state.args)
    }

    @Test
    fun `an element with no name is tapped by position, and cannot be pressed another way`() {
        val tap = plan(call("tap", "TAPPED: (10,20) on '@e5'", "text" to "@e5")).single()
        assertEquals(ReplayAction("tapByCoordinates", mapOf("x" to "10", "y" to "20")), tap)
        assertFailsWith<ReplayException> { plan(call("longPress", "OK: long-pressed '@e5'", "text" to "@e5")) }
    }

    @Test
    fun `masked values are filled in order, and never described`() {
        val events = arrayOf(
            call("inputText", "OK: typed '<redacted>' into 'PIN'", "fieldSelector" to "PIN", "text" to "<redacted>"),
            call("openLink", "OK: opened x", "url" to "app://x?<redacted>")
        )
        val plan = plan(*events, values = listOf("1234", "app://x?t=1"))
        assertEquals(listOf("1234", "app://x?t=1"), listOf(plan[0].args["text"], plan[1].args["url"]))
        assertFalse("1234" in plan[0].describe())
        assertContains(assertFailsWith<ReplayException> { plan(*events) }.message.orEmpty(), "masks 2 value(s), and 0 were sent")
    }

    @Test
    fun `a check that needs a model is refused, not left out`() {
        val error = assertFailsWith<ReplayException> {
            plan(call("goBack", "OK: pressed back"), call("askScreen", "OK: The line goes up.", "question" to "Up or down?"))
        }
        assertContains(error.message.orEmpty(), "askScreen")
    }

    @Test
    fun `a report without actions cannot be replayed`() {
        assertFailsWith<ReplayException> { plan() }
    }
}
