package agent.tool

import agent.tool.mobile.test.utils.RefusedException
import agent.tool.mobile.test.utils.ScreenReader
import agent.tool.mobile.test.utils.ScreenReaderSession
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ScreenReaderSessionTest {
    private fun session(answers: String, output: ByteArrayOutputStream = ByteArrayOutputStream()) =
        ScreenReaderSession(answers.byteInputStream(), output)

    @Test
    fun `reads one screen after another, counting bytes and not characters`() {
        val output = ByteArrayOutputStream()
        val session = session("READY\nOK 7\n<é\n/>\nOK 4\n<b/>", output)
        session.awaitReady()
        assertEquals("<é\n/>\n", session.read())
        assertEquals("<b/>", session.read())
        assertEquals("\n\n", output.toString())
    }

    @Test
    fun `an error, a cut answer and a closed stream all fail`() {
        assertFailsWith<Exception> { session("ERROR no active window\n").read() }
        assertFailsWith<Exception> { session("OK 10\n<a/>").read() }
        assertFailsWith<Exception> { session("").read() }
        assertFailsWith<Exception> { session("Error: could not find class\n").awaitReady() }
    }

    @Test
    fun `sends any text on one line, and a refusal is not a broken connection`() {
        val output = ByteArrayOutputStream()
        val session = session("OK 5\nÉ\n1\nERROR the field refused the text\n", output)
        assertEquals("É\n1\n", session.type("É\n1\n"))
        assertEquals("TYPE w4kKMQo=\n", output.toString())
        assertEquals("the field refused the text", (assertFailsWith<ExecutionException> { session.type("x") }.cause as RefusedException).message)
    }

    @Test
    fun `a silent device does not block the run`() {
        val silent = PipedInputStream(PipedOutputStream())
        assertFailsWith<TimeoutException> { ScreenReaderSession(silent, ByteArrayOutputStream(), timeoutMs = 50).read() }
    }

    @Test
    fun `nothing is started outside a run`() {
        ScreenReader.close()
        assertNull(ScreenReader.read())
        assertFailsWith<IOException> { ScreenReader.type("é") }
    }

    @Test
    fun `the program is packaged`() {
        assertNotNull(javaClass.getResourceAsStream("/device/screen-reader.dex"))
    }
}
