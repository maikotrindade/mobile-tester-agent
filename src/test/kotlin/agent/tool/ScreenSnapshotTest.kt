package agent.tool

import agent.tool.mobile.test.utils.ScreenRefs
import agent.tool.mobile.test.utils.ScreenSnapshot
import agent.tool.mobile.test.utils.UiHierarchy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ScreenSnapshotTest {

    private fun snapshot(xml: String) = ScreenSnapshot.of(UiHierarchy.parse(xml)!!)
    private fun file(name: String) = snapshot(javaClass.getResource("/$name.xml")!!.readText())
    private fun screen(vararg nodes: String) = snapshot("<hierarchy>${nodes.joinToString("")}</hierarchy>")

    private fun node(text: String, top: Int, cls: String = "TextView", more: String = "", inner: String = "") =
        """<node text="$text" class="android.widget.$cls" enabled="true" $more bounds="[0,$top][100,${top + 50}]">$inner</node>"""

    @Test
    fun `a Compose button is one line with the label of its icon`() {
        val search = file("feed").single { it.label == "Search" }
        assertEquals("button", search.role)
        assertTrue(search.node.clickable)
    }

    @Test
    fun `an input is named by its label and keeps its value apart`() {
        val input = file("create_post").single { it.role == "input" }
        assertEquals("Description", input.label)
        assertEquals("", input.value)
    }

    @Test
    fun `an element without a label is named by its id, then by its ref`() {
        val input = node("typed", 0, "EditText", "resource-id=\"com.app:id/search\"")
        assertEquals("com.app:id/search", screen(input).single().name)
        assertEquals("@e0", screen(node("typed", 0, "EditText")).single().name)
        assertEquals("Save", screen(node("Save", 0, more = "resource-id=\"com.app:id/save\"")).single().name)
    }

    @Test
    fun `states are listed`() {
        val line = screen(node("Wi-Fi", 0, "Switch", """clickable="true" checkable="true" checked="true"""")).single()
        assertEquals("@e0 [switch] \"Wi-Fi\" checked (50,25)", line.describe())
    }

    @Test
    fun `a control inside a row keeps its own line`() {
        val row = node("", 0, "FrameLayout", "clickable=\"true\"", node("Ada", 0) + node("Call", 0, "Button", "clickable=\"true\""))
        assertEquals(listOf("Ada", "Call"), screen(row).map { it.label })
    }

    @Test
    fun `refs survive a change elsewhere on the screen`() {
        val refs = ScreenRefs()
        val save = refs.update(screen(node("Save", 0), node("Old", 100))).first()
        val after = refs.update(screen(node("Banner", 0), node("Save", 60)))
        assertEquals(save.ref, after.single { it.label == "Save" }.ref)
    }

    @Test
    fun `a ref is never reused`() {
        val refs = ScreenRefs()
        val old = refs.update(screen(node("Old", 0))).single().ref
        assertNotEquals(old, refs.update(screen(node("New", 0))).single().ref)
        assertFalse(refs.update(screen(node("Old", 0))).any { it.ref == old })
    }

    @Test
    fun `equal rows that moved get new refs`() {
        val refs = ScreenRefs()
        val before = refs.update(screen(node("Like", 0), node("Like", 100))).map { it.ref }
        val after = refs.update(screen(node("Like", 30), node("Like", 130))).map { it.ref }
        assertTrue(before.intersect(after.toSet()).isEmpty())
    }

    @Test
    fun `a long list is cut and says so`() {
        val text = ScreenSnapshot.render(file("feed"), maxChars = 300)
        assertTrue(text.length < 450)
        assertTrue(text.contains("more not listed"))
    }
}
