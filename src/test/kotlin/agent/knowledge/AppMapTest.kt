package agent.knowledge

import agent.reporting.ReportEvent
import agent.reporting.ReportManifest
import kotlin.test.Test
import kotlin.test.assertEquals

class AppMapTest {
    private fun run(vararg calls: Pair<String, String>) = ReportManifest(
        startedAt = "", scenario = "s", packageName = "com.app", logsEnabled = true, screenshotsEnabled = false, recordingEnabled = false,
        events = calls.map { (tool, result) -> ReportEvent(1, "", "tool", tool, "{}", result) }.toMutableList()
    )

    private fun screen(vararg labels: String) = "\nChanged on screen:\n" +
            labels.joinToString("\n") { "+ @e1 [button] \"$it\" id=row (1,2)" } + "\n- 8 gone: 'x', 'y'"

    private val start = "startTestingScenario" to "OK: launched${screen("Display · Dark theme, fonts", "Sound", "Apps")}"
    private fun tap(name: String, vararg labels: String) = "tap" to "TAPPED: (1,2) on '$name'${screen(*labels)}"
    private val back = "goBack" to "OK: pressed back${screen("Display", "Sound", "Apps")}"

    @Test
    fun `follows taps and back from the start screen`() {
        val routes = AppMap.of(listOf(run(start, tap("Display · Dark theme, fonts", "Back", "Font size", "Rotate"), tap("Font size", "Small", "Big", "Back"), back, back, tap("Sound", "Volume", "Ring", "Media"))))
        assertEquals(
            """
            start > 'Display': shows 'Font size', 'Rotate'
            start > 'Display' > 'Font size': shows 'Small', 'Big'
            start > 'Sound': shows 'Volume', 'Ring', 'Media'
            """.trimIndent(), AppMap.render(routes)
        )
    }

    @Test
    fun `a switch, a failed tap and typing do not change the screen`() {
        val routes = AppMap.of(listOf(run(start,
            "tap" to "TAPPED: (1,2) on 'Wi-Fi'\nChanged on screen:\n~ @e3 [switch] \"Wi-Fi\" checked (1,2)",
            "tap" to "NOT_FOUND: no element", "inputText" to "OK: typed${screen("a", "b", "c")}",
            "typeSecret" to "OK: typed${screen("a", "b", "c")}", tap("Apps", "One", "Two", "Three"))))
        assertEquals(listOf(listOf("Apps")), routes.map { it.taps })
    }

    @Test
    fun `learns nothing once the way is unclear, or from masked names`() {
        val lost = run(start, "openLink" to "OK: opened${screen("a", "b", "c")}", tap("Apps", "One", "Two", "Three"))
        val masked = run(start, tap("<redacted>", "One", "Two", "Three"), tap("Two", "Four", "Five", "Six"))
        assertEquals(emptyList(), AppMap.of(listOf(lost, masked)))
    }

    @Test
    fun `the newest run wins`() {
        val routes = AppMap.of(listOf(run(start, tap("Apps", "New", "Two", "Three")), run(start, tap("Apps", "Old", "Two", "Three"))))
        assertEquals(listOf("New", "Two", "Three"), routes.single().labels)
    }
}
