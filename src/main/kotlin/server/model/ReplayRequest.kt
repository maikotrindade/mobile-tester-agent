package server.model

import agent.model.AppSetup
import agent.model.Credentials
import agent.model.RunOptions
import kotlinx.serialization.Serializable

@Serializable
data class ReplayRequest(
    /** The values the report masked, such as a typed password, in the order they were used. */
    val values: List<String> = emptyList(),
    val setup: AppSetup = AppSetup(),
    val timeoutSeconds: Int? = null,
    val deviceSerial: String? = null,
    /** The credentials the recorded run typed by name. */
    val credentials: Map<String, String> = emptyMap(),
    /** Lets the agent finish the run when an action no longer works. This calls the model. */
    val heal: Boolean = false
)

/** The values were masked for a reason, so they are masked in the new report too. */
fun ReplayRequest.toRunOptions() = RunOptions(
    secrets = values,
    timeoutSeconds = timeoutSeconds,
    setup = setup,
    deviceSerial = deviceSerial?.takeIf { it.isNotBlank() },
    credentials = credentials,
    heal = heal
)

fun ReplayRequest.validate(): List<String> = runErrors(setup, timeoutSeconds) + Credentials.errors(credentials, texts = emptyList())
