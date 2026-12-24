package agent.tool

import agent.tool.mobile.test.utils.TargetLookup
import agent.tool.mobile.test.utils.UiAutomatorUtils
import agent.tool.mobile.test.utils.UiHierarchy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class FindTargetTest {

    private fun screen(name: String) = UiHierarchy.parse(javaClass.getResource("/$name.xml")!!.readText())!!

    private fun find(screen: String, text: String, position: Int = -1) =
        UiAutomatorUtils.chooseTarget(screen(screen), text, "any", position)

    @Test
    fun `an icon inside a button is found`() {
        assertEquals("Search", assertIs<TargetLookup.Found>(find("feed", "Search")).match.value)
    }

    @Test
    fun `a button's label and icon count as one target`() {
        // "Create Post" names the button's text, the button's icon, and the bottom bar item.
        val problem = assertIs<TargetLookup.Problem>(find("create_post", "Create Post"))
        assertTrue(problem.message.startsWith("AMBIGUOUS: 2 matches"), problem.message)
    }

    @Test
    fun `a position from the list picks the match`() {
        val button = assertIs<TargetLookup.Found>(find("create_post", "Create Post", position = 0)).match
        val barItem = assertIs<TargetLookup.Found>(find("create_post", "Create Post", position = 1)).match
        assertTrue(button.node.cy < barItem.node.cy)
    }

    @Test
    fun `a pressable match wins over plain text`() {
        // "Alice Johnson" is a story label (plain text) and two links in the first post.
        val problem = assertIs<TargetLookup.Problem>(find("feed", "Alice Johnson"))
        assertTrue(problem.message.startsWith("AMBIGUOUS: 2 matches"), problem.message)
    }

    @Test
    fun `no match is NOT_FOUND`() {
        assertTrue(assertIs<TargetLookup.Problem>(find("feed", "Checkout")).message.startsWith("NOT_FOUND"))
    }
}
