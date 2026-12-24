package agent.tool.mobile.health

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val area get() = width.toLong() * height
    val cx get() = (left + right) / 2
    val cy get() = (top + bottom) / 2
}

/** Reads a raw uiautomator dump. The dump holds text written by the app, so DOCTYPEs are refused. */
object UiTree {
    private val BOUNDS = Regex("""\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]""")

    /** The `<hierarchy>` element, or null when [xml] is not a readable dump. */
    fun parse(xml: String): Element? = try {
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val builder = factory.newDocumentBuilder().apply { setErrorHandler(null) }
        builder.parse(ByteArrayInputStream(xml.toByteArray())).documentElement
    } catch (_: Exception) {
        null
    }

    fun children(element: Element): List<Element> =
        (0 until element.childNodes.length).mapNotNull { element.childNodes.item(it) as? Element }

    /** Every node under [element], in document order. */
    fun descendants(element: Element): Sequence<Element> = sequence {
        for (child in children(element)) {
            yield(child)
            yieldAll(descendants(child))
        }
    }

    fun bounds(node: Element): Bounds? = BOUNDS.matchEntire(node.getAttribute("bounds"))
        ?.groupValues?.drop(1)?.map { it.toIntOrNull() ?: return null }
        ?.let { (left, top, right, bottom) -> Bounds(left, top, right, bottom) }
        ?.takeIf { it.width > 0 && it.height > 0 }

    /** What a screen reader would say for [node]: its own text or description, else its first descendant's. */
    fun name(node: Element): String = (sequenceOf(node) + descendants(node))
        .flatMap { sequenceOf(it.getAttribute("text"), it.getAttribute("content-desc")) }
        .map { it.trim().replace(Regex("""\s+"""), " ") }
        .firstOrNull { it.isNotEmpty() }
        .orEmpty()

    /** Status and navigation bars: not part of the app, and the clock changes on its own. */
    fun isSystemUi(node: Element) = node.getAttribute("package") == "com.android.systemui"
}
