package agent.executor

import io.github.cdimascio.dotenv.dotenv
import java.util.concurrent.ConcurrentHashMap

/** Keys sent from Settings live in memory only and win over `.env`. They are never logged or returned. */
object ApiKeys {
    private val env = dotenv { ignoreIfMissing = true }
    private val session = ConcurrentHashMap<ModelProvider, String>()

    fun set(provider: ModelProvider, key: String) {
        require(provider.keyEnv != null) { "${provider.label} does not use an API key" }
        require(key.isNotBlank()) { "The API key is empty" }
        session[provider] = key.trim()
    }

    /** `settings`, `env`, or null when there is no key. */
    fun source(provider: ModelProvider): String? = when {
        session.containsKey(provider) -> "settings"
        fromEnv(provider) != null -> "env"
        else -> null
    }

    /** The provider's key, or an empty string for a provider that needs none. */
    fun require(provider: ModelProvider): String {
        if (provider.keyEnv == null) return ""
        return requireNotNull(session[provider] ?: fromEnv(provider)) {
            "No API key for ${provider.label}. Add it in Settings or set ${provider.keyEnv} in .env"
        }
    }

    private fun fromEnv(provider: ModelProvider): String? =
        provider.keyEnv?.let { env[it] }?.takeIf { it.isNotBlank() }
}
