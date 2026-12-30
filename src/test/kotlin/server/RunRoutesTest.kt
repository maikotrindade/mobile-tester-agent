package server

import agent.RunResult
import agent.reporting.ReportEvent
import agent.reporting.ReportManifest
import agent.reporting.RunStore
import agent.reporting.RunSummary
import agent.reporting.manifest
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class RunRoutesTest {
    private val root = Files.createTempDirectory("runs").toFile()
    private val store = RunStore(root)

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun save(second: Long, build: (String) -> ReportManifest): String {
        val dir = store.create(Instant.parse("2026-01-01T10:00:00Z").plusSeconds(second))
        File(dir, RunStore.MANIFEST).writeText(
            RunStore.PRETTY.encodeToString(ReportManifest.serializer(), build(dir.name))
        )
        return dir.name
    }

    private fun serve(test: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            configureHTTP()
            routing { runRoutes { store } }
        }
        test()
    }

    @Test
    fun `lists, filters and limits runs`() = serve {
        save(1) { manifest(it, scenario = "Login works") }
        val search = save(2) { manifest(it, scenario = "Search works") }

        val all = Json.decodeFromString<List<RunSummary>>(client.get("/runs").bodyAsText())
        assertEquals(listOf("Search works", "Login works"), all.map { it.scenario })
        assertEquals(1, all.first().stepsPassed)

        val filtered = Json.decodeFromString<List<RunSummary>>(client.get("/runs?scenario=Search%20works").bodyAsText())
        assertEquals(listOf(search), filtered.map { it.runId })
        assertEquals(1, Json.decodeFromString<List<RunSummary>>(client.get("/runs?limit=1").bodyAsText()).size)
        assertEquals(HttpStatusCode.BadRequest, client.get("/runs?limit=0").status)
    }

    @Test
    fun `compares two runs and shows the trend of a scenario`() = serve {
        val a = save(1) { manifest(it) }
        val b = save(2) { manifest(it) }
        assertEquals(HttpStatusCode.OK, client.get("/runs/compare?baseline=$a&current=$b").status)
        assertEquals("Run not found: current", client.get("/runs/compare?baseline=$a&current=../x").bodyAsText())
        assertEquals(HttpStatusCode.OK, client.get("/runs/trend?scenario=x").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/runs/trend").status)
    }

    @Test
    fun `refuses a replay that cannot work, before a device is used`() = serve {
        val id = save(1) { manifest(it) }
        assertEquals("Run not found", client.post("/runs/nope/replay").bodyAsText())
        val empty = client.post("/runs/$id/replay")
        assertEquals(HttpStatusCode.BadRequest to "The report has no actions: was logging disabled?", empty.status to empty.bodyAsText())
        assertEquals("Invalid request body", client.post("/runs/$id/replay") { setBody("{\"values\": oops}") }.bodyAsText())
        assertEquals("Invalid permission: a;b", client.post("/runs/$id/replay") { setBody("""{"setup":{"grantPermissions":["a;b"]}}""") }.bodyAsText())
    }

    @Test
    fun `a replay answers with its own run, also when another one has started since`() = testApplication {
        val recorded = save(1) {
            manifest(it).copy(events = mutableListOf(ReportEvent(1, "", "tool", "goBack", "{}", "OK", "OK")))
        }
        var own = ""
        application {
            configureHTTP()
            routing {
                runRoutes(replay = { _, _, _ ->
                    own = save(2) { manifest(it) }
                    save(3) { manifest(it).copy(status = "running") }
                    RunResult(own, "Replay finished")
                }) { store }
            }
        }
        val response = client.post("/runs/$recorded/replay")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(own, response.headers[RUN_ID_HEADER])
        assertEquals(own, Json.decodeFromString<ReportManifest>(response.bodyAsText()).runId)
    }

    @Test
    fun `serves one run and its files, and nothing outside it`() = serve {
        val id = save(1) { manifest(it) }
        File(root, "$id/log.txt").writeText("hello")
        File(root, "secret.txt").writeText("no")

        assertEquals(HttpStatusCode.OK, client.get("/runs/$id").status)
        assertEquals(HttpStatusCode.OK, client.get("/runs/$id/markdown").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/runs/nope/markdown").status)
        assertEquals(HttpStatusCode.OK, client.get("/runs/$id/findings").status)
        assertEquals("The report has no actions: was logging disabled?", client.get("/runs/$id/flow").bodyAsText())
        assertEquals("Run not found", client.get("/runs/nope/flow").bodyAsText())
        assertEquals("hello", client.get("/runs/$id/file?path=log.txt").bodyAsText())
        assertEquals(HttpStatusCode.Forbidden, client.get("/runs/$id/file?path=../secret.txt").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/runs/20200101-000000-000").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/runs/..%2F..").status)
    }
}
