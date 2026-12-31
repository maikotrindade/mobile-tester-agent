# HTTP API

The backend exposes a tiny Ktor HTTP surface. JSON in, JSON/text out. The same endpoints drive **Android, iOS, and React Native** test runs; the platform is implied by the `packageName` you submit.

Defined in [server/Routing.kt](../src/main/kotlin/server/Routing.kt) and bound to port `8080` by [src/main/resources/application.yaml](../src/main/resources/application.yaml).

Content negotiation uses `kotlinx.serialization` (pretty-printed, lenient, ignores unknown keys) — see [server/HTTP.kt](../src/main/kotlin/server/HTTP.kt).

---

## `POST /run-test`

Runs a single test scenario on the connected device. **Synchronous** — the response returns only after the agent's final summary, so set a generous client timeout (the frontend uses 3 minutes).

### Request body

| Field | Type | Required | Description |
|---|---|---|---|
| `goal` | string | yes | Human-readable objective of the test |
| `packageName` | string | yes | Platform-native app identifier — Android package id, iOS bundle id, or the bundle/package of a React Native app (e.g. `com.example.myapp`). Supplied by the caller; the backend has no hardcoded default and rejects the request with `400` if it is blank. |
| `steps` | string[] | yes | Ordered list of natural-language steps the agent will execute |
| `assertions` | object[] | no | Checks decided by code, not by the LLM. See [assertions.md](assertions.md) |
| `secrets` | string[] | no | Values to mask in the report, the logs and the response, such as a name in the test data. The model still sees them |
| `credentials` | object | no | Values the agent types by name, such as `{"login.password": "..."}`. See [Credentials](#credentials) |
| `setup` | object | no | State the app starts from. `clearData: true` **erases the app's data on the device**, as on a fresh install. `grantPermissions` lists runtime permissions to grant, such as `android.permission.CAMERA`. If the setup fails, the run ends before the LLM is called |
| `timeoutSeconds` | int | no | Ends the run as failed when the agent works longer than this. No limit by default. An adb command that is under way finishes first |
| `persona` | string | no | Id of a [persona](#get-personas). The phone is set up for it during the run, then put back |
| `deviceSerial` | string | no | Serial of the device to run on, from [`GET /devices`](#get-devices). By default an emulator, or else the first device that is online. The run fails before the LLM is called when the device is not online |

Text typed into a password-like field, `password: value` pairs, `Authorization` values and URL queries are masked even when they are not listed. **Screenshots and recordings are not masked.**

Defined in [server/model/AgentRequest.kt](../src/main/kotlin/server/model/AgentRequest.kt).

### Credentials

The model gets the names in `credentials`, never the values. It types one with the [`typeSecret`](tools.md) tool. Where a value shows up on screen, the model reads its name instead, such as `<login.password>`. Values are masked in the report, the logs and the response, like `secrets`.

- Write the name in the steps, not the value. A request with a value in the goal or a step is refused with `400`.
- A name has letters, digits, `.`, `_` and `-`, and starts with a letter. A value has 4 characters or more, because shorter ones cannot be hidden reliably.
- A value that the app shows in another form, such as `1234 5678` for `12345678`, is not recognised.

### Example

```bash
curl -X POST http://localhost:8080/run-test \
  -H "Content-Type: application/json" \
  -d '{
    "goal": "Verify login works with valid credentials",
    "packageName": "com.example.myapp",
    "steps": [
      "Tap the Login button on the home screen",
      "Enter username test@example.com",
      "Enter login.password in the password field",
      "Tap Submit",
      "Verify the Profile screen is visible"
    ],
    "credentials": { "login.password": "hunter2" }
  }'
```

### Successful response

`200 OK`, `text/plain` — the body is the agent's final assistant message, prefixed with `onAgentFinished: `. The `X-Run-Id` header holds the id of the run. Use it to read the report from [`GET /runs/{runId}`](#get-runs): `GET /report` may already show a newer run.

```
onAgentFinished: Step 1: PASS — Login button tapped, login screen shown.
Step 2: PASS — username entered.
Step 3: PASS — password entered.
Step 4: PASS — Submit tapped, profile screen appeared.
Step 5: PASS — Profile heading visible.
```

The format is enforced by the system prompt — see [ai-agent.md](ai-agent.md#system-prompt).

### Error responses

| Status | When | Body |
|---|---|---|
| `400 Bad Request` | `goal` blank | `Missing goal` |
| `400 Bad Request` | `packageName` blank | `Missing packageName` |
| `400 Bad Request` | `steps` empty | `Missing steps` |
| `400 Bad Request` | `persona` is not a known id | `Unknown persona: <id>` |
| `400 Bad Request` | A step is blank, or `packageName` is not a package name | `Step 2 is blank`, `Invalid packageName: …` |
| `400 Bad Request` | The body is not valid JSON or misses a field | `Invalid request body: <reason>` |
| `409 Conflict` | Another run is in progress | `A test is already running` |
| `500 Internal Server Error` | Agent throws | `Error: <ExceptionClass>: <message>` |

---

## `POST /explore`

Explores the app toward a goal, with no steps, and records the problems it meets. **Synchronous**, like `/run-test`, and usually longer: set a client timeout of 20 minutes or more. `POST /stop-test` stops it.

### Request body

| Field | Type | Required | Description |
|---|---|---|---|
| `packageName` | string | yes | App to explore |
| `goal` | string | if no `persona` | What to try to do. Defaults to the persona's goal |
| `persona` | string | if no `goal` | Id from [`GET /personas`](#get-personas) |
| `maxActions` | int | no | Action budget given to the agent, 5 to 100. Default 30 |
| `secrets` | string[] | no | Values to mask in the report, the logs and the response |
| `credentials` | object | no | Values the agent types by name. See [Credentials](#credentials) |
| `deviceSerial` | string | no | Device to run on, as in `/run-test` |

```bash
curl -X POST http://localhost:8080/explore \
  -H "Content-Type: application/json" \
  -d '{ "packageName": "com.example.myapp", "persona": "large-text" }'
```

### Response

`200 OK` with `runId`, `status`, `summary`, `stuck`, `findings` and `problems` (crashes and ANRs logged by Android). The `X-Run-Id` header holds the same id. `400` for an invalid request and `409` while another run is in progress.

Each finding has a title, a severity, the steps to reproduce it, a screenshot, and its **evidence**, which the tools read and the model cannot set:

| `evidence` | Meaning |
|---|---|
| `CRASH` | Android logged a crash or ANR, and the finding is about one |
| `MEASURED` | It is about accessibility, and the audit finds an issue on that screen |
| `TEXT_ON_SCREEN` | A text it quotes is on that screen |
| `SCREENSHOT` | There is a picture to look at, nothing more |
| `NONE` | Only the agent's word |

Findings can be wrong and two runs differ. Read them before opening issues, and keep exploratory runs out of blocking CI checks.

## `GET /report/flow`

The path of the latest run as a [Maestro](https://maestro.dev) flow, to replay it in CI with no model:

```bash
curl http://localhost:8080/report/flow > flow.yaml
maestro test -e TEXT_1="user@example.com" flow.yaml
```

* Taps use the name or id of the element. One with neither is stored by position, with a comment.
* What the agent confirmed with `verifyElementVisible` or `verifyElementNotVisible` becomes an assertion.
* Typed texts are replaced by `TEXT_1`, `TEXT_2`..., because they may hold personal data.
* Failed actions are left out. Actions with no Maestro match become a comment.

Review the flow before you rely on it. The agent may have taken detours, and a tap on one of several elements with the same name replays on the first. Logs must be enabled during the run, otherwise the answer is `404`.

## `GET /report/findings`

The findings of the latest report as Markdown, worst first, ready to paste into an issue tracker.

---

## `GET /doctor`

Finds out why a run would not work, without starting one or calling a model. `packageName` and `deviceSerial` are optional:

```bash
curl "http://localhost:8080/doctor?packageName=com.example.myapp"
```

```json
{
  "ready": false,
  "checks": [
    { "name": "model", "ok": true, "detail": "DeepSeek key found. It is not checked with the provider" },
    { "name": "reports", "ok": true, "detail": "/home/me/artifacts/reports/runs" },
    { "name": "device", "ok": true, "detail": "emulator-5554, Pixel 9 Pro" },
    { "name": "app", "ok": false, "detail": "com.example.myapp is not installed on emulator-5554" }
  ]
}
```

A failed check says what to do. The answer is `200` either way.

---

## `GET /devices`

Lists the devices adb knows, usable or not:

```json
[{ "serial": "emulator-5554", "state": "device", "model": "Pixel 9 Pro" }]
```

Only a device whose `state` is `device` can run tests. `unauthorized` means that the phone still asks to trust this computer. `503` when adb cannot be run.

---

## `GET /personas`

Lists the personas a run can use. Each one has an `id`, a `name`, a `profile`, a `goal`, and phone settings: `fontScale`, `darkTheme`, `highContrast` and `locale`. They are defined in [Persona.kt](../src/main/kotlin/agent/persona/Persona.kt).

With a persona, the run:

1. Reads the phone's current settings, then changes font size, theme, high contrast text and the language of the app under test. The per-app language needs Android 13 or later, and an app that ships that language.
2. Tells the agent who the persona is, what the phone accepted and what it did not.
3. Puts every setting back when the run ends, fails or is stopped, and when the server shuts down.

A setting whose current value cannot be read is left alone. If the server is killed outright (`kill -9`, power loss) during a run, the settings stay changed: put them back in the phone's settings.

---

## `POST /validate-test`

Checks a scenario without a device or an LLM. Takes the same body as `POST /run-test` and answers `200 OK`:

```json
{ "valid": true, "errors": [], "warnings": ["The last step checks nothing; end on a visible result"] }
```

`/run-test` refuses a scenario with `errors`. `warnings` do not stop a run; they point at what makes runs unreliable.

---

## `POST /stop-test`

Cancels the in-flight `runAgent` coroutine. Returns immediately — does not wait for the agent to wind down. The original `POST /run-test` call then returns `200 OK` with the body `Test stopped by user`.

The Ktor process keeps running, so configuration and subsequent test runs are unaffected.

### Example

```bash
curl -X POST http://localhost:8080/stop-test
```

### Responses

| Status | When | Body |
|---|---|---|
| `200 OK` | A test was running and has been cancelled | `Test stopped` |
| `409 Conflict` | No test is currently running | `No test is running` |

The dashboard's **Run Test** button toggles to **Stop Test** while a run is in progress and calls this endpoint when clicked.

---

## `GET /models`

Lists the models that can drive the agent, by provider.

```json
{
  "providers": [
    {
      "id": "anthropic",
      "name": "Anthropic",
      "keyEnv": "CLAUDE_API_KEY",
      "keySource": "env",
      "models": [
        {
          "id": "anthropic:claude-opus-5-6",
          "name": "claude-opus-5-6",
          "supportsTemperature": false,
          "supportsCompression": false
        }
      ]
    }
  ],
  "aliases": { "Opus47": "anthropic:claude-opus-4-7" }
}
```

`keySource` is `settings` (sent to `/api-keys`), `env` (from `.env`) or `null` (no key). The key itself is never returned.

---

## `POST /api-keys`

Sets a provider's API key. It is kept in memory until the backend restarts, and wins over `.env`.

```bash
curl -X POST http://localhost:8080/api-keys \
  -H "Content-Type: application/json" \
  -d '{"provider": "openai", "apiKey": "<your key>"}'
```

| Status | When | Body |
|---|---|---|
| `200 OK` | Key stored. It is not checked with the provider | `API key saved until the backend restarts` |
| `400 Bad Request` | Unreadable body, unknown provider, empty key, or a provider that needs no key | The reason, without the key |

> The API has no authentication and the server listens on every network interface. Send keys over `localhost` only, and use `.env` on a shared network.

---

## `GET /report`

Returns the manifest of the latest run as JSON, or `404` when there is none. It is rewritten while a run is in progress.

`status` says whether the agent finished. `outcome` says whether the test passed:

| Field | Values | Meaning |
|---|---|---|
| `runId` | string | Identifies the run in [`GET /runs`](#get-runs) |
| `status` | `running`, `completed`, `failed`, `stopped` | What happened to the agent |
| `outcome` | `PASSED` | The agent finished and reported every step as passed |
| | `FAILED` | At least one step or assertion failed |
| | `HEALED` | A replay that passed only because the agent took over, see [`heal`](#post-runsrunidreplay) |
| | `INCONCLUSIVE` | A step has no verdict or is disputed, or the agent did not finish |
| | `null` | The run is still in progress |
| `steps` | list | `step`, `text`, `verdict` (`PASS`, `FAIL`, `MISSING`, or `DISPUTED` by the [verdict check](ai-agent.md#verdict-check)) and `reason` for each step |
| `assertions` | list | `id`, `type`, `passed`, `detail` and `weight` for each [assertion](assertions.md) |
| `score` | 0 to 1, or `null` | Weighted share of the assertions that passed |
| `finalOutput` | string or `null` | The agent's closing summary |
| `error` | string or `null` | Why the agent failed |
| `model` | string or `null` | Model that answered the last LLM call |
| `verdictModel` | string or `null` | Model that checked the verdicts, when that is on |
| `durationMs` | number or `null` | Wall-clock time of the run |
| `usage` | object | `llmCalls`, `inputTokens`, `outputTokens`, `totalTokens`, as reported by the provider |
| `toolCalls` | object | Number of calls per tool, counted even when logs are off |
| `appLog` | string or `null` | File with the last 5,000 lines the app wrote to logcat during the run, with secrets masked. Only when logs are on |
| `performance` | object or `null` | `frames`, `jankyFrames`, `frameP90Ms`, `frameP95Ms` and `memoryMb` of the app, read at the end of the run. `null` when the app was no longer running. Compare runs on the same device only: an emulator draws much slower than a phone |

`events` holds the tool calls and screenshots. Fetch a screenshot, a recording or the app log with `GET /report/file?path=<path from the manifest>`.

---

## `GET /runs`

Lists past runs, newest first. Each run is kept in its own folder under `$HOME_PATH/reports/runs/`. The 50 most recent are kept; starting a new run deletes the oldest beyond that, with its screenshots and video.

| Query | Meaning |
|---|---|
| `scenario` | Only runs with exactly this goal |
| `packageName` | Only runs of this app |
| `limit` | At most this many runs |

Each entry has `runId`, `startedAt`, `mode` (`scenario`, `explore` or `replay`), `scenario`, `packageName`, `status`, `outcome`, `model`, `durationMs`, `totalTokens`, `toolCalls`, `stepsPassed`, `stepsTotal`, `assertionsPassed`, `assertionsTotal` and `score`.

- `GET /runs/{runId}` returns the full manifest, in the same format as `GET /report`.
- `GET /runs/{runId}/markdown` returns a summary to paste into a pull request or an issue: outcome, cost, steps, assertions, app problems and findings.
- `GET /runs/{runId}/flow` and `GET /runs/{runId}/findings` work like [`GET /report/flow`](#get-reportflow) and [`GET /report/findings`](#get-reportfindings).
- `GET /runs/{runId}/file?path=…` returns one of its screenshots or recordings.

### `POST /runs/{runId}/replay`

Repeats what a run did, with no model: no tokens, and usually faster. **Synchronous**, and answers with the manifest of the new run, whose `mode` is `replay` and whose id is also in the `X-Run-Id` header. `POST /stop-test` stops it.

```bash
curl -X POST http://localhost:8080/runs/20260101-100000-000/replay -d '{ "values": ["hunter2"] }'
```

The body is optional:

| Field | Meaning |
|---|---|
| `values` | The values the report masked, such as a typed password, in the order they were used |
| `setup`, `timeoutSeconds`, `deviceSerial` | As in [`POST /run-test`](#post-run-test). The original `setup` is not in the report, so send it again |
| `credentials` | The credentials the recorded run typed by name. Without them the replay is refused with `400` |
| `heal` | `true` lets the agent finish the run when an action no longer works. Default `false` |

- Each action that worked is a step of the new report. Failed actions and those that only looked at the screen are left out.
- Elements are found by name, for up to 10 seconds. Of several with the same name, the one nearest to the recorded tap is used. One with no name is tapped by position.
- The checks the agent made are made again. The replay stops at the first action that no longer works, or when the app crashes, and its `outcome` is `FAILED`.
- A system dialog that does not come back is skipped.

A run that used `askScreen` cannot be replayed, because its answers came from a model.

With `heal`, the agent takes over on the screen where the replay stopped. It gets the recorded actions that are left as its steps:

- An action may be done in another way. A check must still hold as recorded.
- When every step passes, the `outcome` is `HEALED`, not `PASSED`, and `healedFrom` holds the step where the agent took over. The app has changed, so look at the difference and record the scenario again.
- This calls the model from that step on. `values` are never sent to it: a private text that is still to be typed fails its step.
- A crash, or an app that does not start, is never healed.

A failed replay means that the app no longer follows the recorded path. That can be a bug or an intended change, so run the scenario itself before you report one.

| Status | When |
|---|---|
| `400` | The report has no actions because logs were off, the number of `values` is wrong, or a pressed or dragged element has no name |
| `404` | The run is unknown or no longer kept |
| `409` | Another run is in progress |

### `GET /runs/compare?baseline={runId}&current={runId}`

What changed between two runs. Every delta is current minus baseline.

| Field | Meaning |
|---|---|
| `baseline`, `current` | The two list entries |
| `regressed` | The baseline passed and the current run did not, or a step or assertion that passed no longer does |
| `changes` | Steps and assertions whose verdict differs: `check`, `before`, `after`. Steps are matched by their text. `null` means that the run does not have the check |
| `durationMsDelta`, `totalTokensDelta`, `scoreDelta` | Differences. `null` when a run lacks the value |
| `toolCallsDelta` | Difference per tool, without the unchanged ones |

### `GET /runs/trend?scenario={goal}`

How the finished runs of one scenario behave over time. Takes the same filters as `GET /runs`. Replays are left out.

| Field | Meaning |
|---|---|
| `passRate` | 0 to 1. Inconclusive runs count as not passed |
| `flips` | How often the result changed from one run to the next. Many flips mean a flaky test |
| `medianDurationMs`, `medianTotalTokens` | Typical cost of a run |
| `runs` | The list entries, oldest first |

A run cut short because the backend died is closed as `failed` the next time the backend starts.

---

## `POST /config`

Updates the agent's runtime configuration. Survives until the JVM restarts.

Each call replaces the **whole** configuration: a field left out goes back to its default.

### Request body

| Field | Type | Default | Description |
|---|---|---|---|
| `executorInfoId` | string | `"Gemini3Pro"` | `provider:model`, case-sensitive, such as `anthropic:claude-opus-5-6`. See [`GET /models`](#get-models) |
| `verdictExecutorInfoId` | string or null | `null` | A second model that checks the steps the agent passed, as `provider:model`. See [Verdict check](ai-agent.md#verdict-check) |
| `llmTemperature` | double | `0.0` | From 0 to 2. Not sent to models that reject it |
| `maxOutputTokens` | int or null | `null` | At least 256. `null` uses the default: 16000 for Anthropic, the client's own default elsewhere |
| `maxAgentIterations` | int | `50` | From 1 to 200. Hard cap on agent steps before it gives up |
| `llmMaxAttempts` | int | `3` | From 1 to 10. Tries per model request when the provider is busy or fails |
| `parallelToolCalls` | boolean | `false` | Run tool calls from one reply at the same time. Off keeps them in order, so a tap and a screen read cannot race |
| `compressHistory` | boolean | `true` | Summarize earlier turns in long runs. Ignored for models that reject it |
| `compressionThreshold` | int | `8000` | At least 2000. Token usage that triggers compression |
| `logsEnabled` | boolean | `true` | Record tool calls in the report |
| `screenshotsEnabled` | boolean | `true` | Take a screenshot after each tool call |
| `recordingEnabled` | boolean | `false` | Record the screen |
| `logTokensConsumption` | boolean | `false` | Currently a config flag only — wire-up TBD |

Defined in [server/model/MobileTesterConfigAPI.kt](../src/main/kotlin/server/model/MobileTesterConfigAPI.kt). A model that is not in the list is accepted as long as its provider is known, so a typo only fails when a test runs. These older ids still work: `Opus47`, `DeepSeekV4Flash`, `Gemini3Pro`, `GPT52Pro`, `QWEN36B`, `Llama4`, `Grok8BExecutor`.

### Example

```bash
curl -X POST http://localhost:8080/config \
  -H "Content-Type: application/json" \
  -d '{
    "executorInfoId": "anthropic:claude-opus-5-6",
    "maxAgentIterations": 80,
    "logTokensConsumption": true
  }'
```

### Successful response

`200 OK`, body: `Configuration updated successfully`

### Error response

| Status | When | Body |
|---|---|---|
| `400 Bad Request` | Unreadable body, unknown provider, value out of range, or no API key for the provider | `Invalid configuration: <reason>` |

---

## Calling the API from the frontend

In development, the frontend hits `/api/run-test` and `/api/config`. Vite proxies them to `http://localhost:8080` and rewrites the `/api` prefix — see [web/vite.config.ts](../web/vite.config.ts):

```ts
server: {
  proxy: {
    '/api': {
      target: 'http://localhost:8080',
      changeOrigin: true,
      rewrite: (path) => path.replace(/^\/api/, '')
    }
  }
}
```

This avoids CORS configuration on the backend during local dev. For deployments, point `apiBaseUrl` in the Settings page at the real backend URL.
