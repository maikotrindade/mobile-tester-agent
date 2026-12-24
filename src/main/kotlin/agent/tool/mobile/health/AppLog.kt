package agent.tool.mobile.health

import agent.tool.mobile.test.utils.AdbUtils

/** What the app under test itself wrote to the system log during the run. */
object AppLog {
    private const val MAX_LINES = 5000
    private val UID = Regex("""(?:appId|userId)=(\d+)""")

    /** The last [MAX_LINES] lines, in logcat's threadtime format. Null when there are none. */
    fun read(packageName: String): String? {
        val since = CrashMonitor.since ?: return null
        // By user id and not by process id, so the lines of a process that crashed are included.
        val uid = UID.find(AdbUtils.runAdb("shell", "dumpsys", "package", packageName))?.groupValues?.get(1) ?: return null
        val lines = AdbUtils.runAdb("logcat", "-d", "--uid=$uid", "-T", since).lines()
            .filter { it.isNotBlank() && !it.startsWith("--------- ") }
        return lines.takeLast(MAX_LINES).takeIf { it.isNotEmpty() }?.joinToString("\n", postfix = "\n")
    }
}
