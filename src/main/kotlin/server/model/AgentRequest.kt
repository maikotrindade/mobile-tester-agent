package server.model

import agent.assertion.Assertion
import agent.model.RunOptions
import kotlinx.serialization.Serializable

@Serializable
data class AgentRequest(
    val goal: String,
    val packageName: String,
    val steps: List<String>,
    /** Id of a persona from GET /personas. Null runs on the phone as it is. */
    val persona: String? = null,
    val secrets: List<String> = emptyList(),
    val assertions: List<Assertion> = emptyList(),
    val timeoutSeconds: Int? = null
)

fun AgentRequest.toRunOptions() = RunOptions(
    secrets = secrets,
    assertions = assertions,
    timeoutSeconds = timeoutSeconds
)
