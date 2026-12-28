package agent.tool.mobile.test.utils

import kotlinx.serialization.Serializable

/** One line of `adb devices -l`. Only a device whose [state] is `device` can run tests. */
@Serializable
data class Device(val serial: String, val state: String, val model: String? = null) {
    val online: Boolean get() = state == "device"

    companion object {
        private val LINE = Regex("""(\S+)\s+(device|offline|unauthorized|authorizing|connecting|recovery|sideload|bootloader|no permissions)\b(.*)""")
        private val MODEL = Regex("""\bmodel:(\S+)""")

        /** The device a run uses: [wanted] when given, else an emulator, else the first one online. */
        fun choose(devices: List<Device>, wanted: String?): Device? {
            val online = devices.filter { it.online }
            if (wanted != null) return online.firstOrNull { it.serial == wanted }
            return online.firstOrNull { it.serial.startsWith("emulator") } ?: online.firstOrNull()
        }

        fun parse(output: String): List<Device> = output.lines().mapNotNull { line ->
            LINE.matchEntire(line.trim())?.destructured?.let { (serial, state, details) ->
                Device(serial, state, MODEL.find(details)?.groupValues?.get(1)?.replace('_', ' '))
            }
        }
    }
}
