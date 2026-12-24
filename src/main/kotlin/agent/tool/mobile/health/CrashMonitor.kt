package agent.tool.mobile.health

import agent.tool.mobile.test.utils.AdbUtils
import kotlinx.serialization.Serializable

/**
 * A failure of the app under test that Android itself logged.
 *
 * @property kind "crash" or "not_responding".
 * @property id tells two problems apart, and the same one read twice from the log.
 * @property detail the exception or signal line, when the log has one.
 */
@Serializable
data class AppProblem(val kind: String, val id: String, val detail: String)

/**
 * Reads crashes and ANRs of the app under test from logcat, so a run does not depend on the
 * model noticing that the app went away. Reads from the start time of the run and never clears the log.
 */
object CrashMonitor {
    private val JVM_CRASH = Regex("""AndroidRuntime: Process: ([\w.:]+), PID: (\d+)""")
    private val NATIVE_CRASH = Regex("""pid: (\d+), tid: .*>>> ([\w.:]+) <<<""")
    private val ANR = Regex("""^(\S+ \S+).*ANR in ([\w.:]+)""")
    private val DEVICE_TIME = Regex("""\d\d-\d\d \d\d:\d\d:\d\d\.\d{3}""")
    private const val MAX_DETAIL = 300

    private var appPackage: String = ""
    /** Device time when the run started, in logcat's format. */
    var since: String? = null
        private set
    private val found = LinkedHashMap<String, AppProblem>()

    /** Call once the device is connected, before the app is launched. */
    @Synchronized
    fun start(packageName: String) {
        appPackage = packageName
        found.clear()
        // The quotes are for the device shell, which would split the format on its space.
        since = AdbUtils.runAdb("shell", "date", "'+%m-%d %H:%M:%S.000'").takeIf { DEVICE_TIME.matches(it) }
    }

    /** Problems logged since the previous call. Empty when no run started or no device answers. */
    @Synchronized
    fun poll(): List<AppProblem> {
        val from = since ?: return emptyList()
        val log = AdbUtils.runAdb(
            "logcat", "-d", "-b", "crash,main,system", "-T", from,
            "AndroidRuntime:E", "DEBUG:F", "ActivityManager:E", "*:S"
        )
        return parse(log, appPackage).filter { found.putIfAbsent(it.id, it) == null }
    }

    /** Everything found in this run, after a last look at the log. */
    @Synchronized
    fun all(): List<AppProblem> {
        poll()
        return found.values.toList()
    }

    /** The problems of [packageName] and its `:named` processes in [log], in threadtime format. */
    fun parse(log: String, packageName: String): List<AppProblem> {
        if (packageName.isBlank()) return emptyList()
        fun mine(process: String) = process.substringBefore(':') == packageName
        val lines = log.lines()
        val problems = LinkedHashMap<String, AppProblem>()
        fun add(kind: String, id: String, detail: String) =
            problems.putIfAbsent(id, AppProblem(kind, id, detail.trim().take(MAX_DETAIL)))

        lines.forEachIndexed { i, line ->
            JVM_CRASH.find(line)?.let { m ->
                val (process, pid) = m.destructured
                if (mine(process)) add("crash", "crash-$pid", lines.getOrNull(i + 1).orEmpty().substringAfter("AndroidRuntime:", ""))
            }
            NATIVE_CRASH.find(line)?.let { m ->
                val (pid, process) = m.destructured
                val signal = lines.drop(i + 1).take(5).firstOrNull { "signal " in it }.orEmpty()
                if (mine(process)) add("crash", "crash-$pid", signal.substring(signal.indexOf("signal ").coerceAtLeast(0)))
            }
            ANR.find(line)?.let { m ->
                val (time, process) = m.destructured
                val reason = lines.drop(i + 1).take(4).firstOrNull { "Reason: " in it }.orEmpty()
                if (mine(process)) add("not_responding", "anr-$time", reason.substringAfter("Reason: ", ""))
            }
        }
        return problems.values.toList()
    }
}
