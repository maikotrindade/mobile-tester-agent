package server

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class PersonaRoutesTest {

    private fun routes(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            configureHTTP()
            configureRouting()
        }
        block()
    }

    @Test
    fun `lists the personas`() = routes {
        assertContains(client.get("/personas").bodyAsText(), "\"large-text\"")
    }

    @Test
    fun `an unknown persona is refused before a run starts`() = routes {
        val response = client.post("/run-test") {
            contentType(ContentType.Application.Json)
            setBody("""{"goal":"g","packageName":"com.app","steps":["s"],"persona":"nobody"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertContains(response.bodyAsText(), "Unknown persona")
    }
}
