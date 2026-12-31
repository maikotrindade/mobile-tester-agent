package agent.reporting

import agent.assertion.Assertion
import agent.assertion.AssertionResult
import agent.assertion.Assertions
import agent.assertion.Evidence
import agent.assertion.FinalScreen
import agent.exploration.Finding
import agent.model.MobileTesterConfig
import agent.model.RunOptions
import agent.tool.mobile.health.AppLog
import agent.tool.mobile.health.AppPerformance
import agent.tool.mobile.health.AppProblem
import agent.tool.mobile.health.CrashMonitor
import agent.tool.mobile.health.LoopGuard
import agent.tool.mobile.test.utils.AdbUtils
import agent.tool.mobile.test.utils.ScreenReader
import io.github.cdimascio.dotenv.dotenv
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
data class ReportEvent(
    val index: Int,
    val timestamp: String,
    val type: String, // "tool" | "screenshot" | "log" | "crash"
    val toolName: String? = null,
    val args: String? = null,
    val result: String? = null,
    val resultPrefix: String? = null,
    val screenshotPath: String? = null,
    val message: String? = null
)

@Serializable
data class ReportManifest(
    val runId: String = "",
    val startedAt: String,
    var endedAt: String? = null,
    val scenario: String,
    val packageName: String,
    val logsEnabled: Boolean,
    val screenshotsEnabled: Boolean,
    val recordingEnabled: Boolean,
    var status: String = "running",
    var outcome: Outcome? = null,
    var steps: List<StepVerdict> = emptyList(),
    var assertions: List<AssertionResult> = emptyList(),
    /** Weighted share of the assertions that passed, 0 to 1. */
    var score: Double? = null,
    var finalOutput: String? = null,
    var error: String? = null,
    val persona: String? = null,
    /** "scenario" follows given steps, "explore" looks for problems and has no steps or outcome, "replay" repeats a run. */
    val mode: String = "scenario",
    val findings: MutableList<Finding> = mutableListOf(),
    /** The run was cut short because its actions kept showing the same screens. */
    var stuck: Boolean = false,
    /** The step of a replay from which the agent took over. */
    var healedFrom: Int? = null,
    var model: String? = null,
    /** Model that checked the verdicts of the agent. */
    var verdictModel: String? = null,
    var durationMs: Long? = null,
    var usage: TokenUsage = TokenUsage(),
    var toolCalls: Map<String, Int> = emptyMap(),
    val videoChunks: MutableList<String> = mutableListOf(),
    /** File in the report folder with what the app logged. */
    var appLog: String? = null,
    var performance: AppPerformance? = null,
    val events: MutableList<ReportEvent> = mutableListOf(),
    val problems: MutableList<AppProblem> = mutableListOf()
)

object ReportRecorder {
    private const val APP_LOG = "app-log.txt"
    private val dotenv = dotenv()
    private val homePath: String = dotenv["HOME_PATH"]
        ?: error("HOME_PATH is not set")

