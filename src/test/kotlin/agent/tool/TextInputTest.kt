package agent.tool

import agent.tool.mobile.test.utils.TextInput
import agent.tool.mobile.test.utils.UiHierarchy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextInputTest {
    private fun field(text: String, password: Boolean = false) = UiHierarchy.parse(
        """<hierarchy><node text="$text" password="$password" class="android.widget.EditText" focused="true" bounds="[0,0][9,9]"/></hierarchy>"""
    )!!.single()

    @Test
    fun `shell characters are quoted`() {
        assertEquals("input text 'a & b; \$HOME \"x\"'", TextInput.typeCommand("a & b; \$HOME \"x\""))
        assertEquals("input text 'it'\\''s'", TextInput.typeCommand("it's"))
    }

    @Test
    fun `a literal percent-s is not turned into a space`() {
        assertEquals("input text '100%'; input text 'sure'", TextInput.typeCommand("100%sure"))
    }

    @Test
    fun `old text is deleted on both sides of the cursor`() {
        assertEquals("", TextInput.clearCommand(""))
        assertEquals("input keyevent 67 67 112 112; ", TextInput.clearCommand("ab"))
    }

    @Test
    fun `reports what the field shows`() {
        assertEquals("OK: typed 'abc' into 'Name'", TextInput.describe("Name", "abc", field("abc")))
        assertEquals("OK: typed 'abc' into 'Name', but the field shows 'ab'", TextInput.describe("Name", "abc", field("ab")))
        assertEquals("OK: typed 'abc' into 'Pin' (password field)", TextInput.describe("Pin", "abc", field("•••", password = true)))
        assertTrue(TextInput.describe("Name", "abc", field("")).startsWith("ERROR"))
    }

    @Test
    fun `compares with the real text, because a screen dump may change characters`() {
        assertEquals("OK: typed 'Zoë 🎉' into 'Name'", TextInput.describe("Name", "Zoë 🎉", field("Zoë ."), shown = "Zoë 🎉"))
        assertEquals("OK: typed 'a\nb' into 'Name', but the field shows 'a b'", TextInput.describe("Name", "a\nb", field("a b"), shown = "a b"))
    }
}
