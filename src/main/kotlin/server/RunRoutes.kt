package server

import agent.reporting.RunStore
import agent.reporting.summary
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.io.File

/** History of past runs. [store] is resolved per request because it needs HOME_PATH. */
fun Route.runRoutes(store: () -> RunStore) {
    get("/runs") {
        val limit = call.queryParameters["limit"]?.let {
            it.toIntOrNull()?.takeIf { n -> n > 0 }
                ?: return@get call.respondText("limit must be a positive number", status = HttpStatusCode.BadRequest)
        } ?: RunStore.MAX_RUNS
        val scenario = call.queryParameters["scenario"]
        val packageName = call.queryParameters["packageName"]
        call.respond(
            store().list()
                .filter { scenario == null || it.scenario == scenario }
                .filter { packageName == null || it.packageName == packageName }
                .take(limit)
                .map { it.summary() }
        )
    }

    get("/runs/{id}") {
        val dir = store().dir(call.parameters["id"].orEmpty())
        call.respondManifest(dir, "Run not found")
    }

    get("/runs/{id}/file") {
        val dir = store().dir(call.parameters["id"].orEmpty())
            ?: return@get call.respondText("Run not found", status = HttpStatusCode.NotFound)
        call.respondRunFile(dir)
    }
}

suspend fun ApplicationCall.respondManifest(runDir: File?, missing: String) {
    val manifest = runDir?.let { File(it, RunStore.MANIFEST) }
    if (manifest == null || !manifest.exists()) return respondText(missing, status = HttpStatusCode.NotFound)
    respondText(manifest.readText(), ContentType.Application.Json)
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
