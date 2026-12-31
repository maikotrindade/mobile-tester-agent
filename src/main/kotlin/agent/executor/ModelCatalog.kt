package agent.executor

import ai.koog.prompt.executor.clients.LLMClient
import ai.koog.prompt.executor.clients.LLModelDefinitions
import ai.koog.prompt.executor.clients.anthropic.AnthropicClientSettings
import ai.koog.prompt.executor.clients.anthropic.AnthropicLLMClient
import ai.koog.prompt.executor.clients.anthropic.AnthropicModels
import ai.koog.prompt.executor.clients.deepseek.DeepSeekLLMClient
import ai.koog.prompt.executor.clients.deepseek.DeepSeekModels
import ai.koog.prompt.executor.clients.google.GoogleLLMClient
import ai.koog.prompt.executor.clients.google.GoogleModels
import ai.koog.prompt.executor.clients.mistralai.MistralAILLMClient
import ai.koog.prompt.executor.clients.mistralai.MistralAIModels
import ai.koog.prompt.executor.clients.openai.OpenAILLMClient
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.clients.openrouter.OpenRouterLLMClient
import ai.koog.prompt.executor.clients.openrouter.OpenRouterModels
import ai.koog.prompt.executor.clients.retry.RetryConfig
import ai.koog.prompt.executor.clients.retry.RetryingLLMClient
import ai.koog.prompt.executor.llms.MultiLLMPromptExecutor
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.ollama.client.OllamaClient
import ai.koog.prompt.executor.ollama.client.OllamaModels
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLModel

/**
 * @property id prefix of an `executorInfoId`, as in `anthropic:claude-opus-5-6`
 * @property keyEnv `.env` variable with the API key, or null when no key is needed
 * @property template Koog model whose capabilities are used for ids Koog does not list
 */
enum class ModelProvider(
    val id: String,
    val label: String,
    val keyEnv: String?,
    val definitions: LLModelDefinitions,
    val template: LLModel,
) {
    ANTHROPIC("anthropic", "Anthropic", "CLAUDE_API_KEY", AnthropicModels, AnthropicModels.Opus_5),
    OPENAI("openai", "OpenAI", "OPENAI_API_KEY", OpenAIModels, OpenAIModels.Chat.GPT5_6Sol),
    GOOGLE("google", "Google Gemini", "GEMINI_API_KEY", GoogleModels, GoogleModels.Gemini3_7Flash),
    DEEPSEEK("deepseek", "DeepSeek", "DEEP_SEEK_KEY", DeepSeekModels, DeepSeekModels.DeepSeekV4Pro),
    MISTRAL("mistral", "Mistral AI", "MISTRAL_API_KEY", MistralAIModels, MistralAIModels.Chat.MistralLarge21),
    OPENROUTER("openrouter", "OpenRouter", "OPEN_ROUTER", OpenRouterModels, OpenRouterModels.Claude5Opus),
    OLLAMA("ollama", "Ollama (local)", null, OllamaModels, OllamaModels.Alibaba.QWEN_3_8_27B),
}

data class AgentModel(val provider: ModelProvider, val llm: LLModel) {
    val id: String get() = "${provider.id}:${llm.id}"

    /** Koog marks every Claude model as accepting a temperature, but Claude 4.7 and later answer 400. */
    val supportsTemperature: Boolean
        get() = if (provider == ModelProvider.ANTHROPIC) llm.id in CLAUDE_WITH_TEMPERATURE
        else llm.supports(LLMCapability.Temperature)

    /**
     * Claude models newer than Koog's list can reject a conversation whose earlier turns or tools changed,
     * and Koog's history compression changes both.
     */
    val supportsCompression: Boolean
        get() = provider != ModelProvider.ANTHROPIC || llm in AnthropicModels.models

    val supportsVision: Boolean get() = llm.supports(LLMCapability.Vision.Image)

    /** Koog stops Claude at 2048 output tokens, which thinking alone can use up. */
    val defaultMaxOutputTokens: Int? get() = if (provider == ModelProvider.ANTHROPIC) 16_000 else null

