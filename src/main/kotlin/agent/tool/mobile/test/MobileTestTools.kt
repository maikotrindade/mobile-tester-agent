package agent.tool.mobile.test

import agent.tool.mobile.test.utils.AdbUtils
import agent.tool.mobile.test.utils.ScreenSnapshot
import agent.tool.mobile.test.utils.TargetLookup
import agent.tool.mobile.test.utils.UiAutomatorUtils
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import kotlinx.coroutines.delay

/**
 * All tools return strings prefixed with a STATUS token the agent can pattern-match:
 *   OK | TAPPED | VISIBLE | NOT_VISIBLE | NOT_FOUND | AMBIGUOUS | ERROR | TIMEOUT
 */
class MobileTestTools : ToolSet {

    private var scenarioStarted: Boolean = false

    @Tool
    @LLMDescription(
        "Connect the device/emulator and launch the target app via ADB. Call ONCE as the first action. " +
                "Connects ADB, wakes the screen, force-stops any stale instance, launches the package via monkey, " +
                "then verifies the package is foreground. After this returns OK the app IS open — do NOT tap " +
                "a launcher icon or home screen to open it. " +
                "Returns 'OK: launched <package> (foreground confirmed)' and what is on screen, or 'ERROR: ...'."
    )
    fun startTestingScenario(
        @LLMDescription("Android package name to launch, e.g. com.maikogram. Required.")
        appPackage: String
    ): String {
        if (scenarioStarted) {
            return "ERROR: startTestingScenario was already called this run — DO NOT call it again. " +
                    "The app is already launched. Proceed directly to Step 1 of the scenario."
        }
        if (appPackage.isBlank()) return "ERROR: appPackage is required"
        UiAutomatorUtils.resetRefs()
        val connect = AdbUtils.connectDevice()
        if (connect.contains("No devices") || connect.startsWith("Failed") || connect.startsWith("Error")) {
            return "ERROR: $connect"
        }
        AdbUtils.runAdb("shell", "input", "keyevent", "224") // KEYCODE_WAKEUP
        Thread.sleep(300)
        AdbUtils.runAdb("shell", "wm", "dismiss-keyguard")
        Thread.sleep(200)
        AdbUtils.runAdb("shell", "am", "force-stop", appPackage)
        Thread.sleep(200)
        val result = AdbUtils.launchAndVerify(appPackage)
        if (result.startsWith("OK")) scenarioStarted = true
        return UiAutomatorUtils.withChanges(result)
    }

    @Tool
    @LLMDescription(
        "Find UI elements whose text, content-desc, or resource-id contains the given string (case-insensitive, partial). " +
                "Use when you need to inspect candidates before tapping, or to verify presence. " +
                "Search text may differ slightly from on-screen text (case, partial, synonym) — try variations if empty. " +
                "An exact match hides partial ones. Returns 'OK: <n> match(es)' with one match per line, 'NOT_FOUND: ...', or 'ERROR: ...'."
    )
    fun findUiElementsByText(
        @LLMDescription("Text fragment to search for (case-insensitive substring match). Required — must be non-empty.")
        text: String = "",
        @LLMDescription("Attribute to filter on: 'text', 'content-desc', 'resource-id', or 'any' (default).")
        selectorType: String = "any"
    ): String {
        if (text.isBlank()) return "ERROR: findUiElementsByText requires a non-empty 'text'"
        val matches = UiAutomatorUtils.findUiElementsByText(text, selectorType)
            ?: return UiAutomatorUtils.SCREEN_UNREADABLE
        if (matches.isEmpty()) return "NOT_FOUND: no element matches '$text' (selectorType=$selectorType)"
        return matches.withIndex().joinToString("\n", prefix = "OK: ${matches.size} match(es)\n") { (i, m) ->
            "position=$i '${m.value}' at (${m.cx},${m.cy})"
        }
    }

