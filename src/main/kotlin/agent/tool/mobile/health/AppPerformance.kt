package agent.tool.mobile.health

import agent.tool.mobile.test.utils.AdbUtils
import kotlinx.serialization.Serializable

/**
 * How smoothly the app drew its frames, and its memory at the end of the run.
 * Android counts frames per process, and startTestingScenario starts the app fresh, so this covers the run.
 */
@Serializable
data class AppPerformance(
    val frames: Int,
    val jankyFrames: Int,
    val frameP90Ms: Int,
    val frameP95Ms: Int,
    val memoryMb: Int? = null
) {
    companion object {
        private val PSS = Regex("""TOTAL(?: PSS:)?\s+(\d+)""")

        /** Null when the app is not running any more, or drew nothing. */
        fun read(packageName: String): AppPerformance? = parse(
            AdbUtils.runAdb("shell", "dumpsys", "gfxinfo", packageName),
            AdbUtils.runAdb("shell", "dumpsys", "meminfo", packageName)
        )

        fun parse(gfxinfo: String, meminfo: String): AppPerformance? {
            fun number(label: String) = Regex("""^$label: (\d+)""", RegexOption.MULTILINE).find(gfxinfo)?.groupValues?.get(1)?.toInt()
            val frames = number("Total frames rendered")?.takeIf { it > 0 } ?: return null
            return AppPerformance(
                frames = frames,
                jankyFrames = number("Janky frames") ?: return null,
                frameP90Ms = number("90th percentile") ?: return null,
                frameP95Ms = number("95th percentile") ?: return null,
                memoryMb = PSS.find(meminfo)?.groupValues?.get(1)?.toInt()?.div(1024)
            )
        }
    }
}