    /** The caller closes the executor. */
    fun createExecutor(maxAttempts: Int): PromptExecutor =
        MultiLLMPromptExecutor(RetryingLLMClient(createClient(), RetryConfig(maxAttempts = maxAttempts)))

    private fun createClient(): LLMClient {
        val key = ApiKeys.require(provider)
        return when (provider) {
            // The Anthropic client only sends models that are in this map.
            ModelProvider.ANTHROPIC -> AnthropicLLMClient(
                key,
                AnthropicClientSettings(mapOf(llm to llm.id) + AnthropicClientSettings().modelVersionsMap)
            )
            ModelProvider.OPENAI -> OpenAILLMClient(key)
            ModelProvider.GOOGLE -> GoogleLLMClient(key)
            ModelProvider.DEEPSEEK -> DeepSeekLLMClient(key)
            ModelProvider.MISTRAL -> MistralAILLMClient(key)
            ModelProvider.OPENROUTER -> OpenRouterLLMClient(key)
            ModelProvider.OLLAMA -> OllamaClient()
        }
    }

    private companion object {
        val CLAUDE_WITH_TEMPERATURE =
            setOf("claude-opus-4-5", "claude-opus-4-6", "claude-sonnet-4-6", "claude-haiku-4-5")
    }
}

/** Every Koog model that can drive the agent, so a Koog upgrade brings its new models along. */
object ModelCatalog {
    /** Ids from before the catalog. Saved settings and scripts still send them. */
    val aliases = mapOf(
        "Opus47" to "anthropic:claude-opus-4-7",
        "DeepSeekV4Flash" to "deepseek:deepseek-v4-flash",
        "Gemini3Pro" to "google:gemini-3.1-pro-preview",
        "GPT52Pro" to "openrouter:openai/gpt-5.2-pro",
        "QWEN36B" to "ollama:qwen3:0.6b",
        "Llama4" to "ollama:llama3-groq-tool-use:8b",
        "Grok8BExecutor" to "ollama:llama3-groq-tool-use:8b",
    )

    /** Not in Koog 1.5.0 yet. */
    private val newerClaude = listOf("claude-opus-5-6", "claude-sonnet-5-6", "claude-haiku-5-5", "claude-fable-5-2")

    /** Still in Koog 1.5.0, but requests to them fail. */
    private val retiredClaude = setOf("claude-opus-4-0", "claude-opus-4-1", "claude-sonnet-4-0", "claude-sonnet-4-5")

    val default: AgentModel = find("deepseek:deepseek-v4-flash")

    /** Koog mostly declares models oldest first, so the reverse puts recent ones on top. */
    fun models(provider: ModelProvider): List<AgentModel> {
        val fromKoog = provider.definitions.models
            .filter { it.supports(LLMCapability.Tools) }
            // OpenAI's audio models need audio settings that the agent does not send.
            .filterNot { provider == ModelProvider.OPENAI && it.supports(LLMCapability.Audio) }
            .filterNot { provider == ModelProvider.ANTHROPIC && it.id in retiredClaude }
            .distinctBy { it.id }
            .reversed()
            .map { AgentModel(provider, it) }
        val newer = if (provider == ModelProvider.ANTHROPIC) newerClaude.map { find("${provider.id}:$it") } else emptyList()
        return (newer + fromKoog).distinctBy { it.id }
    }

    /** Accepts `provider:model` or an alias. A model Koog does not list gets its provider's template. */
    fun find(executorInfoId: String): AgentModel {
        val id = aliases[executorInfoId] ?: executorInfoId
        val provider = ModelProvider.entries.find { it.id == id.substringBefore(':', "") }
        val modelId = id.substringAfter(':', "").trim()
        require(provider != null && modelId.isNotEmpty()) { "Unknown executorInfoId: $executorInfoId" }
        val llm = provider.definitions.models.find { it.id == modelId } ?: provider.template.copy(id = modelId)
        return AgentModel(provider, llm)
    }
}
