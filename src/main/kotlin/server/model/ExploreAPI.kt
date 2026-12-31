package server.model

import agent.exploration.Finding
import agent.reporting.ReportManifest
import agent.tool.mobile.health.AppProblem
import kotlinx.serialization.Serializable

/**
 * @property goal what to try to do in the app. Defaults to the persona's goal.
 * @property maxActions how many actions the agent may take, 5 to 100.
 */
@Serializable
data class ExploreRequest(
    val packageName: String,
    val goal: String? = null,
    val persona: String? = null,
    val maxActions: Int = 30,
    /** Values to mask in the report, the logs and the response. */
    val secrets: List<String> = emptyList(),
    /** Serial from GET /devices. Null lets the backend choose. */
    val deviceSerial: String? = null,
    /** Values to type by name. The model only gets the names. */
    val credentials: Map<String, String> = emptyMap()
)

@Serializable
data class ExploreResponse(
    /** Finds the full report in `/runs/{id}`. */
    val runId: String,
    val status: String,
    val summary: String,
    val stuck: Boolean,
    val findings: List<Finding>,
    val problems: List<AppProblem>
)

fun ReportManifest.toExploreResponse() = ExploreResponse(
    runId = runId,
    status = status,
    summary = finalOutput ?: error.orEmpty(),
    stuck = stuck,
    findings = findings,
    problems = problems
)
