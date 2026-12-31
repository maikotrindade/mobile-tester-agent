package agent.model

import agent.executor.AgentModel
import agent.executor.ModelCatalog

data class MobileTesterConfig(
    var model: AgentModel = ModelCatalog.default,
    /** Checks the steps that the agent passed. Null for no check. */
    var verdictModel: AgentModel? = null,
    var llmTemperature: Double = 0.0,
    var maxAgentIterations: Int = 80,
    var maxOutputTokens: Int? = null,
    var llmMaxAttempts: Int = 3,
    var parallelToolCalls: Boolean = false,
    var compressHistory: Boolean = true,
    var compressionThreshold: Int = DEFAULT_COMPRESSION_THRESHOLD,
    var logTokensConsumption: Boolean = true,
    var logsEnabled: Boolean = true,
    var screenshotsEnabled: Boolean = true,
    var recordingEnabled: Boolean = false
)

/** Lower values compress too often, and the agent forgets which step it is on. */
const val DEFAULT_COMPRESSION_THRESHOLD = 8000
