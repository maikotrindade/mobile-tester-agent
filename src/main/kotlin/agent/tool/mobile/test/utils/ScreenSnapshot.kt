package agent.tool.mobile.test.utils

/** One line of the screen as the agent sees it. [ref] stays with the element for as long as it is on screen. */
data class ScreenElement(
    val ref: Int,
    val depth: Int,
    val role: String,
    val label: String,
    val value: String,
    val states: List<String>,
    val node: UiNode
) {
    val shortId: String get() = node.id.substringAfterLast('/')

    /** What to call it in a result. The ref comes last, because it means nothing in another run. */
    val name: String get() = label.ifEmpty { node.id }.ifEmpty { "@e$ref" }

    fun describe(): String = buildString {
        append("@e").append(ref).append(" [").append(role).append(']')
        if (label.isNotEmpty()) append(" \"").append(label).append('"')
        if (value.isNotEmpty()) append(" value=\"").append(value).append('"')
        if (shortId.isNotEmpty()) append(" id=").append(shortId)
        if (states.isNotEmpty()) append(" ").append(states.joinToString(" "))
        append(" (").append(node.cx).append(',').append(node.cy).append(')')
    }
}

object ScreenSnapshot {
    private const val MAX_LABEL = 160

    /** Stands between the labels of one control. No single element on screen holds the joined text. */
    const val LABEL_SEPARATOR = " · "
    const val SYSTEM_UI = "com.android.systemui"

    /**
     * Reduces the hierarchy to what a tester would point at: controls, inputs, scroll areas and text.
     * A control takes the labels inside it, so a button is one line instead of a box, an icon and a text.
     * Refs are 0 here; [ScreenRefs] assigns them.
     */
    fun of(nodes: List<UiNode>): List<ScreenElement> {
        val children = nodes.groupBy { it.parent }
        val out = mutableListOf<ScreenElement>()

        fun visit(node: UiNode, depth: Int) {
            if (node.packageName == SYSTEM_UI) return
            val kids = children[node.index].orEmpty()
            val inside = if (node.isControl) absorbed(node, children) else emptyList()
            val keep = node.hasArea &&
                    (node.isControl || node.scrollable || node.text.isNotBlank() || node.desc.isNotBlank())
            if (keep) out.add(node.toElement(depth, inside))
            val hidden = inside.mapTo(mutableSetOf()) { it.index }
            fun descend(list: List<UiNode>) {
                for (kid in list) if (kid.index in hidden) descend(children[kid.index].orEmpty())
                else visit(kid, if (keep) depth + 1 else depth)
            }
            descend(kids)
        }
        children[-1].orEmpty().forEach { visit(it, 0) }
        return out
    }

    fun render(elements: List<ScreenElement>, maxChars: Int): String {
        val sb = StringBuilder()
        elements.forEachIndexed { i, element ->
            val line = "  ".repeat(element.depth.coerceAtMost(6)) + element.describe()
            if (sb.length + line.length > maxChars) {
                return sb.append("\n… ").append(elements.size - i)
                    .append(" more not listed. Use findUiElementsByText to look for something specific.").toString()
            }
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(line)
        }
        return sb.toString()
    }

    private val UiNode.isControl: Boolean get() = clickable || longClickable || checkable || isInput

    /** Nodes inside [control] that only describe it. Nested controls and scroll areas keep their own line. */
    private fun absorbed(control: UiNode, children: Map<Int, List<UiNode>>): List<UiNode> = buildList {
        fun collect(node: UiNode) {
            for (kid in children[node.index].orEmpty()) {
                if (kid.isControl || kid.scrollable) continue
                add(kid)
                collect(kid)
            }
        }
        collect(control)
    }

    private fun UiNode.toElement(depth: Int, inside: List<UiNode>): ScreenElement {
        val own = if (isInput) listOf(desc) else listOf(text, desc)
        val label = (own + inside.flatMap { listOf(it.text, it.desc) })
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(LABEL_SEPARATOR)
        val states = buildList {
            if (!enabled) add("disabled")
            if (checkable) add(if (checked) "checked" else "unchecked")
            if (selected) add("selected")
            if (focused && isInput) add("focused")
            if (scrollable) add("scrollable")
        }
        return ScreenElement(
            ref = 0,
            depth = depth,
            role = role(inside),
            label = if (label.length > MAX_LABEL) label.take(MAX_LABEL) + "…" else label,
            value = if (isInput) text else "",
            states = states,
            node = this
        )
    }

