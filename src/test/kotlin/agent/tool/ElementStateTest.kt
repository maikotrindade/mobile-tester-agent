package agent.tool

import agent.tool.mobile.test.ElementState
import agent.tool.mobile.test.StateTools
import agent.tool.mobile.test.utils.UiHierarchy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ElementStateTest {
    private fun states(xml: String, text: String): List<String> {
        val nodes = UiHierarchy.parse("<hierarchy>$xml</hierarchy>")!!
        return ElementState.of(nodes, nodes.first { it.text == text })
    }

    @Test
    fun `the label of a row has the state of the row's only switch`() = assertEquals(
        listOf("checked", "unselected", "enabled"),
        states(
            """<node clickable="true" enabled="true"><node text="Wi-Fi" enabled="true"/><node checkable="true" checked="true" enabled="true"/></node>""",
            "Wi-Fi"
        )
    )

    @Test
    fun `two switches in one row are not guessed`() = assertEquals(
        listOf("unselected", "enabled"),
        states(
            """<node clickable="true" enabled="true"><node text="Alerts" enabled="true"/><node checkable="true" checked="true"/><node checkable="true"/></node>""",
            "Alerts"
        )
    )

    @Test
    fun `a label inside a disabled button is disabled`() = assertEquals(
        listOf("unselected", "disabled"),
        states("""<node clickable="true" enabled="false"><node text="Pay" enabled="true"/></node>""", "Pay")
    )

    @Test
    fun `bad input is refused before touching the device`() {
        assertTrue(StateTools().verifyElementState("Wi-Fi", "on").startsWith("ERROR: state must be"))
        assertTrue(StateTools().openLink("orders/42").startsWith("ERROR"))
        assertTrue(StateTools().openLink("app://x", "com.a; reboot").startsWith("ERROR"))
    }
}
