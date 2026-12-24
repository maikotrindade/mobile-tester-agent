package server.model

import agent.executor.ApiKeys
import agent.executor.ModelCatalog
import agent.executor.ModelProvider
import kotlinx.serialization.Serializable

@Serializable
data class ModelsResponse(val providers: List<ProviderInfo>, val aliases: Map<String, String>)

/** `keySource` is `settings`, `env` or null. The key itself is never sent. */
@Serializable
data class ProviderInfo(
    val id: String,
    val name: String,
    val keyEnv: String?,
    val keySource: String?,
    val models: List<ModelInfo>
)

@Serializable
data class ModelInfo(
    val id: String,
    val name: String,
    val supportsTemperature: Boolean,
    val supportsCompression: Boolean
)

@Serializable
class ApiKeyRequest(val provider: String, val apiKey: String)

fun modelsResponse() = ModelsResponse(
    providers = ModelProvider.entries.map { provider ->
        ProviderInfo(
            id = provider.id,
            name = provider.label,
            keyEnv = provider.keyEnv,
            keySource = ApiKeys.source(provider),
            models = ModelCatalog.models(provider).map {
                ModelInfo(it.id, it.llm.id, it.supportsTemperature, it.supportsCompression)
            }
        )
    },
    aliases = ModelCatalog.aliases
)
