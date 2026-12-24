package agent.tool.mobile.health

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AccessibilityAuditTest {
    // 320 dpi: 1 dp is 2 px, so the 48 dp minimum is 96 px.
    private fun audit(nodes: String) = AccessibilityAudit.audit(
        assertNotNull(UiTree.parse("<hierarchy>$nodes</hierarchy>")), densityDpi = 320, screenWidth = 1000, screenHeight = 2000
    ).map { it.rule to it.name }

    private fun node(bounds: String, attributes: String = "", children: String = "") =
        """<node clickable="true" enabled="true" bounds="$bounds" $attributes>$children</node>"""

    @Test
    fun `flags a control with no name`() =
        assertEquals(listOf("no_name" to ""), audit(node("[100,100][300,300]")))

    @Test
    fun `a name may come from the description or from a child`() {
        assertEquals(emptyList(), audit(node("[100,100][300,300]", """content-desc="Menu"""")))
        assertEquals(emptyList(), audit(node("[100,100][300,300]", children = """<node text="Save" bounds="[100,100][200,200]"/>""")))
    }

    @Test
    fun `flags a target under 48 dp and accepts one of exactly 48 dp`() {
        assertEquals(listOf("small_target" to "Help"), audit(node("[100,100][300,194]", """text="Help"""")))
        assertEquals(emptyList(), audit(node("[100,100][300,196]", """text="Help"""")))
    }

    @Test
    fun `skips a target cut by a scrolling list or by the screen`() {
        val row = node("[100,460][900,500]", """text="Row"""")
        assertEquals(emptyList(), audit("""<node scrollable="true" bounds="[0,100][1000,500]">$row</node>"""))
        assertEquals(emptyList(), audit(node("[100,1960][900,2000]", """text="Row"""")))
    }

    @Test
    fun `ignores disabled controls, large containers and system bars`() {
        assertEquals(emptyList(), audit("""<node clickable="true" enabled="false" bounds="[1,1][9,9]"/>"""))
        assertEquals(emptyList(), audit(node("[0,0][1000,2000]")))
        assertEquals(emptyList(), audit(node("[100,100][120,120]", """package="com.android.systemui"""")))
    }

    @Test
    fun `refuses broken XML and doctypes`() {
        assertNull(UiTree.parse("not xml"))
        assertNull(UiTree.parse("""<!DOCTYPE x [<!ENTITY a "b">]><hierarchy>&a;</hierarchy>"""))
    }
}
