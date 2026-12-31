# Tools

Tools are the agent's *hands*. Every method on `MobileTestTools` and `ReportingTools` is annotated with Koog's `@Tool` + `@LLMDescription` so it is auto-registered in the `ToolRegistry` and surfaced to the LLM as a callable function. The tool catalog covers **Android, iOS, and React Native** under one uniform surface — taps, swipes, text input, and verification work the same way regardless of platform.

This page documents:

1. The full tool catalog (signatures, status prefixes, when to use)
2. The status-prefix convention every tool follows
3. The utility layer underneath (`AdbUtils`, `UiAutomatorUtils`, `MediaUtils`)
4. How to add a new tool

---

## 1. Status-prefix convention

Every tool returns a `String` that begins with one of these tokens:

| Prefix | Meaning |
|---|---|
| `OK` | Action succeeded; ready for the next step |
| `TAPPED: (x,y)` | A tap was issued at the given screen coordinate |
| `VISIBLE: <n> match(es)` | The element queried is on screen |
| `NOT_VISIBLE` | Element not on screen — try scrolling / waiting |
| `NOT_FOUND` | No element matches the selector — try variations |
| `AMBIGUOUS` | Several matches, nothing was done; retry with one of the listed positions |
| `ERROR` | The tool itself failed (ADB/IO) |
| `TIMEOUT` | The operation exceeded its bound |

