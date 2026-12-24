package agent.tool.mobile.health

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CrashMonitorTest {
    private val app = "com.example.app"

    @Test
    fun `reads a JVM crash with its exception`() {
        val log = """
            12-24 10:00:01.000  4321  4321 E AndroidRuntime: FATAL EXCEPTION: main
            12-24 10:00:01.000  4321  4321 E AndroidRuntime: Process: com.example.app, PID: 4321
            12-24 10:00:01.000  4321  4321 E AndroidRuntime: java.lang.IllegalStateException: boom
            12-24 10:00:01.000  4321  4321 E AndroidRuntime: 	at com.example.app.Main.onCreate(Main.kt:10)
        """.trimIndent()
        assertEquals(
            listOf(AppProblem("crash", "crash-4321", "java.lang.IllegalStateException: boom")),
            CrashMonitor.parse(log, app)
        )
    }

    @Test
    fun `reads a native crash with its signal`() {
        val log = """
            12-24 10:00:01.000  99  99 F DEBUG   : pid: 77, tid: 80, name: worker  >>> com.example.app <<<
            12-24 10:00:01.000  99  99 F DEBUG   : uid: 10100
            12-24 10:00:01.000  99  99 F DEBUG   : signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0
        """.trimIndent()
        assertEquals(
            listOf(AppProblem("crash", "crash-77", "signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0")),
            CrashMonitor.parse(log, app)
        )
    }

    @Test
    fun `reads an ANR with its reason`() {
        val log = """
            12-24 10:00:05.123   600   700 E ActivityManager: ANR in com.example.app (com.example.app/.Main)
            12-24 10:00:05.123   600   700 E ActivityManager: PID: 4321
            12-24 10:00:05.123   600   700 E ActivityManager: Reason: Input dispatching timed out
        """.trimIndent()
        assertEquals(
            listOf(AppProblem("not_responding", "anr-12-24 10:00:05.123", "Input dispatching timed out")),
            CrashMonitor.parse(log, app)
        )
    }

    @Test
    fun `counts the same crash once across log buffers`() {
        val line = "12-24 10:00:01.000  4321  4321 E AndroidRuntime: Process: com.example.app, PID: 4321"
        assertEquals(1, CrashMonitor.parse("$line\n$line", app).size)
    }

    @Test
    fun `keeps named processes of the app and ignores other apps`() {
        fun crash(process: String, pid: Int) =
            "12-24 10:00:01.000  1  1 E AndroidRuntime: Process: $process, PID: $pid"
        val log = listOf(crash("com.example.app:sync", 1), crash("com.example.app.beta", 2), crash("com.other", 3))
        assertEquals(listOf("crash-1"), CrashMonitor.parse(log.joinToString("\n"), app).map { it.id })
    }

    @Test
    fun `finds nothing in an empty log or an adb error`() {
        assertTrue(CrashMonitor.parse("", app).isEmpty())
        assertTrue(CrashMonitor.parse("Error running adb logcat: not found", app).isEmpty())
    }
}
