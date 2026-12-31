package agent.tool.mobile.test.utils

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/** The program works, but could not do this. */
class RefusedException(message: String) : IOException(message)

/** One conversation with the program in `device/screen-reader`: a line asks for something, the answer is a text. */
class ScreenReaderSession(
    private val input: InputStream,
    private val output: OutputStream,
    private val timeoutMs: Long = 15_000
) {
    /** Waits until the program is connected. Throws when it does not start. */
    fun awaitReady() = within { check(line() == "READY") { "the screen reader did not start" } }

    /** The screen as `uiautomator dump` writes it. Throws when it could not be read. */
    fun read(): String = ask("")

    /** Replaces the text of the focused field and returns what it holds then. Throws [RefusedException] when it cannot. */
    fun type(text: String): String = ask("TYPE " + Base64.getEncoder().encodeToString(text.toByteArray()))

    private fun ask(request: String): String = within {
        output.write("$request\n".toByteArray())
        output.flush()
        val header = line()
        val size = header.removePrefix("OK ").toIntOrNull() ?: throw RefusedException(header.removePrefix("ERROR "))
        val xml = input.readNBytes(size)
        check(xml.size == size) { "the answer was cut short" }
        xml.toString(Charsets.UTF_8)
    }

    private fun line(): String {
        val bytes = generateSequence { input.read().takeIf { it >= 0 && it != '\n'.code }?.toByte() }
        return bytes.toList().toByteArray().toString(Charsets.UTF_8).trim()
    }

    /** A read from a process cannot be interrupted, so it runs on a thread of its own. */
    private fun <T> within(block: () -> T): T {
        val result = CompletableFuture<T>()
        Thread { runCatching(block).fold(result::complete, result::completeExceptionally) }
            .apply { isDaemon = true }.start()
        return result.get(timeoutMs, TimeUnit.MILLISECONDS)
    }
}

/**
 * Reads the screen through a program that stays on the device during a run. `uiautomator dump` starts from
 * scratch each time and waits a full second, which makes it many times slower.
 *
 * Android allows one such connection at a time: while this one is open, `uiautomator dump` fails.
 */
object ScreenReader {
    private const val RESOURCE = "/device/screen-reader.dex"
    private const val REMOTE = "/data/local/tmp/mobile-tester-screen-reader.dex"
    private const val MAX_FAILURES = 2
    private const val EXIT_MS = 3_000L

    private var enabled = false
    private var failures = 0
    private var process: Process? = null
    private var session: ScreenReaderSession? = null

    /** Allows reading until [close]. The program starts with the first read. */
    @Synchronized
    fun open() {
        close()
        enabled = true
        failures = 0
    }

    /** The screen's XML, or null when it has to be read with `uiautomator dump`, which is then free to run. */
    @Synchronized
    fun read(): String? {
        if (!enabled || failures >= MAX_FAILURES) return null
        return try {
            (session ?: start()).read()
        } catch (e: Exception) {
            failures++
            println("Screen reader failed, using uiautomator dump: ${e.cause?.message ?: e.message ?: e}")
            disconnect()
            null
        }
    }

    /**
     * Replaces the text of the focused field, with any characters. `adb shell input text` only knows plain ASCII.
     * Returns what the field holds then. Throws when nothing was typed.
     */
    @Synchronized
    fun type(text: String): String {
        if (!enabled || failures >= MAX_FAILURES) throw IOException("the program on the device is not running")
        try {
            return (session ?: start()).type(text)
        } catch (e: Exception) {
            val cause = (e as? ExecutionException)?.cause ?: e
            if (cause !is RefusedException) {
                failures++
                disconnect()
            }
            throw IOException(cause.message ?: cause.toString())
        }
    }

    @Synchronized
    fun close() {
        enabled = false
        disconnect()
    }

    private fun start(): ScreenReaderSession {
        val dex = File.createTempFile("screen-reader", ".dex")
        try {
            val source = checkNotNull(javaClass.getResourceAsStream(RESOURCE)) { "$RESOURCE is missing" }
            source.use { from -> dex.outputStream().use { from.copyTo(it) } }
            val pushed = AdbUtils.runAdb("push", dex.path, REMOTE)
            check("error" !in pushed.lowercase()) { pushed }
        } finally {
            dex.delete()
        }
        val started = AdbUtils.startAdb(
            "shell", "CLASSPATH=/system/framework/uiautomator.jar:$REMOTE exec app_process /system/bin ScreenReaderMain"
        )
        process = started
        return ScreenReaderSession(started.inputStream, started.outputStream).also {
            it.awaitReady()
            session = it
        }
    }

    /** The program ends when its input closes. Waiting for that frees the connection for `uiautomator dump`. */
    private fun disconnect() {
        process?.let {
            runCatching { it.outputStream.close() }
            if (!it.waitFor(EXIT_MS, TimeUnit.MILLISECONDS)) it.destroyForcibly()
        }
        process = null
        session = null
    }
}
