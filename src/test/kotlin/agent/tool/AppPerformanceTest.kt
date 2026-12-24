package agent.tool

import agent.tool.mobile.health.AppPerformance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppPerformanceTest {
    private val gfxinfo = """
        |** Graphics info for pid 16317 [com.app] **
        |
        |Total frames rendered: 213
        |Janky frames: 122 (57.28%)
        |Janky frames (legacy): 172 (80.75%)
        |50th percentile: 32ms
        |90th percentile: 105ms
        |95th percentile: 200ms
        |90th gpu percentile: 4950ms
    """.trimMargin()

    @Test
    fun `reads frames and memory`() = assertEquals(
        AppPerformance(frames = 213, jankyFrames = 122, frameP90Ms = 105, frameP95Ms = 200, memoryMb = 102),
        AppPerformance.parse(gfxinfo, "        TOTAL   105155    55728\n   TOTAL PSS:   105155   TOTAL RSS:   206388")
    )

    @Test
    fun `an app that is not running has no numbers`() {
        assertNull(AppPerformance.parse("No process found for: com.app", "No process found for: com.app"))
        assertNull(AppPerformance.parse("Total frames rendered: 0\nJanky frames: 0 (0.00%)", ""))
    }
}
