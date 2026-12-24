---
name: mobile-e2e-test-writer
description: Writes end-to-end test scenarios for a mobile app and proves they pass on a real device or emulator through mobile-tester-agent. Studies the app's source and live screens, picks the user journeys worth covering, writes natural-language scenario files, runs them, and only keeps tests backed by evidence. Use when asked to create, generate, add, or extend E2E, UI, or acceptance tests for an Android app or a React Native / Expo app on Android, or to raise E2E coverage. To repair existing failing scenarios, use mobile-e2e-test-maintainer.
license: MIT
compatibility: Needs Python 3.9+, adb, a running mobile-tester-agent backend, and an Android device or emulator.
---

# Mobile E2E Test Writer

You write scenarios. A separate LLM agent inside mobile-tester-agent executes them on the device. Your work is done when each scenario passes repeatedly **for the right reason**, or when you have reported the app bug that stops it.

`e2e.py` below means `python3 <this skill's folder>/scripts/e2e.py`. Run it from the root of the app's repository.

## Ground rules

1. **HTTP 200 is not a pass.** The backend answers 200 when steps fail and even when the agent crashes. Trust only the verdict from `e2e.py run`.
2. **Never bend a test to make it green.** If the app misbehaves, the test is right and the app is wrong. Keep the scenario, report the bug, and say it fails.
3. **Ground every label.** Use only strings you saw in the source, in resource files, or in `e2e.py screen`. Never guess.
4. **Android only.** The backend drives devices with ADB, so React Native apps are tested through their Android build. If asked for iOS, say it is not supported.
5. **One run at a time.** The backend has a single device session and a single report. Never start runs in parallel.
6. **Protect real data.** Runs perform real actions. Before any scenario that buys, sends, deletes, or touches a production account, or before using `--clear-data` or `setup.clearData` on a device that is not a throwaway emulator, ask the user.
7. **No secrets in scenario files.** Steps are sent to an LLM provider and logged. Use throwaway test accounts only.

## Workflow

### 1. Check the setup

```bash
e2e.py doctor --package <applicationId>
```

Fix whatever it reports before writing anything. Start the backend with `./gradlew run` in the mobile-tester-agent repository. On an emulator, set `adb shell settings put secure show_ime_with_hard_keyboard 1`: `inputText` presses Back to hide the keyboard, and with no keyboard on screen that Back leaves the page.

### 2. Understand the app

Follow [references/app-discovery.md](references/app-discovery.md). You need, from the source:

- the application id **of the installed build variant**, and the start screen
- a map of screens, and how the user gets from one to another
- for each screen: its labels, its loading, empty, and failure states, and what changes after each action
- what state survives a restart (login, database, onboarding flags)

**If it is a React Native app** (`react-native` or `expo` in `package.json`), also read [references/react-native.md](references/react-native.md) and use the [awesome-react-native-skills](https://github.com/maikotrindade/awesome-react-native-skills) collection. Skip both for native apps.

Then compare the map with the device: launch the app, walk the main path, and run `e2e.py screen` on each screen. The device wins when the two disagree.

### 3. Choose what to cover

List candidate journeys and rank them by what breaks for users if the journey breaks, then by how likely it is to break. Look at existing scenarios first and do not duplicate them. Aim for, in order:

1. the one or two journeys the app exists for
2. sign-in, purchase, and anything destructive or irreversible (up to the confirmation, unless the user approves going further)
3. validation and empty states the user can really reach
4. state that must survive navigation or a restart

Leave to unit tests: formatting rules, permutations of one form, and pure logic. Five strong scenarios beat twenty shallow ones. If the user did not say what to cover, state your list in a few lines and carry on.

### 4. Write the scenarios

One JSON file per journey in `e2e/scenarios/<journey>.json`, unless the repository already has a place for them. Read [references/scenario-format.md](references/scenario-format.md) before the first one: it holds the format, wording rules, and the limits of the backend's tools.

```json
{
  "goal": "Searching for a user shows only the matching user",
  "packageName": "com.example.app",
  "steps": [
    "Tap the 'Search' tab in the bottom navigation bar and verify the 'Search users or posts' field is visible",
    "Type 'Alice' into the 'Search users or posts' field",
    "Verify 'Alice Johnson' is visible and 'Bob Smith' is not visible"
  ],
  "expect": ["Alice Johnson"],
  "expectAbsent": ["Bob Smith"],
  "covers": ["app/src/main/java/com/example/SearchScreen.kt"]
}
```

`expect` and `expectAbsent` are checked by the script on the final screen, without an LLM. They are what stops a wrong PASS, so give every scenario at least one `expect` that is **only** true when the journey worked. Add `assertions` when the path matters too, for example that a button was never tapped.

```bash
e2e.py validate e2e/scenarios/*.json
```

### 5. Run and fix

```bash
e2e.py run e2e/scenarios/<journey>.json
```

| Verdict | Meaning | What to do |
|---|---|---|
| `PASS` | Every step passed, the evidence agrees, `expect` holds | Go to step 6 |
| `FAIL` | A step or an `expect` failed | Read the evidence, then decide: bad scenario or app bug |
| `UNPROVEN` | The agent claims success without evidence, for example it accepted a lookalike label | Correct the label if it is wrong. Otherwise make the outcome explicit in the last step and in `expect` |
| `INFRA` | Nothing was tested | Fix the backend, device, install, or LLM key. Do not edit the scenario |

Evidence is in the folder the command prints: `result.json`, `manifest.json` (each tool call and its result), `final-screen.xml`, and the screenshots of any run that did not pass. Find the **first** tool call that went wrong; later failures are usually its consequences.

- **Bad scenario** (wrong label, missing wait, ambiguous target, wrong start state): fix that cause and run again.
- **App bug** (you can point to the source or a screenshot showing the app does the wrong thing): stop editing. Report it.

After three attempts on one scenario without new information, stop and report what you know.

### 6. Prove it

A single green run shows little, because an LLM drives the device. For every scenario:

```bash
e2e.py run e2e/scenarios/<journey>.json --repeat 3
```

All three must pass. At 2/3 it is flaky: find the cause, do not rerun until it is green.

Then, once per suite, run a **negative control**: copy one passing scenario to a temporary file, change its final assertion and `expect` to something the app does not show, and run it. It must be `FAIL`. If it passes, the LLM is approving anything, so switch to a stronger one (`--executor`, see the format reference) and prove the suite again. Delete the copy.

### 7. Report

Keep it short, and include failures:

- scenarios written, the journey each covers, and its result (`3/3`)
- the negative control result
- app bugs found: steps, expected, actual, evidence path, suspected source location
- what is not covered, and why

Add `e2e/results/` to `.gitignore`; it holds screenshots. Commit only if asked.
