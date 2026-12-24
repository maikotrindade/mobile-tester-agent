package agent.executor

import ai.koog.prompt.llm.LLMCapability
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModelCatalogTest {

    @Test
    fun `every provider lists unique models that can call tools`() {
        ModelProvider.entries.forEach { provider ->
            val models = ModelCatalog.models(provider)
            assertTrue(models.isNotEmpty(), provider.id)
            assertTrue(models.all { it.llm.supports(LLMCapability.Tools) }, provider.id)
            assertEquals(models.size, models.distinctBy { it.id }.size, provider.id)
        }
    }

    @Test
    fun `every listed id and alias resolves`() {
        ModelProvider.entries.flatMap(ModelCatalog::models).forEach { assertEquals(it, ModelCatalog.find(it.id)) }
        ModelCatalog.aliases.forEach { (alias, id) ->
            val model = ModelCatalog.find(alias)
            assertEquals(id, model.id)
            assertTrue(model in ModelCatalog.models(model.provider), alias)
        }
    }

    @Test
    fun `retired Claude models are not offered`() {
        val ids = ModelCatalog.models(ModelProvider.ANTHROPIC).map { it.llm.id }
        assertEquals("claude-opus-5-6", ids.first())
        assertFalse("claude-sonnet-4-5" in ids)
    }

    @Test
    fun `an id Koog does not list is accepted, colons included`() {
        val model = ModelCatalog.find("ollama:some-model:7b")
        assertEquals("some-model:7b", model.llm.id)
        assertTrue(model.llm.supports(LLMCapability.Tools))
    }

    @Test
    fun `ids without a known provider or model are rejected`() {
        listOf("", "nope", "nope:model", "anthropic:", ":x").forEach {
            assertFailsWith<IllegalArgumentException>(it) { ModelCatalog.find(it) }
        }
    }

    @Test
    fun `temperature and compression follow what each model accepts`() {
        assertTrue(ModelCatalog.find("anthropic:claude-haiku-4-5").supportsTemperature)
        assertFalse(ModelCatalog.find("anthropic:claude-opus-4-7").supportsTemperature)
        assertFalse(ModelCatalog.find("openai:gpt-5.6-sol").supportsTemperature)
        assertTrue(ModelCatalog.find("google:gemini-3.7-flash").supportsTemperature)
        assertTrue(ModelCatalog.find("anthropic:claude-opus-5").supportsCompression)
        assertFalse(ModelCatalog.find("anthropic:claude-opus-5-6").supportsCompression)
    }
}
