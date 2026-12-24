package agent.tool.mobile.test

import agent.tool.mobile.test.utils.AdbUtils
import agent.tool.mobile.test.utils.UiAutomatorUtils
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import kotlinx.coroutines.delay

/** Changes what the app runs in. Settings go back to what they were when the run ends. */
class DeviceTools : ToolSet {

    @Tool
    @LLMDescription(
        "Turn the device's network off or on, to test the app offline. Use only when a step asks for it, " +
                "and turn it on again when the steps go on online. It is put back when the run ends. " +
                "Returns 'OK: ...' with what changed on screen, or 'ERROR: ...'."
    )
    fun setNetwork(
        @LLMDescription("false to go offline, true to go online. Required.") online: Boolean
    ): String {
        // Airplane mode cuts the Wi-Fi connection that wireless debugging runs over.
        if (!online && AdbUtils.targetSerial.orEmpty().let { ':' in it || "_adb-tls" in it }) {
            return "ERROR: this device is connected over Wi-Fi, so going offline would end the test"
        }
        return DeviceSettings.airplaneMode(!online)?.let { "ERROR: $it" }
            ?: UiAutomatorUtils.withChanges("OK: the device is ${if (online) "online" else "offline"}")
    }

    @Tool
    @LLMDescription(
        "Rotate the screen, to test the layout or that the app keeps its state. It is put back when the run ends. " +
                "Returns 'OK: ...' with what changed on screen, or 'ERROR: ...'."
    )
    fun rotateScreen(
        @LLMDescription("'landscape' or 'portrait'. Required.") orientation: String = ""
    ): String {
        val wanted = orientation.trim().lowercase()
        if (wanted !in listOf("landscape", "portrait")) return "ERROR: orientation must be landscape or portrait"
        return DeviceSettings.rotate(landscape = wanted == "landscape")?.let { "ERROR: $it" }
            ?: UiAutomatorUtils.withChanges("OK: asked for $wanted. An app can refuse to rotate")
    }

    @Tool
    @LLMDescription(
        "Send the app to the background with the Home button, wait, and bring it back, to test that it keeps its state. " +
                "Returns 'OK: ...' with what is different on screen, or 'ERROR: ...'."
    )
    suspend fun backgroundApp(
        @LLMDescription("How long to stay in the background in ms (500..30000).") durationMs: Int = 2000
    ): String {
        val before = UiAutomatorUtils.lastScreen
        val packageName = AdbUtils.foregroundPackage() ?: return "ERROR: could not tell which app is open"
        val home = AdbUtils.runAdb("shell", "input", "keyevent", "3")
        if (home.contains("Error")) return "ERROR: home failed: $home"
        delay(durationMs.coerceIn(500, 30000).toLong())
        // Not with monkey, which also turns auto-rotate on.
        val activity = AdbUtils.runAdb(
            "shell", "cmd", "package", "resolve-activity", "--brief", "-c", "android.intent.category.LAUNCHER", packageName
        ).lines().last()
        val back = AdbUtils.runAdb(
            "shell", "am", "start", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-n", activity
        )
        if (back.contains("Error")) return "ERROR: could not bring $packageName back: $back"
        return "OK: $packageName was in the background and is back\n${UiAutomatorUtils.changesSince(before)}"
    }
}

/** Device settings a run may change. Remembers the first value of each one, for [restore]. */
object DeviceSettings {
    private val undo = LinkedHashMap<String, () -> Unit>()

    /** Returns null when the device did it, otherwise why not. */
    @Synchronized
    fun airplaneMode(on: Boolean): String? {
        val before = setting("global", "airplane_mode_on")
        if (before != "0" && before != "1") return "could not read the network state"
        undo.putIfAbsent("airplane") { switchAirplane(before == "1") }
        switchAirplane(on)
        return if (setting("global", "airplane_mode_on") == (if (on) "1" else "0")) null
        else "this device does not let a test switch the network"
    }

    @Synchronized
    fun rotate(landscape: Boolean): String? {
        val auto = setting("system", "accelerometer_rotation")
        val rotation = setting("system", "user_rotation")
        if (auto.toIntOrNull() == null) return "could not read the rotation"
        undo.putIfAbsent("rotation") {
            write("user_rotation", rotation.toIntOrNull() ?: 0)
            write("accelerometer_rotation", auto.toInt())
        }
        write("accelerometer_rotation", 0)
        write("user_rotation", if (landscape) 1 else 0)
        return null
    }

    /** Puts every changed setting back. Safe to call twice. */
    @Synchronized
    fun restore() {
        undo.values.forEach { it() }
        undo.clear()
    }

    private fun switchAirplane(on: Boolean) {
        AdbUtils.runAdb("shell", "cmd", "connectivity", "airplane-mode", if (on) "enable" else "disable")
    }

    private fun setting(space: String, key: String) = AdbUtils.runAdb("shell", "settings", "get", space, key)

    private fun write(key: String, value: Int) {
        AdbUtils.runAdb("shell", "settings", "put", "system", key, value.toString())
    }
}
