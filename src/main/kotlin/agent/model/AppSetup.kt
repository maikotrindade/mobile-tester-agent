package agent.model

import agent.tool.mobile.test.utils.AdbUtils
import kotlinx.serialization.Serializable

/** The state the app under test starts from. */
@Serializable
data class AppSetup(
    /** Erases the app's data, so the run starts as on a fresh install. This also resets its permissions. */
    val clearData: Boolean = false,
    /** Runtime permissions to grant, such as `android.permission.CAMERA`. */
    val grantPermissions: List<String> = emptyList()
) {
    /** Returns why the app could not be set up, or null when it is ready. */
    fun apply(packageName: String, adb: (List<String>) -> String = { AdbUtils.runAdb(*it.toTypedArray()) }): String? {
        if (clearData) {
            val output = adb(listOf("shell", "pm", "clear", packageName))
            if (output != "Success") return "could not clear the data of $packageName: $output"
        }
        for (permission in grantPermissions) {
            // `pm grant` prints nothing when it works.
            val output = adb(listOf("shell", "pm", "grant", packageName, permission))
            if (output.isNotEmpty()) return "could not grant $permission: ${output.lineSequence().first { it.isNotBlank() }}"
        }
        return null
    }

    companion object {
        /** The name ends up in an `adb shell` command. */
        val PERMISSION = Regex("""[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+""")
    }
}
