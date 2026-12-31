package server

import agent.AgentBusyException
import agent.MobileTestAgent
import agent.RunResult
import agent.exploration.Findings
import agent.model.RunOptions
import agent.replay.ReplayAction
import agent.replay.ReplayException
import agent.replay.ReplayPlan
import agent.reporting.MaestroFlow
import agent.reporting.ReportManifest
import agent.reporting.RunStore
import agent.reporting.RunSummary
import agent.reporting.compareRuns
import agent.reporting.summary
import agent.reporting.toMarkdown
import agent.reporting.trendOf
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import server.model.ReplayRequest
import server.model.toRunOptions
import server.model.validate
import java.io.File

/** Tells the caller which run answered, to find its report in `/runs/{id}`. */
const val RUN_ID_HEADER = "X-Run-Id"

/** History of past runs. [store] is resolved per request because it needs HOME_PATH. */
fun Route.runRoutes(
    replay: suspend (ReportManifest, List<ReplayAction>, RunOptions) -> RunResult = MobileTestAgent::replay,
    store: () -> RunStore
) {
    get("/runs") {
        call.selectRuns(store())?.let { call.respond(it) }
    }

    get("/runs/trend") {
        if (call.queryParameters["scenario"].isNullOrBlank()) {
            return@get call.respondText("Missing scenario", status = HttpStatusCode.BadRequest)
        }
        call.selectRuns(store())?.let { call.respond(trendOf(it)) }
    }

    get("/runs/compare") {
        val (baseline, current) = listOf("baseline", "current").map { name ->
            store().find(call.queryParameters[name].orEmpty())
                ?: return@get call.respondText("Run not found: $name", status = HttpStatusCode.NotFound)
        }
        call.respond(compareRuns(baseline, current))
    }

    get("/runs/{id}") {
        val dir = store().dir(call.parameters["id"].orEmpty())
        call.respondManifest(dir, "Run not found")
    }

    get("/runs/{id}/markdown") {
        val run = store().find(call.parameters["id"].orEmpty())
            ?: return@get call.respondText("Run not found", status = HttpStatusCode.NotFound)
        call.respondText(run.toMarkdown(), ContentType.Text.Plain)
    }

    get("/runs/{id}/flow") {
        call.respondFlow(store().find(call.parameters["id"].orEmpty()), "Run not found")
    }

    get("/runs/{id}/findings") {
        call.respondFindings(store().find(call.parameters["id"].orEmpty()), "Run not found")
    }

    get("/runs/{id}/file") {
        val dir = store().dir(call.parameters["id"].orEmpty())
            ?: return@get call.respondText("Run not found", status = HttpStatusCode.NotFound)
        call.respondRunFile(dir)
    }

    post("/runs/{id}/replay") {
        try {
            val recorded = store().find(call.parameters["id"].orEmpty())
                ?: return@post call.respondText("Run not found", status = HttpStatusCode.NotFound)
            // The body is optional.
            val request = call.receiveText().ifBlank { "{}" }.let { Json.decodeFromString<ReplayRequest>(it) }
            val errors = request.validate()
            if (errors.isNotEmpty()) {
                return@post call.respondText(errors.joinToString("\n"), status = HttpStatusCode.BadRequest)
            }
            val actions = ReplayPlan.of(recorded, request.values)
            val missing = actions.filter { it.tool == "typeSecret" }.mapNotNull { it.args["name"] }.toSet() - request.credentials.keys
            if (missing.isNotEmpty()) throw ReplayException("The run typed ${missing.joinToString()}. Send the value(s) in 'credentials'")
            val result = replay(recorded, actions, request.toRunOptions())
            println(result.message)
            call.response.header(RUN_ID_HEADER, result.runId)
            call.respondManifest(store().dir(result.runId), "No report available")
        } catch (e: ReplayException) {
            call.respondText(e.message.orEmpty(), status = HttpStatusCode.BadRequest)
        } catch (e: SerializationException) {
            // The message can quote the body, which may hold secrets.
            call.respondText("Invalid request body", status = HttpStatusCode.BadRequest)
        } catch (e: AgentBusyException) {
            call.respondText(e.message.orEmpty(), status = HttpStatusCode.Conflict)
        }
    }
}

/** The runs the query asks for, newest first. Answers the call and returns null when the query is wrong. */
private suspend fun ApplicationCall.selectRuns(store: RunStore): List<RunSummary>? {
    val limit = when (val raw = request.queryParameters["limit"]) {
        null -> RunStore.MAX_RUNS
        else -> raw.toIntOrNull()?.takeIf { it > 0 }
    }
    if (limit == null) {
        respondText("limit must be a positive number", status = HttpStatusCode.BadRequest)
        return null
    }
    val scenario = request.queryParameters["scenario"]
    val packageName = request.queryParameters["packageName"]
    return store.list()
        .filter { scenario == null || it.scenario == scenario }
        .filter { packageName == null || it.packageName == packageName }
        .take(limit)
        .map { it.summary() }
}

suspend fun ApplicationCall.respondManifest(runDir: File?, missing: String) {
    val manifest = runDir?.let { File(it, RunStore.MANIFEST) }
    if (manifest == null || !manifest.exists()) return respondText(missing, status = HttpStatusCode.NotFound)
    respondText(manifest.readText(), ContentType.Application.Json)
}

suspend fun ApplicationCall.respondFlow(report: ReportManifest?, missing: String) {
    if (report == null) return respondText(missing, status = HttpStatusCode.NotFound)
    if (report.events.none { it.type == "tool" }) {
        return respondText("The report has no actions: was logging disabled?", status = HttpStatusCode.NotFound)
    }
    respondText(MaestroFlow.of(report), ContentType.Text.Plain)
}

suspend fun ApplicationCall.respondFindings(report: ReportManifest?, missing: String) {
    if (report == null) return respondText(missing, status = HttpStatusCode.NotFound)
    respondText(
        Findings.toMarkdown(report.packageName, report.persona, report.findings, report.problems),
        ContentType.Text.Plain
    )
}

/** Serves the `path` query parameter from [runDir], and nothing outside it. */
suspend fun ApplicationCall.respondRunFile(runDir: File) {
    val rel = request.queryParameters["path"]
    if (rel.isNullOrBlank()) return respondText("Missing path", status = HttpStatusCode.BadRequest)
    val root = runDir.canonicalFile
    val target = File(root, rel).canonicalFile
    if (!target.path.startsWith(root.path + File.separator) && target.path != root.path) {
        return respondText("Forbidden", status = HttpStatusCode.Forbidden)
    }
    if (!target.isFile) return respondText("Not found", status = HttpStatusCode.NotFound)
    val contentType = when (target.extension.lowercase()) {
        "png" -> ContentType.Image.PNG
        "jpg", "jpeg" -> ContentType.Image.JPEG
        "mp4" -> ContentType.Video.MP4
        "json" -> ContentType.Application.Json
        "txt", "log" -> ContentType.Text.Plain
        else -> ContentType.Application.OctetStream
    }
    respondBytes(target.readBytes(), contentType)
}
