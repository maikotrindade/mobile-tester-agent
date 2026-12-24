package agent.tool.mobile.test.utils

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** One node of the screen's UI hierarchy. [parent] is the index of the parent node, or -1. */
data class UiNode(
    val index: Int,
    val parent: Int,
    val text: String,
    val desc: String,
    val id: String,
    val className: String,
    val packageName: String,
    val clickable: Boolean,
    val longClickable: Boolean,
    val focusable: Boolean,
    val focused: Boolean,
    val enabled: Boolean,
    val selected: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val scrollable: Boolean,
    val password: Boolean,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val cx: Int get() = (left + right) / 2
    val cy: Int get() = (top + bottom) / 2
    val hasArea: Boolean get() = right > left && bottom > top
    val isInput: Boolean get() = className.endsWith("EditText") || className.contains("AutoComplete")
}

object UiHierarchy {

    private val BOUNDS_RE = Regex("\\[(-?\\d+),(-?\\d+)]\\[(-?\\d+),(-?\\d+)]")

    /** Parses uiautomator XML into nodes in document order. Returns null when [xml] is not a hierarchy. */
    fun parse(xml: String): List<UiNode>? {
        val root = try {
            DocumentBuilderFactory.newInstance().apply {
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8))).documentElement
        } catch (_: Exception) {
            return null
        }
        if (root.tagName != "hierarchy") return null

        val out = mutableListOf<UiNode>()
        fun visit(el: Element, parent: Int) {
            var self = parent
            if (el.tagName == "node") {
                self = out.size
                out.add(el.toUiNode(self, parent))
            }
            val kids = el.childNodes
            for (i in 0 until kids.length) (kids.item(i) as? Element)?.let { visit(it, self) }
        }
        visit(root, -1)
        return out
    }

    private fun Element.toUiNode(index: Int, parent: Int): UiNode {
        fun flag(name: String) = getAttribute(name) == "true"
        val b = BOUNDS_RE.matchEntire(getAttribute("bounds"))?.groupValues?.drop(1)?.map { it.toInt() }
            ?: listOf(0, 0, 0, 0)
        return UiNode(
            index = index,
            parent = parent,
            text = getAttribute("text"),
            desc = getAttribute("content-desc"),
            id = getAttribute("resource-id"),
            className = getAttribute("class"),
            packageName = getAttribute("package"),
            clickable = flag("clickable"),
            longClickable = flag("long-clickable"),
            focusable = flag("focusable"),
            focused = flag("focused"),
            enabled = flag("enabled"),
            selected = flag("selected"),
            checkable = flag("checkable"),
            checked = flag("checked"),
            scrollable = flag("scrollable"),
            password = flag("password"),
            left = b[0], top = b[1], right = b[2], bottom = b[3]
        )
    }

    /**
     * Nodes whose chosen attribute contains [query], ignoring case. When some nodes match the whole
     * value, only those are returned, so "Home" does not also hit "home_button".
     *
     * @param selectorType one of "text" | "content-desc" | "resource-id" | "any".
     */
    fun find(nodes: List<UiNode>, query: String, selectorType: String = "any"): List<UiMatch> {
        val wanted = query.trim()
        if (wanted.isEmpty()) return emptyList()
        val matches = nodes.filter { it.hasArea }.mapNotNull { node ->
            val values = when (selectorType.lowercase()) {
                "text" -> listOf(node.text)
                "content-desc" -> listOf(node.desc)
                "resource-id" -> listOf(node.id)
                else -> listOf(node.text, node.desc, node.id)
            }
            val exact = values.firstOrNull { it.isExactly(wanted) }
            val value = exact ?: values.firstOrNull { it.contains(wanted, ignoreCase = true) }
            value?.let { UiMatch(node, it, exact != null) }
        }
        return matches.filter { it.exact }.ifEmpty { matches }
    }

    /**
     * [matches] reduced to one per thing you can press. A button's label and its icon often both match,
     * and tapping either does the same. When some matches can be pressed, plain text is left out.
     */
    fun pressTargets(nodes: List<UiNode>, matches: List<UiMatch>): List<UiMatch> {
        val byControl = matches.groupBy { pressable(nodes, it.node)?.index }
        val pressable = byControl.filterKeys { it != null }.values.map { it.first() }
        return pressable.ifEmpty { matches }
    }

    /** [node] itself or its nearest ancestor that reacts to a press. */
    private fun pressable(nodes: List<UiNode>, node: UiNode): UiNode? =
        generateSequence(node) { nodes.getOrNull(it.parent) }.firstOrNull { it.clickable || it.longClickable }

    private fun String.isExactly(wanted: String) =
        trim().equals(wanted, ignoreCase = true) || substringAfterLast(":id/", "").equals(wanted, ignoreCase = true)
}

data class UiMatch(val node: UiNode, val value: String, val exact: Boolean)
