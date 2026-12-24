package agent.assertion

import agent.tool.mobile.test.utils.AdbUtils
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Reads the device screen without going through the agent's tools, so its result is independent evidence. */
object FinalScreen {
    private const val REMOTE = "/sdcard/final_screen.xml"

    /** Every text, content description and resource id on screen, or null when it cannot be read. */
    fun read(): List<String>? {
        AdbUtils.runAdb("shell", "rm", "-f", REMOTE) // so a failed dump cannot return an older screen
        AdbUtils.runAdb("shell", "uiautomator", "dump", REMOTE)
        return parse(AdbUtils.runAdb("shell", "cat", REMOTE))
    }

    fun parse(xml: String): List<String>? {
        val start = xml.indexOf("<?xml").takeIf { it >= 0 } ?: xml.indexOf("<hierarchy").takeIf { it >= 0 } ?: return null
        val document = runCatching {
            DocumentBuilderFactory.newInstance()
                .apply { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                .newDocumentBuilder()
                .parse(ByteArrayInputStream(xml.substring(start).toByteArray()))
        }.getOrNull() ?: return null
        val nodes = document.getElementsByTagName("node")
        return (0 until nodes.length).flatMap { i ->
            val node = nodes.item(i) as Element
            listOf("text", "content-desc", "resource-id").map(node::getAttribute).filter { it.isNotEmpty() }
        }
    }
}
