package agent.tool.mobile.test.utils

import agent.tool.mobile.health.LoopGuard

object UiAutomatorUtils {

    private const val DUMP_PATH = "/sdcard/window_dump.xml"

    private const val SLOW_SCREEN_MS = 700L
    private const val MAX_DIFF_CHARS = 2500
    private const val CHANGES_UNKNOWN = "The screen could not be read afterwards. Call perceiveScreen."

    const val SCREEN_UNREADABLE = "ERROR: could not read the screen — wait(1000) and try again"

    private val NOISE_ATTRS = Regex(
        " (?:index|package|class|checkable|checked|focusable|focused|scrollable|" +
                "long-clickable|password|selected|NAF|instance|rotation)=\"[^\"]*\""
    )

    fun dumpUiHierarchy(): String {
        val raw = dumpUiHierarchyRaw()
        if (raw.startsWith("ERROR:")) return raw
        return NOISE_ATTRS.replace(raw, "")
    }

    /**
     * Raw uiautomator XML — keeps every attribute. The old dump is removed first, so a failed dump
     * cannot return an earlier screen. Animated screens can fail once, hence the second try.
     */
    fun dumpUiHierarchyRaw(): String {
        var output = ""
        repeat(2) {
            output = AdbUtils.runAdb(
                "shell", "rm -f $DUMP_PATH; uiautomator dump $DUMP_PATH >/dev/null; cat $DUMP_PATH"
            )
            val start = output.indexOf("<?xml")
            if (start >= 0 && output.contains("</hierarchy>")) {
                return output.substring(start).also(LoopGuard::onScreen)
            }
        }
        return "ERROR: could not read the screen: ${output.take(200)}"
    }

    /** The current screen as nodes, or null when the device could not report it. */
    fun readScreen(): List<UiNode>? = UiHierarchy.parse(dumpUiHierarchyRaw())

    fun getScreenSize(): Pair<Int, Int>? {
        val output = AdbUtils.runAdb("shell", "wm", "size")
        val match = Regex("(\\d+)x(\\d+)").find(output) ?: return null
        return match.groupValues[1].toInt() to match.groupValues[2].toInt()
    }

    /**
     * Finds UI nodes whose chosen attribute contains [text] (case-insensitive substring; whole-value
     * matches win). Returns null when the screen could not be read, which is not the same as "no match".
     */
    fun findUiElementsByText(text: String, selectorType: String = "any"): List<UiMatchResult>? =
        readScreen()?.let { nodes ->
            UiHierarchy.find(nodes, text, selectorType).map { UiMatchResult(it.value, it.node.cx, it.node.cy) }
        }

    private val REF_RE = Regex("@e(\\d+)")
    private var refs = ScreenRefs()

    /** Forgets every ref. Call when a run starts. */
    fun resetRefs() {
        refs = ScreenRefs()
    }

    /** The current screen with refs, or null when it could not be read. */
    fun readElements(): List<ScreenElement>? = readScreen()?.let { refs.update(ScreenSnapshot.of(it)) }

    /**
     * Appends what [result]'s action changed on screen, compared with the last time it was read.
     * Reading waits for the screen to go idle. A screen that has not changed yet gets a second look.
     */
    fun withChanges(result: String): String {
        if (!result.startsWith("OK") && !result.startsWith("TAPPED")) return result
        val before = refs.current
        var diff = ScreenDiff.between(before, readElements() ?: return "$result\n$CHANGES_UNKNOWN")
        if (diff.isEmpty) {
            Thread.sleep(SLOW_SCREEN_MS)
            diff = ScreenDiff.between(before, readElements() ?: return "$result\n$CHANGES_UNKNOWN")
        }
        return if (diff.isEmpty) "$result\nNo visible change." else "$result\nChanged on screen:\n${diff.render(MAX_DIFF_CHARS)}"
    }

    private fun findRef(ref: String): TargetLookup {
        val number = REF_RE.matchEntire(ref)!!.groupValues[1].toInt()
        val elements = readElements() ?: return TargetLookup.Problem(SCREEN_UNREADABLE)
        val element = elements.firstOrNull { it.ref == number }
            ?: return TargetLookup.Problem("NOT_FOUND: $ref is no longer on screen — call perceiveScreen for current refs")
        return TargetLookup.Found(UiMatch(element.node, element.label.ifEmpty { ref }, exact = true))
    }

