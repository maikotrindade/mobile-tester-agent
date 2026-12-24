package server

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsRoutesTest {

    private fun routes(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            configureHTTP()
            configureRouting()
        }
        block()
    }

    private suspend fun ApplicationTestBuilder.postJson(path: String, body: String) = client.post(path) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    @Test
    fun `a saved key unlocks its provider and is never returned`() = routes {
        val key = "test-key-not-real"
        assertEquals(HttpStatusCode.OK, postJson("/api-keys", """{"provider":"mistral","apiKey":"$key"}""").status)

        val models = client.get("/models").bodyAsText()
        assertTrue("\"keySource\": \"settings\"" in models)
        assertFalse(key in models)

        val saved = postJson("/config", """{"executorInfoId":"mistral:mistral-large-latest"}""")
        assertEquals(HttpStatusCode.OK, saved.status, saved.bodyAsText())
    }

    @Test
    fun `a local model needs no key`() = routes {
        assertEquals(HttpStatusCode.OK, postJson("/config", """{"executorInfoId":"QWEN36B"}""").status)
    }

    @Test
    fun `bad keys are rejected without echoing them`() = routes {
        listOf(
            """{"provider":"nope","apiKey":"secret-value"}""",
            """{"provider":"ollama","apiKey":"secret-value"}""",
            """{"provider":"mistral","apiKey":" "}""",
            """{"provider":"mistral","apiKey":["secret-value"]}""",
        ).forEach {
            val response = postJson("/api-keys", it)
            assertEquals(HttpStatusCode.BadRequest, response.status, it)
            assertFalse("secret-value" in response.bodyAsText())
        }
    }
}
