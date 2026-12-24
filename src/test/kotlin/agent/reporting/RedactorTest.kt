package agent.reporting

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RedactorTest {

    @Test
    fun `masks declared values, longest first`() {
        val redactor = Redactor(listOf("abc", "abc123", " "))
        assertEquals("Type <redacted> then <redacted>", redactor.redact("Type abc123 then abc"))
    }

    @Test
    fun `masks credentials by shape`() {
        val redactor = Redactor()
        assertEquals("Authorization: <redacted>", redactor.redact("Authorization: Bearer x.y"))
        assertEquals("api_key=<redacted>, ok", redactor.redact("api_key=s3cr3t, ok"))
        assertEquals("open app://login?<redacted> now", redactor.redact("open app://login?code=1&t=2 now"))
        assertEquals("""{"text":"Token: <redacted>","id":"a"}""", redactor.redact("""{"text":"Token: abc","id":"a"}"""))
    }

    @Test
    fun `leaves ordinary text alone`() {
        val text = "Step 1: PASS — tapped 'Forgot password' at https://example.com/help"
        assertEquals(text, Redactor().redact(text))
    }

    @Test
    fun `masks text typed into a password field, then wherever it shows up`() {
        val redactor = Redactor()
        val call = ToolCall("inputText", mapOf("fieldSelector" to "password_field", "text" to "hunter2"), "OK: typed 'hunter2' into 'password_field'")
        val masked = redactor.redact(call)
        assertEquals(mapOf("fieldSelector" to "password_field", "text" to "<redacted>"), masked.args)
        assertEquals("OK: typed '<redacted>' into 'password_field'", masked.result)
        assertEquals("Enter <redacted>", redactor.redact("Enter hunter2"))
    }

    @Test
    fun `a short secret is masked in its own call only`() {
        val redactor = Redactor()
        val masked = redactor.redact(ToolCall("inputText", mapOf("fieldSelector" to "PIN", "text" to "12"), "OK: typed '12' into 'PIN'"))
        assertEquals("OK: typed '<redacted>' into 'PIN'", masked.result)
        assertEquals("12 items", redactor.redact("12 items"))
    }

    @Test
    fun `ordinary fields are kept`() {
        val call = ToolCall("inputText", mapOf("fieldSelector" to "shipping address", "text" to "Main St"), "OK: typed 'Main St' into 'shipping address'")
        assertEquals(call, Redactor().redact(call))
    }

    @Test
    fun `a secret typed through a screen ref is masked, also in the listed changes`() {
        fun redact(result: String) = Redactor().redact(
            ToolCall("inputText", mapOf("fieldSelector" to "@e5", "text" to "1234"), result)
        )
        val otp = redact("OK: typed '1234' into 'OTP code'\nChanged on screen:\n~ @e5 [input] \"OTP code\" value=\"1234\" (1,2)")
        assertFalse("1234" in otp.toString(), otp.toString())
        val password = redact("OK: typed '1234' into 'Unlock' (password field)")
        assertFalse("1234" in password.toString(), password.toString())
    }
}
