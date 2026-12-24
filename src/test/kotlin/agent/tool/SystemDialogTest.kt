package agent.tool

import agent.tool.mobile.test.SystemDialog
import agent.tool.mobile.test.utils.UiHierarchy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SystemDialogTest {
    private fun fixture(name: String) = UiHierarchy.parse(javaClass.getResource("/$name.xml")!!.readText())!!

    private fun alert(vararg buttons: Pair<String, String>) = UiHierarchy.parse(
        """<hierarchy><node bounds="[0,0][900,900]"><node text="App isn't responding" bounds="[0,0][900,90]"/>""" +
                buttons.joinToString("") { (id, text) -> """<node resource-id="$id" text="$text" clickable="true" bounds="[0,100][900,200]"/>""" } +
                "</node></hierarchy>"
    )!!

    @Test
    fun `reads a permission request and picks the narrowest lasting permission`() {
        val dialog = SystemDialog.find(fixture("permission"))!!
        assertEquals("Allow Camera to access this device’s location?", dialog.message.substringBefore("?") + "?")
        assertEquals("While using the app", dialog.accept?.text)
        assertEquals("Don’t allow", dialog.dismiss?.text)
    }

    @Test
    fun `waits or closes when the app does not respond`() {
        val dialog = SystemDialog.find(alert("android:id/aerr_close" to "Close app", "android:id/aerr_wait" to "Wait"))!!
        assertEquals("Wait", dialog.accept?.text)
        assertEquals("Close app", dialog.dismiss?.text)
    }

    @Test
    fun `a button of the app with a similar id is not a system dialog`() {
        assertNull(SystemDialog.find(alert("com.app:id/button1" to "OK")))
        assertNull(SystemDialog.find(fixture("feed")))
    }
}