    /** Finds the one element an action should hit, or returns a [TargetLookup.Problem] to hand to the agent. */
    fun findTarget(text: String, selectorType: String = "any", position: Int = -1): TargetLookup {
        if (REF_RE.matches(text)) return findRef(text)
        val nodes = readScreen() ?: return TargetLookup.Problem(SCREEN_UNREADABLE)
        refs.update(ScreenSnapshot.of(nodes))
        return chooseTarget(nodes, text, selectorType, position)
    }

    fun chooseTarget(nodes: List<UiNode>, text: String, selectorType: String, position: Int): TargetLookup {
        val matches = UiHierarchy.pressTargets(nodes, UiHierarchy.find(nodes, text, selectorType))
        return when {
            matches.isEmpty() ->
                TargetLookup.Problem("NOT_FOUND: no element matches '$text' (selectorType=$selectorType)")
            position in matches.indices -> TargetLookup.Found(matches[position])
            matches.size == 1 -> TargetLookup.Found(matches.single())
            else -> TargetLookup.Problem(
                "AMBIGUOUS: ${matches.size} matches for '$text' — retry with one of these positions:\n" +
                        matches.withIndex().joinToString("\n") { (i, m) ->
                            "position=$i '${m.value}' at (${m.node.cx},${m.node.cy})"
                        }
            )
        }
    }

    fun tapMatch(match: UiMatch): String {
        val (x, y) = match.node.cx to match.node.cy
        val result = AdbUtils.runAdb("shell", "input", "tap", x.toString(), y.toString())
        return if (result.contains("Error")) "ERROR: tap failed: $result" else "TAPPED: ($x,$y) on '${match.value}'"
    }

    fun inputTextBySelector(selector: String, text: String, selectorType: String = "any"): String {
        return try {
            val target = when (val found = findTarget(selector, selectorType)) {
                is TargetLookup.Problem -> return found.message
                is TargetLookup.Found -> found.match
            }
            val tapResult = tapMatch(target)
            if (tapResult.startsWith("ERROR")) return tapResult
            val encodedText = text.replace(" ", "%s")
            val inputResult = AdbUtils.runAdb("shell", "input", "text", encodedText)
            if (inputResult.contains("Error")) "ERROR: input text failed: $inputResult"
            else "OK: typed '$text' into '$selector'"
        } catch (e: Exception) {
            "ERROR: ${e.message}"
        }
    }

    fun tapByCoordinates(x: Int, y: Int): String {
        val tapResult = AdbUtils.runAdb("shell", "input", "tap", x.toString(), y.toString())
        return when {
            tapResult.isBlank() -> "TAPPED: ($x,$y)"
            tapResult.contains("Error") -> "ERROR: tap failed: $tapResult"
            else -> "TAPPED: ($x,$y) output=$tapResult"
        }
    }

    private fun swipeScreen(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Int): String {
        return AdbUtils.runAdb(
            "shell", "input", "swipe",
            startX.toString(), startY.toString(), endX.toString(), endY.toString(), durationMs.toString()
        )
    }

    /**
     * Vertical scroll. Adapts start coordinates to actual screen size.
     * Positive distance = scroll up (swipe up); negative = scroll down.
     */
    fun scrollScreenVertically(distance: Int = 1000, durationMs: Int = 300): String {
        val (width, height) = getScreenSize() ?: (1080 to 1920)
        val startX = width / 2
        val startY = if (distance > 0) (height * 0.75).toInt() else (height * 0.25).toInt()
        val endY = (startY - distance).coerceIn(0, height)
        val result = swipeScreen(startX, startY, startX, endY, durationMs)
        return if (result.contains("Error")) "ERROR: vertical scroll failed: $result"
        else "OK: scrolled vertically distance=$distance"
    }

    /**
     * Horizontal scroll. Adapts start coordinates to actual screen size.
     * Positive distance = scroll right; negative = scroll left.
     */
    fun scrollScreenHorizontally(distance: Int = 1000, durationMs: Int = 300): String {
        val (width, height) = getScreenSize() ?: (1080 to 1920)
        val startY = height / 2
        val startX = if (distance > 0) (width * 0.25).toInt() else (width * 0.75).toInt()
        val endX = (startX + distance).coerceIn(0, width)
        val result = swipeScreen(startX, startY, endX, startY, durationMs)
        return if (result.contains("Error")) "ERROR: horizontal scroll failed: $result"
        else "OK: scrolled horizontally distance=$distance"
    }
}

sealed interface TargetLookup {
    data class Found(val match: UiMatch) : TargetLookup
    data class Problem(val message: String) : TargetLookup
}