    @Tool
    @LLMDescription(
        "Tap a UI element by selector. Preferred over tapByCoordinates. " +
                "Returns 'TAPPED: (x,y) on <match>', 'NOT_FOUND: ...', or 'AMBIGUOUS: ...' with the position of each match. " +
                "Nothing is tapped when ambiguous: pick a position from the list and call again."
    )
    fun tap(
        @LLMDescription("A ref from perceiveScreen ('@e5'), or a text, content-desc, or resource-id fragment. Required.")
        text: String = "",
        @LLMDescription("Attribute to match on: 'text', 'content-desc', 'resource-id', or 'any' (default).")
        selectorType: String = "any",
        @LLMDescription("0-based index from an AMBIGUOUS result. Leave out on the first try.")
        position: Int = -1
    ): String {
        if (text.isBlank()) return "ERROR: tap requires a non-empty 'text' selector"
        return when (val target = UiAutomatorUtils.findTarget(text, selectorType, position)) {
            is TargetLookup.Problem -> target.message
            is TargetLookup.Found -> UiAutomatorUtils.withChanges(UiAutomatorUtils.tapMatch(target.match))
        }
    }

    @Tool
    @LLMDescription(
        "Tap exact screen coordinates. Use ONLY as a fallback when selector-based tap cannot find the element. " +
                "Returns 'TAPPED: (x,y)' or 'ERROR: ...'."
    )
    fun tapByCoordinates(
        @LLMDescription("X coordinate in pixels. Required — must be >= 0.") x: Int = -1,
        @LLMDescription("Y coordinate in pixels. Required — must be >= 0.") y: Int = -1
    ): String {
        if (x < 0 || y < 0) return "ERROR: tapByCoordinates requires non-negative x and y (got x=$x, y=$y)"
        return UiAutomatorUtils.withChanges(UiAutomatorUtils.tapByCoordinates(x, y))
    }

    @Tool
    @LLMDescription(
        "Verify a UI element is visible on the current screen. Call after an action to confirm the expected state. " +
                "Returns 'VISIBLE: <n> match(es)' or 'NOT_VISIBLE: ...'. " +
                "If NOT_VISIBLE, consider scrolling or waiting before declaring the step failed."
    )
    fun verifyElementVisible(
        @LLMDescription("Text fragment expected on screen. Required — must be non-empty.") text: String = "",
        @LLMDescription("Attribute to match on: 'text', 'content-desc', 'resource-id', or 'any' (default).")
        selectorType: String = "any"
    ): String {
        if (text.isBlank()) return "ERROR: verifyElementVisible requires a non-empty 'text' selector"
        val matches = UiAutomatorUtils.findUiElementsByText(text, selectorType)
            ?: return UiAutomatorUtils.SCREEN_UNREADABLE
        return if (matches.isEmpty()) "NOT_VISIBLE: '$text' not on screen"
        else "VISIBLE: ${matches.size} match(es) for '$text'"
    }

    @Tool
    @LLMDescription(
        "Verify a UI element is NOT visible. Use to confirm a screen transition has occurred (the old element is gone). " +
                "Returns 'OK: gone' or 'NOT_VISIBLE: still present'."
    )
    fun verifyElementNotVisible(
        @LLMDescription("Text fragment that should NOT be on screen. Required — must be non-empty.") text: String = "",
        @LLMDescription("Attribute to match on: 'text', 'content-desc', 'resource-id', or 'any' (default).")
        selectorType: String = "any"
    ): String {
        if (text.isBlank()) return "ERROR: verifyElementNotVisible requires a non-empty 'text' selector"
        val matches = UiAutomatorUtils.findUiElementsByText(text, selectorType)
            ?: return UiAutomatorUtils.SCREEN_UNREADABLE
        return if (matches.isEmpty()) "OK: '$text' is not visible (as expected)"
        else "NOT_VISIBLE: '$text' is still visible (${matches.size} match(es))"
    }

