package server

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.Test
import kotlin.test.assertEquals

class ExploreRoutesTest {

    @Test
    fun `refuses to replay a run that is gone`() = testApplication {
        application {
            configureHTTP()
            configureRouting()
        }
        val response = client.post("/runs/20200101-000000-000/replay")
        assertEquals(HttpStatusCode.NotFound to "Run not found", response.status to response.bodyAsText())
    }

    /** Every case is refused before a device or a model is used. */
    @Test
    fun `refuses requests that cannot run`() = testApplication {
        application {
            configureHTTP()
            configureRouting()
        }
        mapOf(
            """{"packageName":" "}""" to "Missing packageName",
            """{"packageName":"com.app"}""" to "Missing goal or persona",
            """{"packageName":"com.app","persona":"nobody"}""" to "Unknown persona: nobody",
            """{"packageName":"com.app","goal":"g","maxActions":1000}""" to "maxActions must be between 5 and 100"
        ).forEach { (body, message) ->
            val response = client.post("/explore") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            assertEquals(HttpStatusCode.BadRequest to message, response.status to response.bodyAsText())
        }
    }
}
