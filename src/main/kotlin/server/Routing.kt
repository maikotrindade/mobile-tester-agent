package server

import agent.AgentBusyException
import agent.MobileTestAgent
import agent.SetupChecks
import agent.executor.ApiKeys
import agent.executor.ModelProvider
import agent.model.RunOptions
import agent.persona.Personas
import agent.replay.ReplayException
import agent.replay.ReplayPlan
import agent.reporting.Redactor
import agent.reporting.ReportRecorder
import agent.tool.mobile.test.utils.AdbUtils
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import server.model.AgentRequest
import server.model.ApiKeyRequest
import server.model.ExploreRequest
import server.model.MobileTesterConfigAPI
import server.model.PACKAGE_NAME
import server.model.ReplayRequest
import server.model.modelsResponse
import server.model.toExploreResponse
import server.model.toMobileConfig
import server.model.toRunOptions
import server.model.validate
import java.io.IOException

fun Application.configureRouting() {
    routing {
        post("/run-test") {
            try {
                val request = call.receive<AgentRequest>()
                val goal = request.goal
                val packageName = request.packageName
                val stepsAsStrings = request.steps
                val errors = request.validate().errors
                if (errors.isNotEmpty()) {
                    return@post call.respondText(errors.joinToString("\n"), status = HttpStatusCode.BadRequest)
                }
                val persona = request.persona?.let {
                    Personas.find(it)
                        ?: return@post call.respondText("Unknown persona: $it", status = HttpStatusCode.BadRequest)
                }

                val cfg = MobileTestAgent.currentConfig
                val toggles = buildList {
                    add("LLM: ${cfg.model.id}")
                    if (cfg.logsEnabled) add("Logs enabled")
                    if (cfg.screenshotsEnabled) add("Screenshots enabled")
                    if (cfg.recordingEnabled) add("Recording enabled")
                }.joinToString(" | ")
                val options = request.toRunOptions()
                val redactor = Redactor(options.secrets)
                println(
                    "\n###### API REQUEST\n" +
                            "\n * Goal: ${redactor.redact(goal)}" +
                            "\n * App: $packageName" +
                            "\n * Settings: $toggles" +
                            "\n * Steps: ${stepsAsStrings.map(redactor::redact)}" +
                            "\n######\n"
                )
                val result = MobileTestAgent.runAgent(goal, packageName, stepsAsStrings, persona, options)
                call.respond(result)
            } catch (e: BadRequestException) {
                call.respondInvalidBody(e)
            } catch (e: AgentBusyException) {
                call.respondText(e.message.orEmpty(), status = HttpStatusCode.Conflict)
            } catch (e: Exception) {
                e.printStackTrace()
                call.respondText(
                    "Error: ${e::class.simpleName}: ${e.message}",
                    status = HttpStatusCode.InternalServerError
                )
            }
        }

        post("/explore") {
            try {
                val request = call.receive<ExploreRequest>()
                if (request.packageName.isBlank()) {
                    return@post call.respondText("Missing packageName", status = HttpStatusCode.BadRequest)
                }
                if (request.maxActions !in 5..100) {
                    return@post call.respondText("maxActions must be between 5 and 100", status = HttpStatusCode.BadRequest)
                }
                val persona = request.persona?.let {
                    Personas.find(it)
                        ?: return@post call.respondText("Unknown persona: $it", status = HttpStatusCode.BadRequest)
                }
                val goal = request.goal?.takeIf { it.isNotBlank() } ?: persona?.goal
                    ?: return@post call.respondText("Missing goal or persona", status = HttpStatusCode.BadRequest)
                val options = RunOptions(request.secrets, deviceSerial = request.deviceSerial?.takeIf { it.isNotBlank() })
                MobileTestAgent.explore(goal, request.packageName, persona, request.maxActions, options)
                call.respond(checkNotNull(ReportRecorder.snapshot()).toExploreResponse())
            } catch (e: BadRequestException) {
                call.respondText("Invalid request: ${e.message}", status = HttpStatusCode.BadRequest)
            } catch (e: AgentBusyException) {
                call.respondText(e.message.orEmpty(), status = HttpStatusCode.Conflict)
            } catch (e: Exception) {
                e.printStackTrace()
                call.respondText("Error: ${e::class.simpleName}: ${e.message}", status = HttpStatusCode.InternalServerError)
            }
        }

        get("/report/flow") {
            call.respondFlow(ReportRecorder.snapshot(), "No report available")
        }

        get("/report/findings") {
            call.respondFindings(ReportRecorder.snapshot(), "No report available")
        }

        get("/doctor") {
            val packageName = call.queryParameters["packageName"]?.takeIf { it.isNotBlank() }
            if (packageName != null && !PACKAGE_NAME.matches(packageName)) {
                return@get call.respondText("Invalid packageName: $packageName", status = HttpStatusCode.BadRequest)
            }
            call.respond(SetupChecks.run(packageName, call.queryParameters["deviceSerial"]?.takeIf { it.isNotBlank() }))
        }

        get("/devices") {
            try {
                call.respond(AdbUtils.listDevices())
            } catch (e: IOException) {
                call.respondText("adb could not be run: ${e.message}", status = HttpStatusCode.ServiceUnavailable)
            }
        }

        get("/personas") {
            call.respond(Personas.all)
        }

        post("/validate-test") {
            try {
                call.respond(call.receive<AgentRequest>().validate())
            } catch (e: BadRequestException) {
                call.respondInvalidBody(e)
            }
        }

        post("/stop-test") {
            val stopped = MobileTestAgent.stop()
            if (stopped) {
                call.respondText("Test stopped", status = HttpStatusCode.OK)
            } else {
                call.respondText("No test is running", status = HttpStatusCode.Conflict)
            }
        }

        get("/report") {
            call.respondManifest(ReportRecorder.latestDir, "No report available")
        }

        get("/report/file") {
            val dir = ReportRecorder.latestDir
                ?: return@get call.respondText("Not found", status = HttpStatusCode.NotFound)
            call.respondRunFile(dir)
        }

        get("/models") {
            call.respond(modelsResponse())
        }

        post("/api-keys") {
            // Error messages stay generic here: a parsing error can quote the request body.
            val request = runCatching { call.receive<ApiKeyRequest>() }.getOrNull()
                ?: return@post call.respondText("Expected provider and apiKey", status = HttpStatusCode.BadRequest)
            val provider = ModelProvider.entries.find { it.id == request.provider }
                ?: return@post call.respondText("Unknown provider: ${request.provider}", status = HttpStatusCode.BadRequest)
            try {
                ApiKeys.set(provider, request.apiKey)
                call.respondText("API key saved until the backend restarts")
            } catch (e: IllegalArgumentException) {
                call.respondText(e.message.orEmpty(), status = HttpStatusCode.BadRequest)
            }
        }

        runRoutes { ReportRecorder.store }

        post("/runs/{id}/replay") {
            try {
                val recorded = ReportRecorder.store.find(call.parameters["id"].orEmpty())
                    ?: return@post call.respondText("Run not found", status = HttpStatusCode.NotFound)
                // The body is optional.
                val request = call.receiveText().ifBlank { "{}" }.let { Json.decodeFromString<ReplayRequest>(it) }
                val errors = request.validate()
                if (errors.isNotEmpty()) {
                    return@post call.respondText(errors.joinToString("\n"), status = HttpStatusCode.BadRequest)
                }
                val actions = ReplayPlan.of(recorded, request.values)
                val result = MobileTestAgent.replay(recorded, actions, request.toRunOptions())
                println(result)
                call.respondManifest(ReportRecorder.latestDir, "No report available")
            } catch (e: ReplayException) {
                call.respondText(e.message.orEmpty(), status = HttpStatusCode.BadRequest)
            } catch (e: SerializationException) {
                // The message can quote the body, which may hold secrets.
                call.respondText("Invalid request body", status = HttpStatusCode.BadRequest)
            } catch (e: AgentBusyException) {
                call.respondText(e.message.orEmpty(), status = HttpStatusCode.Conflict)
            }
        }

        post("/config") {
            try {
                val configApi = call.receive<MobileTesterConfigAPI>()
                val config = configApi.toMobileConfig()
                ApiKeys.require(config.model.provider)
                MobileTestAgent.updateConfiguration(config)
                println("Configuration updated: $configApi")
                call.respond(HttpStatusCode.OK, "Configuration updated successfully")
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, "Invalid configuration: ${e.message}")
            }
        }
    }
}

/** Names the cause without quoting the body, which may hold secrets. */
private suspend fun ApplicationCall.respondInvalidBody(e: BadRequestException) {
    val cause = generateSequence<Throwable>(e) { it.cause }.last()
    val reason = cause.message.orEmpty().lineSequence().first().substringBefore("JSON input").trim()
    respondText("Invalid request body: $reason", status = HttpStatusCode.BadRequest)
}
