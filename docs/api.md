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
| `secrets` | string[] | no | Values to mask in the report, the logs and the response, such as a test password |

Text typed into a password-like field, `password: value` pairs, `Authorization` values and URL queries are masked even when they are not listed. **Screenshots and recordings are not masked.**

Defined in [server/model/AgentRequest.kt](../src/main/kotlin/server/model/AgentRequest.kt).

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
      "Enter password hunter2",
      "Tap Submit",
      "Verify the Profile screen is visible"
    ]
  }'
```

### Successful response

`200 OK`, `text/plain` — the body is the agent's final assistant message, prefixed with `onAgentFinished: `:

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
| `500 Internal Server Error` | Agent throws | `Error: <ExceptionClass>: <message>` |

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

## `GET /report`

Returns the manifest of the latest run as JSON, or `404` when there is none. It is rewritten while a run is in progress.

`status` says whether the agent finished. `outcome` says whether the test passed:

| Field | Values | Meaning |
|---|---|---|
| `status` | `running`, `completed`, `failed`, `stopped` | What happened to the agent |
| `outcome` | `PASSED` | The agent finished and reported every step as passed |
| | `FAILED` | At least one step failed |
| | `INCONCLUSIVE` | A step has no verdict, or the agent did not finish |
| | `null` | The run is still in progress |
| `steps` | list | `step`, `text`, `verdict` (`PASS`, `FAIL`, `MISSING`) and `reason` for each step |
| `finalOutput` | string or `null` | The agent's closing summary |
| `error` | string or `null` | Why the agent failed |
| `model` | string or `null` | Model that answered the last LLM call |
| `durationMs` | number or `null` | Wall-clock time of the run |
| `usage` | object | `llmCalls`, `inputTokens`, `outputTokens`, `totalTokens`, as reported by the provider |
| `toolCalls` | object | Number of calls per tool, counted even when logs are off |

`events` holds the tool calls and screenshots. Fetch a screenshot or recording with `GET /report/file?path=<path from the manifest>`.

---

## `POST /config`

Updates the agent's runtime configuration. Survives until the JVM restarts.

### Request body

| Field | Type | Default | Description |
|---|---|---|---|
| `executorInfoId` | string | `"Gemini3Pro"` | Case-sensitive. One of: `Opus47`, `DeepSeekV4Flash`, `Gemini3Pro`, `GPT52Pro`, `QWEN36B`, `Llama4`, `Grok8BExecutor` |
| `llmTemperature` | double | `0.0` | Forwarded to `LLMParams.temperature`. `0` = deterministic |
| `maxAgentIterations` | int | `50` | Hard cap on agent reasoning steps before it gives up |
| `logTokensConsumption` | boolean | `false` | Currently a config flag only — wire-up TBD |

Defined in [server/model/MobileTesterConfigAPI.kt](../src/main/kotlin/server/model/MobileTesterConfigAPI.kt). The `toMobileConfig()` extension function maps `executorInfoId` strings to concrete `ExecutorInfo` instances:

```kotlin
"Opus47"          -> Opus47Executor()
"DeepSeekV4Flash" -> DeepSeekV4FlashExecutor()
"Gemini3Pro"      -> Gemini3ProExecutor()
"QWEN36B"         -> QWEN36BExecutor()
"Llama4"          -> Llama4Executor()
"GPT52Pro"        -> GPT52ProExecutor()
"Grok8BExecutor"  -> Grok8BExecutor()
```

An unknown id triggers `400 Bad Request` with `Invalid configuration: Unknown executorInfoId: <id>`.

### Example

```bash
curl -X POST http://localhost:8080/config \
  -H "Content-Type: application/json" \
  -d '{
    "executorInfoId": "Opus47",
    "llmTemperature": 0.0,
    "maxAgentIterations": 80,
    "logTokensConsumption": true
  }'
```

### Successful response

`200 OK`, body: `Configuration updated successfully`

### Error response

| Status | When | Body |
|---|---|---|
| `400 Bad Request` | Deserialization failure or unknown executor | `Invalid configuration: <reason>` |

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
