package agent.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppSetupTest {
    private val sent = mutableListOf<String>()
    private fun adb(vararg replies: String): (List<String>) -> String {
        val queue = ArrayDeque(replies.toList())
        return { sent += it.joinToString(" "); queue.removeFirst() }
    }

    @Test
    fun `clears data before granting, because clearing resets permissions`() {
        val setup = AppSetup(clearData = true, grantPermissions = listOf("android.permission.CAMERA"))
        assertNull(setup.apply("com.app", adb("Success", "")))
        assertEquals(
            listOf("shell pm clear com.app", "shell pm grant com.app android.permission.CAMERA"), sent
        )
    }

    @Test
    fun `touches nothing by default`() {
        assertNull(AppSetup().apply("com.app", adb()))
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `stops at the first failure and says why`() {
        val setup = AppSetup(clearData = true, grantPermissions = listOf("android.permission.CAMERA"))
        assertEquals("could not clear the data of com.app: Failed", setup.apply("com.app", adb("Failed")))
        assertEquals(1, sent.size)
        assertEquals(
            "could not grant android.permission.CAMERA: Exception occurred while executing 'grant':",
            setup.apply("com.app", adb("Success", "\nException occurred while executing 'grant':\n  at x"))
        )
    }
}
