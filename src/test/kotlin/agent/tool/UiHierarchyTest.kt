package agent.tool

import agent.tool.mobile.test.utils.UiHierarchy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UiHierarchyTest {

    private fun screen(vararg nodes: String) =
        UiHierarchy.parse("<?xml version='1.0'?><hierarchy rotation=\"0\">${nodes.joinToString("")}</hierarchy>")!!

    private fun node(text: String = "", id: String = "", bounds: String = "[0,0][100,50]") =
        """<node text="$text" resource-id="$id" content-desc="" class="android.widget.TextView" bounds="$bounds"/>"""

    @Test
    fun `reads escaped characters as they appear on screen`() {
        val found = UiHierarchy.find(screen(node(text = "Terms &amp; &quot;Conditions&quot;")), "Terms & \"Cond")
        assertEquals("Terms & \"Conditions\"", found.single().value)
    }

    @Test
    fun `a screen that shows the word Error is still readable`() {
        assertEquals(1, UiHierarchy.find(screen(node(text = "Error loading feed")), "Error loading").size)
    }

    @Test
    fun `a whole-value match hides partial ones`() {
        val found = UiHierarchy.find(screen(node(id = "app:id/home_button"), node(text = "Home")), "home")
        assertEquals("Home", found.single().value)
    }

    @Test
    fun `a resource id matches by its short name`() {
        val found = UiHierarchy.find(screen(node(id = "app:id/submit"), node(id = "app:id/submit_all")), "submit")
        assertEquals("app:id/submit", found.single().value)
    }

    @Test
    fun `selectorType limits the search`() {
        val nodes = screen(node(text = "Save", id = "app:id/other"))
        assertTrue(UiHierarchy.find(nodes, "Save", "resource-id").isEmpty())
        assertEquals(1, UiHierarchy.find(nodes, "Save", "text").size)
    }

    @Test
    fun `nodes without area are ignored`() {
        assertTrue(UiHierarchy.find(screen(node(text = "Hidden", bounds = "[0,0][0,0]")), "Hidden").isEmpty())
    }

    @Test
    fun `text that is not a hierarchy is unreadable, not empty`() {
        assertNull(UiHierarchy.parse("ERROR: could not get idle state."))
    }

    @Test
    fun `parses a real Compose screen`() {
        val nodes = UiHierarchy.parse(javaClass.getResource("/feed.xml")!!.readText())!!
        val like = UiHierarchy.find(nodes, "Like").single()
        assertTrue(nodes[like.node.parent].clickable)
    }
}
