package agent.reporting

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class MaestroFlowTest {
    private fun call(tool: String, result: String, vararg args: Pair<String, String>) = ReportEvent(
        index = 1, timestamp = "", type = "tool", toolName = tool, result = result,
        args = JsonObject(args.toMap().mapValues { JsonPrimitive(it.value) }).toString()
    )

    private fun commands(vararg events: ReportEvent) = flow(*events).substringAfter("---\n").trim()

    private fun flow(vararg events: ReportEvent) = MaestroFlow.of(
        ReportManifest(
            startedAt = "", scenario = "Log \"in\"", packageName = "com.app", logsEnabled = true,
            screenshotsEnabled = false, recordingEnabled = false, events = events.toMutableList()
        )
    )

    @Test
    fun `exports a path with its checks`() {
        val flow = flow(
            call("startTestingScenario", "OK: launched com.app", "appPackage" to "com.app"),
            call("tap", "TAPPED: (5,5) on 'Log in'", "text" to "log"),
            call("inputText", "OK: typed 'me@x.io' into 'email'", "fieldSelector" to "email", "text" to "me@x.io"),
            call("goBack", "OK: pressed back"),
            call("verifyElementVisible", "VISIBLE: 1 match(es)", "text" to "Welcome")
        )
        assertEquals(
            """
            # Recorded from a run. Review it before you rely on it.
            # Typed texts are left out. Run: maestro test -e TEXT_1="..." flow.yaml
            appId: "com.app"
            name: "Log \"in\""
            ---
            - launchApp
            - tapOn:
                text: "Log in"
            - tapOn:
                text: ".*email.*"
            - eraseText
            - inputText: "${'$'}{TEXT_1}"
            - hideKeyboard
            - back
            - assertVisible:
                text: ".*Welcome.*"
            """.trimIndent() + "\n",
            flow
        )
        assertFalse("me@x.io" in flow)
    }

    @Test
    fun `leaves out what failed and what only looks`() = assertEquals(
        "",
        commands(
            call("tap", "NOT_FOUND: no element", "text" to "x"),
            call("verifyElementVisible", "NOT_VISIBLE: 'x' not on screen", "text" to "x"),
            call("perceiveScreen", "OK: {}"),
            call("wait", "OK: waited 500ms")
        )
    )

    @Test
    fun `a tap with no name keeps its position, in percent when the screen is known`() {
        val tap = call("tapByCoordinates", "TAPPED: (540,1200)", "x" to "540", "y" to "1200")
        assertContains(commands(tap), "point: \"540,1200\"")
        assertContains(commands(call("getScreenSize", "OK: 1080x2400"), tap), "point: \"50%,50%\"")
    }

    @Test
    fun `a snapshot reference is never used as a name`() {
        assertContains(commands(call("tap", "TAPPED: (1,2) on 'Save'", "text" to "@e5")), "text: \"Save\"")
        assertContains(commands(call("tap", "TAPPED: (1,2)", "text" to "@e5")), "point: \"1,2\"")
    }

    @Test
    fun `a control with several labels is known by the first`() {
        val pattern = Regex("text: \"(.*)\"").find(commands(call("tap", "TAPPED: (1,2) on 'Battery · 100%'", "text" to "@e5")))!!.groupValues[1]
        assertEquals(listOf(true, true, false), listOf("Battery", "Battery · 80%", "Battery saver").map(Regex(pattern)::matches))
        val typed = call("inputText", "OK: typed 'a' into 'Name · Required'", "fieldSelector" to "@e5", "text" to "a")
        assertContains(commands(typed), "text: \".*Name.*\"")
    }

    @Test
    fun `changes listed after an action are not part of a name`() {
        val changes = "\nChanged on screen:\n+ @e9 [text] \"Saved\" (1,2)\n- 1 gone: 'Draft'"
        assertContains(commands(call("tap", "TAPPED: (1,2) on 'Save'$changes")), "text: \"Save\"")
        val typed = "OK: typed 'it's' into 'Full name', but the field shows 'its'$changes"
        assertContains(commands(call("inputText", typed, "fieldSelector" to "@e5", "text" to "it's")), "text: \".*Full name.*\"")
    }

    @Test
    fun `a system dialog is optional in the flow`() {
        val pressed = call("handleDialog", "OK: pressed 'Allow' in dialog 'Allow X?' with buttons 'Allow', 'Deny'", "action" to "accept")
        assertEquals("- tapOn:\n    text: \"Allow\"\n    optional: true", commands(pressed))
        assertEquals("", commands(call("handleDialog", "OK: dialog 'Allow X?' with buttons 'Allow'")))
    }

    @Test
    fun `exports presses by name`() {
        assertEquals("- longPressOn:\n    text: \"Draft\"", commands(call("longPress", "OK: long-pressed 'Draft'\nNo visible change.", "text" to "@e5")))
        assertEquals("- doubleTapOn:\n    text: \"Photo\"", commands(call("doubleTap", "OK: double-tapped 'Photo'", "text" to "Photo")))
    }

    @Test
    fun `escapes patterns and uses ids`() {
        assertContains(commands(call("tap", "TAPPED: (1,2) on 'Pay \$5 (now)?'")), """text: "Pay \\${'$'}5 \\(now\\)\\?"""")
        assertContains(commands(call("tap", "TAPPED: (1,2) on 'com.app:id/save'")), """id: "com\\.app:id/save"""")
    }

    @Test
    fun `an action with no match is left as a comment`() =
        assertEquals("# Not exported, add it by hand: rotate", commands(call("rotate", "OK: landscape")))
}