The LLM is instructed (in the [system prompt](ai-agent.md#system-prompt)) to pattern-match this prefix to decide its next move. Tool authors **must** preserve this convention.

### What an action returns

Tools that act on the screen (`startTestingScenario`, `tap`, `tapByCoordinates`, `inputText`, `goBack`, the swipes and scrolls, `launchAppByPackage`) append what changed since the screen was last read:

```
TAPPED: (540,2232) on 'Create Post'
Changed on screen:
+ @e24 [input] "Description" (540,1220)
+ @e25 [button] "Create Post" (540,1990)
- 14 gone: 'Your story', 'Alice Johnson', …
```

`+` is new, `~` has a new value or state, `-` is gone. The refs are current, so the agent can act on them without another `perceiveScreen`. When nothing changed, the tool looks once more after 700 ms, then returns `No visible change.`, which after a swipe means the end of the list. New action tools should wrap their result in `UiAutomatorUtils.withChanges(...)`.

---

## 2. `MobileTestTools` — the catalog

Defined in [agent/tool/mobile/test/MobileTestTools.kt](../src/main/kotlin/agent/tool/mobile/test/MobileTestTools.kt).

### Lifecycle

#### `startTestingScenario(appPackage: String): String`
First action in every run. Connects ADB, wakes screen, dismisses keyguard, force-stops any stale instance, launches the package on its first screen, and **verifies** it reached the foreground. On success the target app is already on screen — the model is forbidden from "manually" tapping a launcher icon.

Calling it a second time in the same run is a hard no-op: the tool tracks a `scenarioStarted` flag and returns an `ERROR` directing the LLM to proceed with Step 1 instead of restarting the app mid-test.

> Returns `OK: launched <package> (foreground confirmed)`, `OK: launched <package> (process running; foreground check inconclusive)`, or `ERROR: ...`.

#### `launchAppByPackage(packageName: String): String`
Mid-run app switch (e.g. open Settings to toggle airplane mode, return to the app under test).

---

### Discovery

#### `perceiveScreen(): String`
Lists the current screen, one element per line:

```
OK: 10 element(s), 1080x2400, com.example.app
@e1 [input] "Description" value="Hello" (540,1220)
@e2 [button] "Create Post" (540,1990)
@e4 [button] "Likes" id=likes disabled (881,213)
```

A control takes the labels inside it, so a button is one line instead of a box, an icon and a text. Layout boxes and the system bars are left out. The list is cut at 6,000 characters and says how many lines are missing.

`@e2` is a **ref**. Pass it as the selector of `tap` or `inputText` to act on exactly that element, with no text matching. A ref stays with its element for as long as it is on screen, and is never reused: an old ref returns `NOT_FOUND`, it cannot hit something else. When an element cannot be recognised with certainty, for example one of several equal rows after a scroll, it gets a new ref.

The snapshot and the refs live in [ScreenSnapshot.kt](../src/main/kotlin/agent/tool/mobile/test/utils/ScreenSnapshot.kt).

#### `findUiElementsByText(text: String, selectorType: String = "any"): String`
Searches the current screen for nodes whose `text`, `content-desc`, or `resource-id` contains the given fragment (case-insensitive). When a node matches the whole value, only whole-value matches are returned, so `Home` does not also hit `home_button`. `selectorType` ∈ `{"text", "content-desc", "resource-id", "any"}`. Returns `OK: <n> match(es)` with one `position=<i> '<value>' at (x,y)` line per match, `NOT_FOUND: ...`, or `ERROR: ...` when the screen could not be read.

#### `getScreenDump(): String`
Returns the raw UI hierarchy XML (truncated to ~2KB). Use as a last resort when `findUiElementsByText` keeps coming back empty — the model is told to prefer the targeted query.

#### `getScreenSize(): String`
Returns `OK: <width>x<height>` from `adb shell wm size`. Useful before computing scroll distances on tablets.

#### `deviceInformation()` *(internal, not yet exposed as @Tool)*
Helper in [AdbUtils](../src/main/kotlin/agent/tool/mobile/test/utils/AdbUtils.kt) that returns manufacturer/model/OS/SDK/platform/memory/battery/IP. Could be promoted to a `@Tool` if you want the agent to branch on device characteristics.

---

### Interaction

#### `tap(text: String, selectorType: String = "any", position: Int = -1): String`
Preferred tap. `text` is a ref (`@e5`) or a selector. Matches inside the same button (its label and its icon) count as one, and when something pressable matches, plain text is ignored. Returns:
* `TAPPED: (x,y) on '<match>'` on success
* `NOT_FOUND: no element matches '<text>' (selectorType=<…>)`
* `AMBIGUOUS: <n> matches for '<text>'` with one `position=<i> '<value>' at (x,y)` line per match. **Nothing is tapped**: the agent picks a position and calls again
* `ERROR: ...` on tap failure

#### `tapByCoordinates(x: Int, y: Int): String`
Fallback when selectors can't find an element. Sends `adb shell input tap`.

#### `knownPaths(): String`

Lists which taps led to which screen in earlier runs of the app, such as `start > 'Display' > 'Font size': shows 'Small', 'Big'`, so the agent does not have to search menus again. Only there when an earlier run of the same package and persona taught something.

- `AppMap` works the paths out from the reports of the last 10 such runs when a run starts. Nothing else is stored: deleting the runs deletes the knowledge. Runs with logs off teach nothing.
- Only taps by name and Back are followed. After a link, a dialog, another app or a tap by position, the rest of that run is left out. A path that starts after a scroll does not say so.
- Where runs disagree, the newest wins. A path only helps to find the way and is never evidence for a step.
- The texts come from the app, so they reach the model as a tool result, which the prompt treats as untrusted. They are not part of the instructions.

#### `askScreen(question: String): String`

Answers a question about a picture of the screen, for what the UI tree does not hold: charts, images, icons without a label, colors, games. Returns `OK: <answer>`, `NOT_FOUND: ...` when the picture does not show it, or `ERROR: ...`. Positions in the answer are percentages of the screen.

- Only there when the model of the run accepts images. The default DeepSeek model does not.
- Not there in a run with [`credentials`](api.md#credentials): a picture cannot be masked, so the model could read a value in it.
- Each question is a model request of its own, with the screenshot scaled down to 1568 pixels. It counts in the usage of the run. The picture does not stay in the history.
- The screenshot goes to the LLM provider unmasked, so `secrets` that are on screen are in it.
- A run that used it cannot be [replayed](api.md#post-runsrunidreplay), because a replay has no model to ask.

See `VisionTools.kt`.

#### `inputText(fieldSelector: String, text: String, selectorType: String = "any"): String`
Taps the field (same selector logic as `tap`), deletes what it holds, types `text`, reads the field back, and hides the keyboard. Returns:
* `OK: typed '<text>' into '<selector>'`, with `, but the field shows '<other>'` when the app changed it (a phone mask, a length limit)
* `ERROR: ...` when the tap put no text field in focus, the field stayed empty, or the field refused text with accents, emoji or line breaks. In that last case nothing is typed

Printable ASCII is typed as key presses. `adb shell input text` cannot type anything else, so text with accents, emoji or line breaks is set as a whole by the [screen reader](#screenreader--fast-screen-reads) on the device. The app sees the change, but no key presses. The clipboard is not used.

The text is quoted for the device shell, so `& ; $ ' "` and similar are typed as they are. See `TextInput.kt`.

#### `typeSecret(fieldSelector: String, name: String, selectorType: String = "any"): String`

Only there when the run has [`credentials`](api.md#credentials). Works like `inputText`, but takes the name of a credential, so the model never sees the value. `TestingStrategy` replaces the values in every tool result before it goes to the model.

#### `goBack(): String`
`adb shell input keyevent 4` (KEYCODE_BACK). Returns `OK: pressed back` or `ERROR: ...`.

#### `hideKeyboard(): String`
`KEYCODE_BACK`, sent only while a keyboard is showing (`mInputShown` in `dumpsys input_method`), because without one Back leaves the screen. **Why not `KEYCODE_ESCAPE`?** On the target device, ESC (111) leaves the keyboard up; BACK (4) dismisses it on first press. Waits 500ms for the keyboard animation to complete before returning, so the next UI query reads a stable layout.

---

### Scrolling

#### `swipeUp(): String`
Convenience: swipe up ~60% of screen height (reveals content below). Adaptive to device size — falls back to 1080×1920 if size can't be read.

#### `swipeDown(): String`
Mirror of `swipeUp`.

#### `scrollVertically(distance: Int = 1000, durationMs: Int = 300): String`
Precise vertical scroll. **Positive distance = swipe up** (content scrolls up); negative = down. Start coords adapt to screen size (75% / 25% of height).

#### `scrollHorizontally(distance: Int = 1000, durationMs: Int = 300): String`
Same idea for the X axis. Positive = right; negative = left.

---

### Verification

#### `verifyElementVisible(text: String, selectorType: String = "any"): String`
After an action, confirm the expected element is on screen. Returns `VISIBLE: <n> match(es)` or `NOT_VISIBLE: '<text>' not on screen`.

#### `verifyElementNotVisible(text: String, selectorType: String = "any"): String`
Confirms a screen transition: the element you expected to leave is gone. An unreadable screen returns `ERROR`, not a pass. Returns `OK: '<text>' is not visible (as expected)` or `NOT_VISIBLE: '<text>' is still visible (...)`.

---

### Timing

#### `wait(ms: Int): String`
`suspend` function that `kotlinx.coroutines.delay`s for the bounded value in `50..10000` ms. Use after navigation, animations, or async loads (typically 300–1500ms). Returns `OK: waited <ms>ms`.

---

## 2a. `WaitTools` — look until it is there

Defined in [WaitTools.kt](../src/main/kotlin/agent/tool/mobile/test/WaitTools.kt).

#### `waitForElement(text, gone = false, timeoutMs = 10000, selectorType = "any"): String`
Reads the screen until the element appears, or disappears with `gone = true`. Returns `VISIBLE: <n> match(es) for '<text>' after <ms>ms`, `OK: '<text>' is gone after <ms>ms`, or `TIMEOUT: ...`. A read of a moving screen takes up to 5 seconds, so the wait can end that much after the limit.

#### `scrollUntilVisible(text, direction = "down", area = "", selectorType = "any"): String`
Swipes half a screen at a time, at most 15 times, until the element is on screen. `area` is the ref of a scroll area (`@e12`), for a carousel inside a page. When a swipe moves nothing, the end is reached and it returns `NOT_FOUND: ... Reached the end after <n> swipe(s)`.

---

## 2b. `GestureTools` — press, double tap and drag

Defined in [GestureTools.kt](../src/main/kotlin/agent/tool/mobile/test/GestureTools.kt). Targets are chosen like in `tap`: a ref or a selector, with the same `NOT_FOUND` and `AMBIGUOUS` results. All three list what changed on screen.

* **`longPress(text, position = -1, durationMs = 1000)`** returns `OK: long-pressed '<match>'`.
* **`doubleTap(text, position = -1)`** returns `OK: double-tapped '<match>'`.
* **`drag(from, to)`** holds one element, moves it onto another and lets go. Returns `OK: dragged '<from>' onto '<to>'`.

---

## 2c. `DialogTools` — system dialogs

Defined in [DialogTools.kt](../src/main/kotlin/agent/tool/mobile/test/DialogTools.kt).

#### `handleDialog(action = "read"): String`
Finds a permission request, a crash or "not responding" dialog, or a standard Android alert by the ids of its buttons, so it works in every language.

* `read` returns `OK: dialog '<text>' with buttons '<a>', '<b>'`.
* `accept` presses the best "yes": for a permission, "While using the app" before "Allow all"; for a frozen app, "Wait".
* `dismiss` presses "Don't allow", "Cancel" or "Close app".

Returns `NOT_FOUND` when no such dialog is open. A dialog the app draws itself, as Compose does, has no known ids: use `tap`.

---

## 2d. `StateTools` — states and links

Defined in [StateTools.kt](../src/main/kotlin/agent/tool/mobile/test/StateTools.kt).

#### `verifyElementState(text, state, position = -1): String`
Checks that an element is `checked`, `unchecked`, `selected`, `unselected`, `enabled`, `disabled` or `focused`. Returns `OK: '<match>' is <state>`, or `ERROR:` with the real state. A row such as "Wi-Fi" has the state of the switch inside it, as long as there is only one.

#### `openLink(url, packageName = ""): String`
Opens a deep link or web address with `am start`. Returns `OK: opened <url>` with what changed on screen, or `ERROR:` when no app can open it.

---

## 2e. `DeviceTools` — network, rotation and background

Defined in [DeviceTools.kt](../src/main/kotlin/agent/tool/mobile/test/DeviceTools.kt). `DeviceSettings` remembers the first value of every setting it changes and puts it back when the run ends, also when the run fails, is stopped, or the server shuts down.

* **`setNetwork(online)`** switches airplane mode. Refused on a device connected over Wi-Fi, because it would cut the connection to it.
* **`rotateScreen(orientation)`** asks for `landscape` or `portrait`. An app that locks its orientation does not turn, and the change list then says `No visible change.`
* **`backgroundApp(durationMs = 2000)`** presses Home, waits, and brings the app back without restarting it. The change list shows what the app forgot.

---

## 2f. `AppHealthTools` — crashes, ANRs and accessibility

Defined in [agent/tool/mobile/health/](../src/main/kotlin/agent/tool/mobile/health/).

#### `checkAppHealth(): String`
Returns `OK: no crash logged` or `ERROR: <n> problem(s): ...`. The agent calls it when the app disappears.

The report does not depend on that call. `CrashMonitor` reads logcat after every tool call and once more when the run ends, looking for JVM crashes, native crashes and ANRs of the app under test. It reads from the start time of the run and never clears the device log. What it finds goes to `problems` in the report manifest, and to a `crash` event in the timeline, even when logs are disabled.

#### `auditAccessibility(): String`
Measures two barriers on the current screen from the UI tree, with no opinion of the model:

* **No accessible name**: a control with no text or content description, itself or inside, so TalkBack has nothing to read.
* **Small touch target**: under 48 dp on its short side. Controls cut by the edge of the screen or of a scrolling list are skipped, because the rest may be out of sight.

It does not check contrast, reading order or focus. Passing it does not make a screen accessible.

---

## 3. `ReportingTools` — screenshots & recording

Defined in [agent/tool/mobile/test/ReportingTools.kt](../src/main/kotlin/agent/tool/mobile/test/ReportingTools.kt). All three methods delegate to [MediaUtils](../src/main/kotlin/agent/tool/mobile/test/utils/MediaUtils.kt).

| Tool | What it does |
|---|---|
| `takeScreenshot(goalName: String)` | `screencap` → pull to `$HOME_PATH/<slug>-<index>.png`. Returns local file path |
| `startScreenRecording()` | Spawns `adb shell screenrecord` in the background |
| `stopScreenRecording()` | Destroys the recording process, sleeps 1s for the file to finalize, pulls `/sdcard/video.mp4` to `$HOME_PATH/video.mp4`. Returns local path |

> Note: there is a second `agent/tool/reporting/ReportingTools.kt` containing `initializeTestScenarioReport`, `updateTestScenarioReport`, and `generateTestScenarioReport`. These are **not** currently wired into the `ToolRegistry` in [MobileTestAgent.kt](../src/main/kotlin/agent/MobileTestAgent.kt) — the agent's PASS/FAIL summary is produced by the LLM directly in the final assistant message. The class is kept as scaffolding for a future "structured report" feature.

---

## 4. The utility layer

The `@Tool` methods are thin wrappers — the real work lives in three utility objects.

### `AdbUtils` — raw ADB execution

[agent/tool/mobile/test/utils/AdbUtils.kt](../src/main/kotlin/agent/tool/mobile/test/utils/AdbUtils.kt) holds:

* **`targetSerial: String?`** — populated by `connectDevice()`. Every `runAdb()` call injects `-s <serial>` so commands route to the right device when multiple are attached.
* **`runAdb(vararg args)`** — `ProcessBuilder("adb", "-s", serial, …args).redirectErrorStream(true).start()`, returns trimmed stdout. Swallows exceptions into an `Error running adb …` string.
* **`getDevices()`** — parses `adb devices` output into a list, dropping the header.
* **`connectDevice()`** — restarts the adb server if any devices are offline, then picks a target: the device the run asked for with `deviceSerial`, otherwise an emulator, otherwise the first online device. The adb server is left alone when a run asks for a device.
* **`foregroundPackage()`** — checks `mCurrentFocus` / `mFocusedApp` from `dumpsys window` first, then falls back to the last `ACTIVITY` entry from `dumpsys activity top`. Multiple sources avoid false negatives during launcher transitions.
* **`launchAndVerify(packageName)`** — `am start` on the launcher activity with a cleared task, so no screen of another app left by an earlier run comes back. Falls back to `monkey` for an app with several launcher activities. Then polls `foregroundPackage()` for up to ~6s. If the process is alive (`pidof`) but foreground detection still races, treats it as success rather than failing the run.
* **`deviceInformation()`** — multi-prop dump for diagnostics.

### `UiAutomatorUtils` — hierarchy + interaction

[agent/tool/mobile/test/utils/UiAutomatorUtils.kt](../src/main/kotlin/agent/tool/mobile/test/utils/UiAutomatorUtils.kt) handles:

* **`dumpUiHierarchyRaw()`** — asks `ScreenReader` for the screen. When that fails, removes the previous dump, runs `uiautomator dump` to `/sdcard/window_dump.xml` and `cat`s it back (one retry).
* **`dumpUiHierarchy()`** — the same, and strips noisy attributes (`index`, `package`, `class`, `checkable`, …) to slim the LLM's context.
* **`readScreen()`** — dumps the hierarchy and parses it with `UiHierarchy.parse`. Returns `null` when the screen could not be read. Tools turn that into `ERROR`, never into "not found" or "not visible".
* **`findUiElementsByText(text, selectorType)`** — `readScreen()` + `UiHierarchy.find`, with the tap center of each match.
* **`findTarget(text, selectorType, position)`** — the one element an action should hit, or the message that explains why there is none.
* **`tapMatch(match)`** — `adb shell input tap <cx> <cy>` on it.
* **`tapByCoordinates(x, y)`** — same, raw coordinates.
* **`scrollScreenVertically(distance, durationMs)`** / **`scrollScreenHorizontally(...)`** — adaptive swipe: start coords are 75% or 25% of the screen dimension depending on direction sign, end coords are clamped to the screen.
* **`getScreenSize()`** — parses `WxH` from `wm size`.

### `ScreenReader` — fast screen reads

[agent/tool/mobile/test/utils/ScreenReader.kt](../src/main/kotlin/agent/tool/mobile/test/utils/ScreenReader.kt) keeps a small program running on the device from the first read of a run to its end. It returns the same XML as `uiautomator dump`, because it calls the same system classes, but it does not start up again for each read. On an Android 16 emulator a read took 0.6 s on a still screen and 1.0–1.2 s right after a tap, against 2.3 s.

* Nothing is installed. A 4 KB file is pushed to `/data/local/tmp`, and the program ends when the run ends or the backend stops.
* Each read first waits until nothing has changed for half a second, counted from the request, so an app that has yet to react to a tap is not read too early. A screen that never stops moving is read as it is after about 5 seconds.
* After two failures in a run, `uiautomator dump` is used until the run ends.
* Android allows one such connection at a time, so running `uiautomator dump` yourself during a run fails. Accessibility services such as TalkBack are paused during a run.
* The source is in [device/screen-reader/](../device/screen-reader/). After changing it, run `device/screen-reader/build.sh`, which needs the Android SDK, and commit the new `screen-reader.dex`.

### `MediaUtils` — screenshots & screen recording

[agent/tool/mobile/test/utils/MediaUtils.kt](../src/main/kotlin/agent/tool/mobile/test/utils/MediaUtils.kt):

* Reads `HOME_PATH` from `.env`.
* Keeps a monotonic `screenshotIndex` per process so filenames don't collide.
* **`takeScreenshot(goalName)`** — `screencap -p /sdcard/screen-<i>.png` → `adb pull` to `$HOME_PATH/<slug-goalName>-<i>.png`.
* **`startScreenRecording()`** — spawns `adb shell screenrecord /sdcard/video.mp4`, keeps the `Process` reference.
* **`stopScreenRecording()`** — `process.destroy()`, sleeps 1s, pulls the video.

### `Formatter`

Single extension function `String.formatToSlug()` — lowercases, strips non-alphanumerics (except spaces), trims, and replaces runs of whitespace with a single hyphen. Used by `MediaUtils` to build screenshot filenames.

### `UiMatchResult`

```kotlin
@Serializable
data class UiMatchResult(
    val value: String, // matched attribute value (text / content-desc / resource-id)
    val cx: Int,       // x of tap center
    val cy: Int        // y of tap center
)
```

`@Serializable` so it can be JSON-encoded for the LLM to read.

---

## 5. Adding a new tool

1. Add a method to `MobileTestTools` (or a new `ToolSet` class) with both annotations:
   ```kotlin
   @Tool
   @LLMDescription(
       "One-sentence summary of what this does, followed by return-value conventions. " +
       "Mention status prefixes (OK / NOT_FOUND / ...) so the LLM knows how to parse the result."
   )
   fun myTool(
       @LLMDescription("What this argument means.") arg: String
   ): String { ... }
   ```
2. Return a `String` starting with one of the [status prefixes](#1-status-prefix-convention).
3. **No registry changes** — `MobileTestAgent` builds the registry with `tools(MobileTestTools())`, and Koog's reflection-based `ToolSet` picks up all `@Tool` methods on the class.

### Guidelines

* **Keep descriptions short but explicit.** The `@LLMDescription` text is the LLM's *only* documentation for the tool. Mention the return-value contract.
* **Return strings, not exceptions.** If something fails, return `"ERROR: <reason>"`. Throwing crashes the agent run.
* **One responsibility per tool.** It's tempting to bundle "tap and verify" — don't. The act/verify split is what makes the per-step loop work.
* **Bound timing.** Use `coerceIn` for any ms/iteration argument (like `wait`).