    @Tool
    @LLMDescription(
        "Pause execution for the given milliseconds. Use after navigation, animations, or async loads (typically 300–1500ms). " +
                "Bounded 50..10000. Returns 'OK: waited <ms>ms'."
    )
    suspend fun wait(
        @LLMDescription("Milliseconds to sleep (50..10000). Defaults to 500 if omitted.") ms: Int = 500
    ): String {
        val bounded = ms.coerceIn(50, 10000)
        delay(bounded.toLong())
        return "OK: waited ${bounded}ms"
    }

    @Tool
    @LLMDescription(
        "Dump the raw UI hierarchy XML of the current screen. Use ONLY when stuck — prefer findUiElementsByText for targeted queries. " +
                "Truncated to ~2KB. Returns the XML string or 'ERROR: ...'."
    )
    fun getScreenDump(): String {
        val xml = UiAutomatorUtils.dumpUiHierarchy()
        if (xml.startsWith("ERROR:")) return xml
        return if (xml.length > 2000) xml.take(2000) + "\n... [truncated, use findUiElementsByText for targeted search]"
        else xml
    }

    @Tool
    @LLMDescription(
        "List what is on the current screen, one element per line, indented by nesting: " +
                "@ref [role] \"label\" value=\"...\" id=... states (x,y). " +
                "A control's line holds all the labels inside it. " +
                "Pass a ref such as '@e5' as the selector of tap or inputText to act on exactly that element. " +
                "A ref stays valid while its element is on screen and is never reused. " +
                "Use this for any positional, semantic, icon-only or ambiguous step, and whenever you are unsure what is shown. " +
                "Returns 'OK: <n> element(s) ...' or 'ERROR: ...'."
    )
    fun perceiveScreen(): String {
        val elements = UiAutomatorUtils.readElements() ?: return UiAutomatorUtils.SCREEN_UNREADABLE
        val app = elements.groupingBy { it.node.packageName }.eachCount().maxByOrNull { it.value }?.key
        val size = UiAutomatorUtils.getScreenSize()?.let { (w, h) -> ", ${w}x$h" }.orEmpty()
        return "OK: ${elements.size} element(s)$size${app?.let { ", $it" }.orEmpty()}\n" +
                ScreenSnapshot.render(elements, MAX_SNAPSHOT_CHARS)
    }

    @Tool
    @LLMDescription(
        "Get the device screen size in pixels. Returns 'OK: <width>x<height>' or 'ERROR: ...'. " +
                "Useful before computing scroll distances on tablets."
    )
    fun getScreenSize(): String {
        val size = UiAutomatorUtils.getScreenSize() ?: return "ERROR: could not read screen size"
        return "OK: ${size.first}x${size.second}"
    }

    @Tool
    @LLMDescription(
        "Swipe up ~70% of screen height (reveals content below). Adaptive to device size. " +
                "Prefer this over scrollVertically for normal scrolling."
    )
    fun swipeUp(): String {
        val (w, h) = UiAutomatorUtils.getScreenSize() ?: (1080 to 1920)
        return UiAutomatorUtils.scrollScreenVertically(distance = (h * 0.6).toInt(), durationMs = 300)
            .let { if (it.startsWith("OK")) "OK: swiped up on ${w}x${h}" else it }
            .let(UiAutomatorUtils::withChanges)
    }

    @Tool
    @LLMDescription(
        "Swipe down ~70% of screen height (reveals content above). Adaptive to device size. " +
                "Prefer this over scrollVertically for normal scrolling."
    )
    fun swipeDown(): String {
        val (w, h) = UiAutomatorUtils.getScreenSize() ?: (1080 to 1920)
        return UiAutomatorUtils.scrollScreenVertically(distance = -(h * 0.6).toInt(), durationMs = 300)
            .let { if (it.startsWith("OK")) "OK: swiped down on ${w}x${h}" else it }
            .let(UiAutomatorUtils::withChanges)
    }