    private val tsFmt = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault())
    private val isoFmt = DateTimeFormatter.ISO_INSTANT

    val store = RunStore(File("$homePath/reports/runs")).apply { closeInterrupted() }

    /** The run in progress, or else the last one, which may be from before a restart. */
    val latestDir: File? get() = if (manifest != null) rootDir else store.latestDir()

    /** The run started last by this process. */
    val runId: String get() = rootDir.name

    @Volatile private lateinit var rootDir: File
    private val manifestFile get() = File(rootDir, RunStore.MANIFEST)
    private val logFile get() = File(rootDir, "log.txt")
    private val screenshotsDir get() = File(rootDir, "screenshots")
    private val videoDir get() = File(rootDir, "video")

    @Volatile private var manifest: ReportManifest? = null
    private var trace = RunTrace()
    private var assertions: List<Assertion> = emptyList()
    private var disputes: Map<Int, String> = emptyMap()
    @Volatile private var redactor = Redactor()
    @Volatile private var eventCounter: Int = 0
    @Volatile private var screenshotCounter: Int = 0
    @Volatile private var videoChunker: VideoChunker? = null

    @Synchronized
    fun startRun(
        scenario: String,
        packageName: String,
        steps: List<String>,
        config: MobileTesterConfig,
        persona: String? = null,
        options: RunOptions = RunOptions(),
        mode: String = "scenario"
    ) {
        val now = Instant.now()
        rootDir = store.create(now)
        if (config.screenshotsEnabled) screenshotsDir.mkdirs()
        if (config.recordingEnabled) videoDir.mkdirs()

        trace = RunTrace()
        redactor = Redactor(options.masked)
        assertions = options.assertions
        disputes = emptyMap()
        eventCounter = 0
        screenshotCounter = 0
        manifest = ReportManifest(
            runId = rootDir.name,
            startedAt = isoFmt.format(now),
            scenario = scenario,
            packageName = packageName,
            steps = StepVerdicts.parse("", steps),
            persona = persona,
            mode = mode,
            logsEnabled = config.logsEnabled,
            screenshotsEnabled = config.screenshotsEnabled,
            recordingEnabled = config.recordingEnabled
        )
        flush()

        if (config.logsEnabled) {
            logFile.writeText("[${tsFmt.format(Instant.now())}] Run started — scenario=${redactor.redact(scenario)} package=$packageName\n")
        }

        if (config.recordingEnabled) {
            videoChunker = VideoChunker(videoDir) { chunk ->
                synchronized(this) {
                    manifest?.videoChunks?.add(chunk)
                    flush()
                }
            }.also { it.start() }
        }
    }

    @Synchronized
    fun recordLlmCall(model: String?, inputTokens: Int?, outputTokens: Int?, totalTokens: Int?) {
        val m = manifest ?: return
        trace.usage = trace.usage.plus(inputTokens, outputTokens, totalTokens)
        if (model != null) m.model = model
        m.usage = trace.usage
        flush()
    }

    @Synchronized
    fun recordHealing(step: Int) {
        manifest?.healedFrom = step
        flush()
    }

    /** Crashes and ANRs are kept even when logs are off: they are results, not logs. */
    @Synchronized
    fun recordProblems(problems: List<AppProblem>) {
        val m = manifest ?: return
        val fresh = problems.filter { it !in m.problems }
        if (fresh.isEmpty()) return
        val now = Instant.now()
        fresh.forEach { problem ->
            m.problems.add(problem)
            m.events.add(
                ReportEvent(
                    index = ++eventCounter,
                    timestamp = isoFmt.format(now),
                    type = "crash",
                    resultPrefix = "ERROR",
                    message = "${problem.kind}: ${problem.detail}"
                )
            )
            if (m.logsEnabled) logFile.appendText("[${tsFmt.format(now)}] App problem — ${problem.kind}: ${redactor.redact(problem.detail)}\n")
        }
        flush()
    }

    @Synchronized
    fun findings(): List<Finding> = manifest?.findings.orEmpty().toList()

    /** Returns the number of the finding, or null when no run is in progress. */
    @Synchronized
    fun addFinding(create: (Int) -> Finding): Int? {
        val m = manifest?.takeIf { it.endedAt == null } ?: return null
        val finding = create(m.findings.size + 1)
        m.findings.add(finding)
        if (m.logsEnabled) {
            logFile.appendText("[${tsFmt.format(Instant.now())}] Finding ${finding.number} — ${finding.severity}: ${redactor.redact(finding.title)}\n")
        }
        flush()
        return finding.number
    }

    /** The latest report, from disk when this process has not run anything yet. Null when there is none. */
    @Synchronized
    fun snapshot(): ReportManifest? = latestDir?.let { store.find(it.name) }

    @Synchronized
    fun recordToolCall(call: ToolCall) {
        val m = manifest ?: return
        trace.toolCalls.add(call)
        if (Assertions.needForeground(assertions)) AdbUtils.foregroundPackage()?.let(trace.foreground::add)
        m.toolCalls = trace.toolCounts()
        if (m.logsEnabled) logToolCall(m, redactor.redact(call))
        flush()
    }

    private fun logToolCall(m: ReportManifest, call: ToolCall) {
        val now = Instant.now()
        val args = JsonObject(call.args.mapValues { JsonPrimitive(it.value) }).toString()
        m.events.add(
            ReportEvent(
                index = ++eventCounter,
                timestamp = isoFmt.format(now),
                type = "tool",
                toolName = call.name,
                args = args,
                result = call.result,
                resultPrefix = call.result.trimStart().substringBefore(' ').trimEnd(':', ',')
            )
        )
        logFile.appendText(
            "[${tsFmt.format(now)}] Tool called: tool ${call.name}, args $args -> ${call.result.take(200)}\n"
        )
    }

    /** Returns the path of the screenshot in the report folder, or null when there is none. */
    @Synchronized
    fun captureScreenshot(label: String): String? {
        val m = manifest ?: return null
        if (!m.screenshotsEnabled) return null
        screenshotCounter++
        val padded = screenshotCounter.toString().padStart(4, '0')
        val safeLabel = label.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
        val remote = "/sdcard/report-screen-$padded.png"
        val capResult = AdbUtils.runAdb("shell", "screencap", "-p", remote)
        if (capResult.contains("Error", ignoreCase = true)) return null
        val localName = "screenshots/$padded-$safeLabel.png"
        val localFile = File(rootDir, localName)
        val pullResult = AdbUtils.runAdb("pull", remote, localFile.absolutePath)
        if (pullResult.contains("Error", ignoreCase = true) || !localFile.exists()) return null

        m.events.add(
            ReportEvent(
                index = ++eventCounter,
                timestamp = isoFmt.format(Instant.now()),
                type = "screenshot",
                screenshotPath = localName
            )
        )
        flush()
        return localName
    }

    /** The steps with what [summary] says about them, and the tool calls so far with secrets masked. */
    @Synchronized
    fun claims(summary: String): Pair<List<StepVerdict>, List<ToolCall>> =
        StepVerdicts.parse(summary, manifest?.steps.orEmpty().map { it.text }) to trace.toolCalls.map(redactor::redact)

    @Synchronized
    fun recordVerdictCheck(model: String, disputes: Map<Int, String>) {
        manifest?.verdictModel = model
        this.disputes = disputes
    }

    /** Closes the run. Only the first call counts, so a later, vaguer failure cannot hide the cause. */
    @Synchronized
    fun endRun(status: String, finalOutput: String? = null, error: String? = null) {
        val m = manifest ?: return
        if (m.endedAt != null) return
        ScreenReader.close() // the final screen is read with uiautomator, which needs the connection
        videoChunker?.stop()
        videoChunker = null
        recordProblems(CrashMonitor.all())
        m.performance = AppPerformance.read(m.packageName)
        m.stuck = LoopGuard.stopped
        m.status = status
        m.finalOutput = finalOutput
        m.error = error
        m.steps = StepVerdicts.dispute(StepVerdicts.parse(finalOutput.orEmpty(), m.steps.map { it.text }), disputes)
        m.assertions = checkAssertions(m, finalOutput)
        m.score = Assertions.score(m.assertions)
        m.outcome = if (m.mode == "explore") null else outcomeOf(status, m.steps, m.assertions)
            .let { if (it == Outcome.PASSED && m.healedFrom != null) Outcome.HEALED else it }
        val now = Instant.now()
        m.endedAt = isoFmt.format(now)
        m.durationMs = Duration.between(Instant.parse(m.startedAt), now).toMillis()
        if (m.logsEnabled) {
            AppLog.read(m.packageName)?.let {
                File(rootDir, APP_LOG).writeText(redactor.redact(it))
                m.appLog = APP_LOG
            }
            logFile.appendText("[${tsFmt.format(Instant.now())}] Run ended — status=$status outcome=${m.outcome}\n")
        }
        flush()
    }

    /** Works on the raw trace: masked values would hide what the assertions look for. */
    private fun checkAssertions(m: ReportManifest, finalOutput: String?): List<AssertionResult> {
        val evidence = Evidence(
            packageName = m.packageName,
            toolCalls = trace.toolCalls,
            totalTokens = trace.usage.totalTokens,
            finalOutput = finalOutput,
            screen = if (Assertions.needScreen(assertions)) FinalScreen.read() else null,
            foreground = trace.foreground
        )
        return Assertions.evaluate(assertions, evidence)
    }

    private fun flush() {
        val m = manifest ?: return
        manifestFile.writeText(RunStore.PRETTY.encodeToString(ReportManifest.serializer(), m.redacted()))
    }

    @Synchronized
    fun redact(text: String): String = redactor.redact(text)

    @Synchronized
    fun redact(call: ToolCall): ToolCall = redactor.redact(call)

    /** Applied on every write, so a value learned mid-run is also masked in what came before it. */
    private fun ReportManifest.redacted() = copy(
        scenario = redactor.redact(scenario),
        steps = steps.map { it.copy(text = redactor.redact(it.text), reason = redactor.redact(it.reason)) },
        assertions = assertions.map { it.copy(detail = redactor.redact(it.detail)) },
        finalOutput = finalOutput?.let(redactor::redact),
        error = error?.let(redactor::redact),
        findings = findings.map { it.mapText(redactor::redact) }.toMutableList(),
        problems = problems.map { it.copy(detail = redactor.redact(it.detail)) }.toMutableList(),
        events = events.map { event -> event.copy(message = event.message?.let(redactor::redact)) }.toMutableList()
    )
}
