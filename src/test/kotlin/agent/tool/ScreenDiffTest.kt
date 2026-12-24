package agent.tool

import agent.tool.mobile.test.utils.ScreenDiff
import agent.tool.mobile.test.utils.ScreenRefs
import agent.tool.mobile.test.utils.ScreenSnapshot
import agent.tool.mobile.test.utils.UiHierarchy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScreenDiffTest {
    private val refs = ScreenRefs()

    private fun read(vararg nodes: String) =
        refs.update(ScreenSnapshot.of(UiHierarchy.parse("<hierarchy>${nodes.joinToString("")}</hierarchy>")!!))

    private fun text(value: String, top: Int) =
        """<node text="$value" class="android.widget.TextView" enabled="true" bounds="[0,$top][100,${top + 50}]"/>"""

    private fun field(value: String) =
        """<node text="$value" content-desc="Email" class="android.widget.EditText" enabled="true" bounds="[0,0][100,50]"/>"""

    @Test
    fun `lists new, changed and gone elements`() {
        val before = read(field(""), text("Hint", 100))
        val diff = ScreenDiff.between(before, read(field("a@b.c"), text("Looks good", 100)))
        assertEquals(
            "~ @e1 [input] \"Email\" value=\"a@b.c\" (50,25)\n+ @e3 [text] \"Looks good\" (50,125)\n- 1 gone: 'Hint'",
            diff.render(1000)
        )
    }

    @Test
    fun `an element that only moved is not a change`() {
        assertTrue(ScreenDiff.between(read(text("Total", 0)), read(text("Total", 300))).isEmpty)
    }

    @Test
    fun `a large change is cut and says so`() {
        val rows = (0 until 50).map { text("Row number $it", it * 60) }.toTypedArray()
        val out = ScreenDiff.between(emptyList(), read(*rows)).render(300)
        assertTrue(out.length < 400, out)
        assertTrue(out.contains("more changes"))
    }
}
