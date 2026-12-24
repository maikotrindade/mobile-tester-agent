# Scenario format and wording

## Fields

| Field | Required | Used by | Meaning |
|---|---|---|---|
| `goal` | yes | backend | The behaviour under test, as a statement. Keep it unique; it identifies the run's report |
| `packageName` | yes | backend | Application id of the installed build |
| `steps` | yes | backend | Ordered natural-language steps |
| `expect` | strongly advised | `e2e.py` | Strings that must be on the final screen |
| `expectAbsent` | no | `e2e.py` | Strings that must not be on the final screen |
| `covers` | no | people, maintainer skill | Source files the journey depends on |

The backend ignores fields it does not know, so the file is also a valid request body:

```bash
curl -X POST localhost:8080/run-test -H 'Content-Type: application/json' -d @e2e/scenarios/search.json
```

To put a scenario in the web dashboard, enter the goal and steps there by hand. The dashboard stores its own copy in Firestore.

`expect` matching ignores case and accepts partial text, across text, content description, and resource id.

## Wording steps

- **Name the exact label, in quotes, and the kind of control**: `Tap the 'Create Post' button`, not `create a post`.
- **Put labels to verify in single quotes**: `verify 'Welcome back' is visible`. The runner then rejects a PASS if that label was never really seen.
- **One action per step, with its check**: `Tap 'Sign in' and verify 'Welcome back' is visible`.
- **Say where, when a label repeats**: `Tap the 'Search' tab in the bottom navigation bar`. The agent's tap takes the **first** partial match and does not warn about others.
- **Say how long to wait** for known delays: `Wait 3 seconds, then verify …`. One wait is at most 10 seconds.
- **Say when to scroll**: `Scroll down until 'Delete Account' is visible and tap it`.
- **End on the outcome**, not on the action.
- **Do not open, close, or restart the app.** The backend launches it before step 1, and the agent stops after the last step.
- **Aim for 3 to 8 steps.** Long runs compress the agent's memory and it loses its place.
- **Make it independent.** Never rely on another scenario having run first.

Choose assertions that would be false if the feature broke. `Verify 'Home' is visible` proves nothing when a tab is always called Home. Matching is partial and includes resource ids, so `Home` also matches `home_button`.

## Limits of the backend's tools

Design around these. They come from the backend's code and are not visible in its API.

| Limit | Consequence |
|---|---|
| A screen containing the word `Error` (capital E) cannot be read | The agent sees an empty screen: visible things look missing, and "not visible" checks pass wrongly. Check failure screens with `expect`, which is not affected |
| `&`, `<`, `>`, `"` and `'` are escaped in the screen data | Match a fragment without them: `Terms`, not `Terms & Conditions` |
| `inputText` adds to a field and cannot clear it | Start from an empty field |
| Text goes through the device shell | Type plain ASCII letters, digits, spaces, `@`, `.`, `-`, `_`. Avoid `& ; ( ) < > \| $ ' "` and accents |
| `inputText` presses Back to close the keyboard | With no keyboard showing, it leaves the screen. Set `show_ime_with_hard_keyboard 1` on emulators |
| `perceiveScreen` returns at most 40 items | On dense screens, give exact labels rather than descriptions |
| No long press, pinch, drag, or rotation | Do not write steps that need them |
| Endless animation or video blocks screen reading | The agent may act on an older screen |
| The backend picks the first emulator, else the first device | Disconnect the others, or check `e2e.py doctor` |

## Starting state

The app is force-stopped before each run, but its data stays. In order of preference:

1. Write a scenario that works from any state.
2. Use `e2e.py run --clear-data`, which wipes the app's local data before every run. Permissions reset too, so system dialogs return.
3. State the precondition in the report, and set it up outside the scenario.

## LLM settings

`e2e.py run --executor <id>` switches the backend's model until it restarts. Ids are case-sensitive and look like `provider:model`, such as `deepseek:deepseek-v4-flash` (backend default) or `anthropic:claude-opus-5-6`. `GET /models` lists them. Each provider needs its key in the backend's `.env` or in Settings, except `ollama`, which runs locally.

`POST /config` replaces the **whole** configuration. A partial body silently resets the rest, including the model, to API defaults. `--executor` sends every field.
