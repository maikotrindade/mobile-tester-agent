package server.model

import kotlinx.serialization.Serializable

@Serializable
data class AgentRequest(
    val goal: String,
    val packageName: String,
    val steps: List<String>,
    /** Id of a persona from GET /personas. Null runs on the phone as it is. */
    val persona: String? = null
)
