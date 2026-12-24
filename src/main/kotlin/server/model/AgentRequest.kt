package server.model

import agent.model.RunOptions
import kotlinx.serialization.Serializable

@Serializable
data class AgentRequest(
    val goal: String,
    val packageName: String,
    val steps: List<String>,
    val secrets: List<String> = emptyList()
)

fun AgentRequest.toRunOptions() = RunOptions(
    secrets = secrets
)
