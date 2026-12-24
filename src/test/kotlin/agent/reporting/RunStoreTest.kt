package agent.reporting

import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class RunStoreTest {
    private val root = Files.createTempDirectory("runs").toFile()
    private val store = RunStore(root)
    private val start = Instant.parse("2026-01-01T10:00:00Z")

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun save(second: Long, status: String = "completed", keep: Int = 50): String {
        val dir = store.create(start.plusSeconds(second), keep)
        File(dir, RunStore.MANIFEST).writeText(
            RunStore.PRETTY.encodeToString(ReportManifest.serializer(), manifest(dir.name, status = status))
        )
        return dir.name
    }

    @Test
    fun `lists runs newest first and skips unreadable ones`() {
        val first = save(1)
        val second = save(2)
        File(store.create(start.plusSeconds(3)), RunStore.MANIFEST).writeText("{ half a man")
        assertEquals(listOf(second, first), store.list().map { it.runId })
    }

    @Test
    fun `drops the oldest runs beyond the limit`() {
        val ids = (1L..4L).map { save(it, keep = 2) }
        assertEquals(ids.takeLast(2).reversed(), store.list().map { it.runId })
        assertFalse(File(root, ids.first()).exists())
    }

    @Test
    fun `does not touch folders it did not create`() {
        File(root, "mine").mkdirs()
        save(1, keep = 1)
        save(2, keep = 1)
        assertEquals(true, File(root, "mine").exists())
    }

    @Test
    fun `an id cannot escape the store`() {
        File(root, "mine").mkdirs()
        listOf("..", "../..", "mine", "", "20260101-100001-000/..").forEach { assertNull(store.dir(it), it) }
    }

    @Test
    fun `closes runs that a dead backend left open`() {
        val id = save(1, status = "running")
        store.closeInterrupted()
        val run = store.find(id)!!
        assertEquals("failed", run.status)
        assertEquals("The backend stopped during this run", run.error)
        assertEquals(Outcome.INCONCLUSIVE, run.outcome)
    }

    @Test
    fun `an interrupted exploration still has no outcome`() {
        val open = manifest(store.create().name, status = "running").copy(mode = "explore", outcome = null)
        File(root, "${open.runId}/${RunStore.MANIFEST}").writeText(RunStore.PRETTY.encodeToString(ReportManifest.serializer(), open))
        store.closeInterrupted()
        assertNull(store.find(open.runId)!!.outcome)
    }
}

fun manifest(id: String, scenario: String = "Login works", status: String = "completed") = ReportManifest(
    runId = id,
    startedAt = "2026-01-01T10:00:00Z",
    scenario = scenario,
    packageName = "com.app",
    logsEnabled = true,
    screenshotsEnabled = false,
    recordingEnabled = false,
    status = status,
    outcome = Outcome.PASSED,
    steps = listOf(StepVerdict(1, "Open", Verdict.PASS))
)
