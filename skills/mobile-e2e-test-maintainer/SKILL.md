---
name: mobile-e2e-test-maintainer
description: Investigates failing or flaky mobile end-to-end scenarios run by mobile-tester-agent, finds the root cause, and heals the test only when the test is what is wrong. Separates infrastructure trouble, bad test data, flakiness, intended UI changes, tool limits, and real app bugs, then proves the repair with repeated runs. Use when E2E or UI scenarios fail, flake, time out, or go stale after a UI change, or to audit an existing suite, for an Android app or a React Native / Expo app on Android. To write new scenarios, use mobile-e2e-test-writer.
license: MIT
compatibility: Needs the mobile-e2e-test-writer skill installed beside it, Python 3.9+, adb, a running mobile-tester-agent backend, and an Android device or emulator.
---

# Mobile E2E Test Maintainer

A failing test is a question: did the app break, or did the test go out of date? Your job is to answer it with evidence. Healing comes second, and only when the answer is "the test".

This skill uses the runner and references of its sibling. `e2e.py` below means `python3 <this skill's folder>/../mobile-e2e-test-writer/scripts/e2e.py`, run from the root of the app's repository. If the sibling is missing, ask the user to install it.

## Ground rules

1. **Never heal a test over an app bug.** That deletes the alarm while the fire burns. Report the bug and leave the scenario failing.
2. **Keep the intent.** `goal` is the contract. After a repair the scenario must still fail if that behaviour breaks.
3. **An intended change needs proof**: a commit, a changelog, a ticket, a design, or the user's word. "The screen looks different now" is not proof.
4. **Do not rerun until green.** A failure that goes away on a rerun is a flake to diagnose, not a pass.
5. **HTTP 200 is not a pass.** Trust only the verdict from `e2e.py run`.
6. **One run at a time.** The backend has a single device session, and `/report` only shows the latest run. Earlier ones are listed in `GET /runs`.
7. **Edit scenario files only.** Do not change app code, or the backend, unless the user asks.
8. **Ask first** before `--clear-data` on anything but a throwaway emulator, and before rerunning scenarios that buy, send, or delete.

## Workflow

### 1. Save the evidence

Before running anything, keep what the failed run left behind. If it was run with `e2e.py`, that is its `e2e/results/…` folder. If it came from the dashboard or `curl`, copy the backend's report now, before it is dropped from the history:

```bash
mkdir -p e2e/results/original
curl -s localhost:8080/report -o e2e/results/original/manifest.json
```

Screenshots are at `/report/file?path=<screenshotPath from the manifest>`.

### 2. Reproduce

```bash
e2e.py doctor --package <packageName>
e2e.py run <scenario>.json --repeat 3
```

| Result | Next |
|---|---|
| Any `INFRA` | Nothing was tested. Fix the setup first; the scenario is not a suspect |
| Any `UNPROVEN` | The agent claimed a pass without evidence, often by accepting a lookalike label. Treat it as a failure |
| 0/3, same step each time | Consistent. Go to step 3 |
| 0/3, different steps | Probably state, data, or the model. Go to step 3 with that in mind |
| 1/3 or 2/3 | Flaky. Compare a passing manifest with a failing one and find the first difference |
| 3/3 | Not reproduced. Compare app version, device, data, and model with the original. Do not call it fixed |

If many scenarios fail together, look for one shared cause (build, login, backend, model) before opening any of them.

### 3. Find the first wrong moment

Walk `manifest.json` from the start. Each event has the tool, its arguments, and its result. Stop at the **first** call whose result does not fit the step, and look at the screenshot right after it. The step reported as failed is often a later consequence.

Then answer three questions:

1. **What was on the screen?** Screenshot, `final-screen.xml`, or `e2e.py screen`.
2. **What did the scenario expect?** The step, and `expect`.
3. **What does the code say should happen?** Read the screen's source, and what changed since the scenario last passed:

```bash
git log --oneline -15 -- <files in the scenario's "covers">
git log -S"<missing label>" --oneline
```

### 4. Classify

Pick one cause, and name the evidence for it. [references/diagnosis.md](references/diagnosis.md) lists the signs for each and how to tell close pairs apart.

| Cause | Meaning | Heal the test? |
|---|---|---|
| `INFRA` | Backend, device, install, LLM key, or quota | No. Fix the setup |
| `DATA` | Wrong starting state, account, or content | Only to make it independent of that state |
| `FLAKE` | Same input, different results | Yes, at the cause |
| `DRIFT` | The app changed on purpose; the test is old | Yes |
| `TOOL_LIMIT` | The app is right, but the agent cannot see or do it | Yes, by rewording or using `expect` |
| `OBSOLETE` | The feature was removed on purpose | Propose removal; the user decides |
| `APP_BUG` | The app does the wrong thing | **No.** Report it |

If you cannot choose between `DRIFT` and `APP_BUG`, treat it as `APP_BUG`, show both readings, and ask.

**If the app is React Native** (`react-native` or `expo` in `package.json`), read the sibling's [react-native.md](../mobile-e2e-test-writer/references/react-native.md) before classifying. Metro, LogBox, OTA updates, and list virtualization cause failures that look like app bugs. It also links the [awesome-react-native-skills](https://github.com/maikotrindade/awesome-react-native-skills) that help find the cause in the app. Skip this for native apps.

### 5. Heal, with the smallest change

Follow [references/healing.md](references/healing.md). In short:

- Change only what the cause requires. Leave healthy steps alone.
- Take new labels from `e2e.py screen`, never from memory.
- You may reword, retarget, add a wait or a scroll, split a step, or strengthen a check.
- You may **not** drop or loosen an assertion, remove a step that exercises the goal, or change `goal` so that the current behaviour counts as correct.

If the only way to green is on the "may not" list, it is not a heal. Go back to step 4.

### 6. Prove the repair

1. `e2e.py validate` and then `e2e.py run <scenario>.json --repeat 3`: all three must be `PASS`. For a `FLAKE`, use `--repeat 5`.
2. **Check it can still fail.** Copy the healed scenario to a temporary file, change the asserted outcome to something false, and run it once. It must be `FAIL`. Delete the copy.
3. Run the other scenarios that share the changed screen; the same drift has probably hit them.
4. Read your own diff and ask: *if the feature broke tomorrow, would this still catch it?* If not, undo it.

Stop after three failed repairs of one scenario. Restore the original file and report what you learned.

### 7. Report

For each scenario:

```
<file>: HEALED | APP BUG | SETUP | FLAKY, NOT FIXED | OBSOLETE? | NOT REPRODUCED
Cause:    <class>: <one sentence>
Evidence: <manifest event, screenshot, or commit>
Change:   <what was edited and why the intent is intact, or "none">
Proof:    <3/3, and the negative check failed as it should>
```

For an app bug add the steps, expected and actual behaviour, and the suspected source location or commit. Put app bugs first: they matter more than the repairs. Commit only if asked.

## Auditing a suite that passes

When asked to review a healthy suite, look for tests that cannot fail: no `expect`, an `expect` that is true on every screen, a last step that asserts nothing, duplicates, and `covers` paths that no longer exist. `e2e.py validate` finds some of these. Strengthen them under the same rules.