    /** Compose puts the widget class on an empty child of the pressable box, so look inside as well. */
    private fun UiNode.role(inside: List<UiNode>): String {
        val known = (listOf(this) + inside).firstNotNullOfOrNull { roleOf(it.className) }
        return when {
            isInput -> "input"
            known != null -> known
            isControl -> "button"
            scrollable -> "scroll"
            className.endsWith("ImageView") || text.isBlank() -> "image"
            else -> "text"
        }
    }

    private fun roleOf(className: String): String? {
        val c = className.substringAfterLast('.')
        return when {
            c.contains("Switch") || c.contains("ToggleButton") -> "switch"
            c.contains("CheckBox") -> "checkbox"
            c.contains("RadioButton") -> "radio"
            c.contains("SeekBar") -> "slider"
            c.contains("ProgressBar") -> "progress"
            c.contains("Spinner") -> "dropdown"
            c.contains("WebView") -> "webview"
            c.contains("Button") -> "button"
            c.contains("RecyclerView") || c == "ListView" || c == "GridView" -> "list"
            else -> null
        }
    }
}

/** What changed between two reads of the screen, matched by ref. Position alone is not a change. */
data class ScreenDiff(
    val added: List<ScreenElement>,
    val changed: List<ScreenElement>,
    val removed: List<ScreenElement>
) {
    val isEmpty: Boolean get() = added.isEmpty() && changed.isEmpty() && removed.isEmpty()

    fun render(maxChars: Int): String {
        val lines = changed.map { "~ ${it.describe()}" } + added.map { "+ ${it.describe()}" }
        val shown = lines.runningFold(0) { size, line -> size + line.length + 1 }.drop(1).count { it <= maxChars }
        return buildList {
            addAll(lines.take(shown))
            if (shown < lines.size) add("… ${lines.size - shown} more changes. Call perceiveScreen for the full list.")
            if (removed.isNotEmpty()) {
                val names = removed.map { it.label }.filter { it.isNotEmpty() }.distinct()
                val listed = names.take(MAX_REMOVED_NAMES).joinToString(", ") { "'${it.take(40)}'" }
                add("- ${removed.size} gone" + if (listed.isEmpty()) "" else ": $listed" + if (names.size > MAX_REMOVED_NAMES) ", …" else "")
            }
        }.joinToString("\n")
    }

    companion object {
        private const val MAX_REMOVED_NAMES = 6

        fun between(before: List<ScreenElement>, after: List<ScreenElement>): ScreenDiff {
            val old = before.associateBy { it.ref }
            val kept = after.mapTo(mutableSetOf()) { it.ref }
            return ScreenDiff(
                added = after.filter { it.ref !in old },
                changed = after.filter { now -> old[now.ref]?.let { it.value != now.value || it.states != now.states } == true },
                removed = before.filter { it.ref !in kept }
            )
        }
    }
}

/**
 * Gives elements their refs and keeps them across screen reads. An element keeps its ref while it can be
 * recognised with certainty; otherwise it gets a new one. Refs are never reused, so an old ref can
 * go missing but cannot point at something else.
 */
class ScreenRefs {
    /** The screen as last read. */
    var current: List<ScreenElement> = emptyList()
        private set
    private var lastRef = 0

    fun update(snapshot: List<ScreenElement>): List<ScreenElement> {
        val before = current.groupBy { it.identity() }
        val now = snapshot.groupBy { it.identity() }
        current = snapshot.map { element ->
            val old = before[element.identity()].orEmpty()
            val same = if (old.size == 1 && now[element.identity()]?.size == 1) old.single()
            else old.firstOrNull { it.node.left == element.node.left && it.node.top == element.node.top }
            element.copy(ref = same?.ref ?: ++lastRef)
        }
        return current
    }

    private fun ScreenElement.identity() = listOf(role, shortId, label)
}