    @Tool
    @LLMDescription(
        "Precise vertical scroll by pixel distance. Use swipeUp/swipeDown for normal scrolling. " +
                "Positive distance = swipe up (scroll content up); negative = swipe down."
    )
    fun scrollVertically(
        @LLMDescription("Pixels. Positive = up, negative = down.") distance: Int = 1000,
        @LLMDescription("Swipe duration in ms.") durationMs: Int = 300
    ): String = UiAutomatorUtils.withChanges(UiAutomatorUtils.scrollScreenVertically(distance, durationMs))

    @Tool
    @LLMDescription(
        "Precise horizontal scroll by pixel distance. Positive distance = swipe right; negative = swipe left."
    )
    fun scrollHorizontally(
        @LLMDescription("Pixels. Positive = right, negative = left.") distance: Int = 1000,
        @LLMDescription("Swipe duration in ms.") durationMs: Int = 300
    ): String = UiAutomatorUtils.withChanges(UiAutomatorUtils.scrollScreenHorizontally(distance, durationMs))

    @Tool
    @LLMDescription(
        "Type text into an input field identified by selector. Auto-hides the keyboard after typing. " +
                "Returns 'OK: typed ...', 'NOT_FOUND: ...', or 'ERROR: ...'."
    )
    fun inputText(
        @LLMDescription("A ref from perceiveScreen ('@e5'), or the field's label, text, content-desc, or resource-id. Required.")
        fieldSelector: String = "",
        @LLMDescription("Text to type. Required.")
        text: String = "",
        @LLMDescription("Attribute to match on: 'text', 'content-desc', 'resource-id', or 'any' (default).")
        selectorType: String = "any"
    ): String {
        if (fieldSelector.isBlank()) return "ERROR: inputText requires a non-empty 'fieldSelector'"
        if (text.isBlank()) return "ERROR: inputText requires a non-empty 'text' value"
        val result = UiAutomatorUtils.inputTextBySelector(fieldSelector, text, selectorType)
        if (result.startsWith("OK")) hideKeyboard()
        return UiAutomatorUtils.withChanges(result)
    }

    @Tool
    @LLMDescription("Press the Android back button. Returns 'OK: ...' or 'ERROR: ...'.")
    fun goBack(): String {
        val result = AdbUtils.runAdb("shell", "input", "keyevent", "4")
        return if (result.contains("Error")) "ERROR: back failed: $result"
        else UiAutomatorUtils.withChanges("OK: pressed back")
    }

    @Tool
    @LLMDescription(
        "Hide the on-screen keyboard. inputText auto-hides, so call this only after manual key events. " +
                "Returns 'OK: ...' or 'ERROR: ...'."
    )
    fun hideKeyboard(): String {
        // KEYCODE_BACK (4) is the only reliable way to dismiss the soft keyboard on this device.
        // KEYCODE_ESCAPE (111) leaves the keyboard showing. BACK dismisses keyboard on first press;
        // a second press would navigate back, but only if keyboard is already gone.
        val result = AdbUtils.runAdb("shell", "input", "keyevent", "4")
        Thread.sleep(500) // wait for keyboard animation to complete before next UI query
        return if (result.contains("Error")) "ERROR: hide keyboard failed: $result" else "OK: keyboard hidden"
    }

    @Tool
    @LLMDescription(
        "Launch an Android app by package name (e.g. com.android.settings). " +
                "Use mid-test when scenario switches apps. Returns 'OK: ...' or 'ERROR: ...'."
    )
    fun launchAppByPackage(
        @LLMDescription("Android package name, e.g. com.android.settings. Required.") packageName: String = ""
    ): String {
        if (packageName.isBlank()) return "ERROR: launchAppByPackage requires a non-empty 'packageName'"
        val result = AdbUtils.runAdb(
            "shell", "monkey", "-p", packageName, "-c", "android.intent.category.LAUNCHER", "1"
        )
        return if (result.contains("Error") || result.contains("No activities")) "ERROR: launch failed: $result"
        else UiAutomatorUtils.withChanges("OK: launched $packageName")
    }

    private companion object {
        const val MAX_SNAPSHOT_CHARS = 6000
    }
}
