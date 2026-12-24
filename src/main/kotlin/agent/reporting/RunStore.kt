package agent.reporting

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** One line of the run history. */
@Serializable
data class RunSummary(
    val runId: String,
    val startedAt: String,
    val mode: String,
    val scenario: String,
    val packageName: String,
    val status: String,
    val outcome: Outcome?,
    val model: String?,
    val durationMs: Long?,
    val totalTokens: Int,
    val toolCalls: Int,
    val stepsPassed: Int,
    val stepsTotal: Int,
    val assertionsPassed: Int,
    val assertionsTotal: Int,
    val score: Double?
)

fun ReportManifest.summary() = RunSummary(
    runId = runId,
    startedAt = startedAt,
    mode = mode,
    scenario = scenario,
    packageName = packageName,
    status = status,
    outcome = outcome,
    model = model,
    durationMs = durationMs,
    totalTokens = usage.totalTokens,
    toolCalls = toolCalls.values.sum(),
    stepsPassed = steps.count { it.verdict == Verdict.PASS },
    stepsTotal = steps.size,
    assertionsPassed = assertions.count { it.passed },
    assertionsTotal = assertions.size,
    score = score
)

/** Keeps every run in its own folder, `<root>/<runId>/`. Ids are UTC timestamps, so they sort by age. */
class RunStore(private val root: File) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Creates the folder of a new run, dropping the oldest ones so that at most [keep] remain. */
    fun create(now: Instant = Instant.now(), keep: Int = MAX_RUNS): File {
        ids().drop(keep - 1).forEach { File(root, it).deleteRecursively() }
        return File(root, ID_FORMAT.format(now)).apply { mkdirs() }
    }

    /** Newest first. Runs whose manifest is missing or unreadable are left out. */
    fun list(): List<ReportManifest> = ids().mapNotNull(::read)

    fun latestDir(): File? = ids().firstOrNull()?.let { File(root, it) }

    /** The folder of a run, or null when the id is unknown. Never points outside the store. */
    fun dir(id: String): File? = File(root, id).takeIf { ID.matches(id) && it.isDirectory }

    fun find(id: String): ReportManifest? = dir(id)?.let { read(it.name) }

    /** Runs left open by a backend that died can never finish, so they are closed as failed. */
    fun closeInterrupted() {
        list().filter { it.status == "running" }.forEach {
            it.status = "failed"
            if (it.mode != "explore") it.outcome = Outcome.INCONCLUSIVE
            it.error = "The backend stopped during this run"
            File(root, "${it.runId}/$MANIFEST").writeText(PRETTY.encodeToString(ReportManifest.serializer(), it))
        }
    }

    private fun ids() = root.list().orEmpty().filter(ID::matches).sortedDescending()

    private fun read(id: String) =
        runCatching { json.decodeFromString<ReportManifest>(File(root, "$id/$MANIFEST").readText()) }.getOrNull()

    companion object {
        const val MANIFEST = "manifest.json"
        const val MAX_RUNS = 50
        val PRETTY = Json { prettyPrint = true; encodeDefaults = true }
        private val ID = Regex("""\d{8}-\d{6}-\d{3}""")
        private val ID_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneOffset.UTC)
    }
}
