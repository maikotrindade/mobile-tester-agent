package agent.model

import agent.tool.mobile.test.SecretTools
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class CredentialsTest {
    private val credentials = Credentials(mapOf("login.user" to "sam", "login.password" to "sam<Hunter2>"))

    @Test
    fun `shows the name where the value was, also in a screen dump or a cut label`() {
        assertEquals("typed '<login.password>' as <login.user>", credentials.hide("typed 'sam<Hunter2>' as Sam"))
        assertEquals("""text="<login.password>"""", credentials.hide("""text="sam&lt;Hunter2&gt;""""))
        assertEquals("label <login.password>", credentials.hide("label sam<Hun…"))
    }

    @Test
    fun `hides a value with quotes and backslashes in a JSON result`() {
        val value = """p"a\ss'1"""
        assertEquals(""""typed '<pass>'"""", Credentials(mapOf("pass" to value)).hide(Json.encodeToString("typed '$value'")))
    }

    @Test
    fun `refuses values that the model would read or that cannot be hidden, without quoting them`() {
        val values = mapOf("pass" to "hunter2", "a b" to "value1", "pin" to "12")
        val errors = Credentials.errors(values, texts = listOf("Enter password Hunter2"))
        assertEquals(3, errors.size)
        assertFalse(errors.any { "hunter2" in it.lowercase() || "value1" in it })
        assertEquals(emptyList(), Credentials.errors(mapOf("pass" to "hunter2"), listOf("Enter pass")))
    }

    @Test
    fun `an unknown name lists the names, not the values`() {
        val result = SecretTools(credentials).typeSecret("Password", "nope")
        assertContains(result, "ERROR: there is no credential named 'nope'. Available: login.user, login.password")
    }
}
