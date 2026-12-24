package server

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlinx.serialization.json.Json
import server.model.ValidationResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ValidateRouteTest {
    private fun serve(test: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application { module() }
        test()
    }

    private suspend fun ApplicationTestBuilder.send(path: String, body: String) = client.post(path) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    @Test
    fun `validates without running`() = serve {
        val response = send("/validate-test", """{"goal":"Login","packageName":"nope","steps":["Verify 'Home'"]}""")
        assertEquals(HttpStatusCode.OK, response.status)
        val result = Json.decodeFromString<ValidationResult>(response.bodyAsText())
        assertEquals(listOf("Invalid packageName: nope"), result.errors)
    }

    @Test
    fun `run-test refuses an invalid scenario`() = serve {
        val response = send("/run-test", """{"goal":"","packageName":"com.app","steps":[]}""")
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("Missing goal\nMissing steps", response.bodyAsText())
    }

    @Test
    fun `a bad body is a client error, and is not echoed`() = serve {
        for (path in listOf("/validate-test", "/run-test")) {
            val response = send(path, """{"goal":"x","secrets":["hunter2"],"steps":oops}""")
            assertEquals(HttpStatusCode.BadRequest, response.status, path)
            assertFalse("hunter2" in response.bodyAsText(), response.bodyAsText())
        }
    }
}
