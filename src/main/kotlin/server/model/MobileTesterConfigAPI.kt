package server.model

import agent.executor.ModelCatalog
import agent.model.DEFAULT_COMPRESSION_THRESHOLD
import agent.model.MobileTesterConfig
import kotlinx.serialization.Serializable

@Serializable
data class MobileTesterConfigAPI(
    var executorInfoId: String = "Gemini3Pro",
    /** Model that checks the steps the agent passed, as `provider:model`. Null for no check. */
    var verdictExecutorInfoId: String? = null,
    var llmTemperature: Double = 0.0,
    var maxAgentIterations: Int = 50,
    var maxOutputTokens: Int? = null,
    var llmMaxAttempts: Int = 3,
    var parallelToolCalls: Boolean = false,
    var compressHistory: Boolean = true,
    var compressionThreshold: Int = DEFAULT_COMPRESSION_THRESHOLD,
    var logTokensConsumption: Boolean = false,
    var logsEnabled: Boolean = true,
    var screenshotsEnabled: Boolean = true,
    var recordingEnabled: Boolean = false
)

fun MobileTesterConfigAPI.toMobileConfig(): MobileTesterConfig {
    require(llmTemperature in 0.0..2.0) { "llmTemperature must be from 0 to 2" }
    require(maxAgentIterations in 1..200) { "maxAgentIterations must be from 1 to 200" }
    require(maxOutputTokens.let { it == null || it >= 256 }) { "maxOutputTokens must be at least 256" }
    require(llmMaxAttempts in 1..10) { "llmMaxAttempts must be from 1 to 10" }
    require(compressionThreshold >= 2000) { "compressionThreshold must be at least 2000" }
    return MobileTesterConfig(
        model = ModelCatalog.find(executorInfoId),
        verdictModel = verdictExecutorInfoId?.takeIf { it.isNotBlank() }?.let(ModelCatalog::find),
        llmTemperature = llmTemperature,
        maxAgentIterations = maxAgentIterations,
        maxOutputTokens = maxOutputTokens,
        llmMaxAttempts = llmMaxAttempts,
        parallelToolCalls = parallelToolCalls,
        compressHistory = compressHistory,
        compressionThreshold = compressionThreshold,
        logTokensConsumption = logTokensConsumption,
        logsEnabled = logsEnabled,
        screenshotsEnabled = screenshotsEnabled,
        recordingEnabled = recordingEnabled
    )
}
