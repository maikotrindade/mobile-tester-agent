# mobile-tester-agent

AI-powered mobile UI test automation for **Android, iOS, and React Native**. A Kotlin/Ktor backend exposes an HTTP API that hands natural-language scenarios to a [Koog](https://docs.koog.ai)-powered LLM agent, which drives a real device or emulator. A React/Vite dashboard under [web/](web/) lets users author scenarios and trigger runs.

## Where to find things

Full documentation lives in [docs/](docs/). Start there for anything non-trivial.

| Doc | What it covers |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Runtime topology, request lifecycle, module map |
| [docs/getting-started.md](docs/getting-started.md) | Prerequisites, env, first run |
| [docs/api.md](docs/api.md) | `POST /run-test`, `POST /stop-test`, `GET /models`, `POST /api-keys`, `POST /config`, `POST /validate-test`, `GET /runs` payloads + errors |
| [docs/assertions.md](docs/assertions.md) | Code-decided checks on a run: types, selectors, scoring |
| [docs/ai-agent.md](docs/ai-agent.md) | `MobileTestAgent`, strategy graph, system prompt, models |
| [docs/tools.md](docs/tools.md) | Tool catalog, status-prefix convention, utility layer |
| [docs/ai-skills.md](docs/ai-skills.md) | E2E test writer and maintainer skills in `skills/`, and their runner |
| [docs/mcp.md](docs/mcp.md) | MCP server in `mcp/` that exposes runs and reports to coding agents |
| [docs/frontend.md](docs/frontend.md) | React/Vite dashboard internals |
| [docs/dependencies.md](docs/dependencies.md) | Every third-party library, by reason |
| [docs/releasing.md](docs/releasing.md) | Versions, changelog, and the tag that publishes a GitHub release |

## Project layout

```
src/main/kotlin/
├── server/                    # Ktor: Application, Routing, HTTP, Monitoring
│   └── model/                 # AgentRequest, MobileTesterConfigAPI (wire DTOs)
└── agent/
    ├── MobileTestAgent.kt     # Singleton — builds & runs the Koog AIAgent
    ├── assertion/             # Assertion types, evaluation, independent final-screen read
    ├── reporting/             # ReportRecorder, RunStore (history), redaction, compare, Markdown
    ├── strategy/              # TestingStrategy.kt — Koog graph
    ├── executor/              # ModelCatalog (providers, models, clients), ApiKeys
    ├── model/                 # MobileTesterConfig, TestScenarioReport
    └── tool/
        ├── mobile/test/       # MobileTestTools, ReportingTools, utils/
        └── reporting/         # ReportingTools scaffolding (not yet wired)
web/                           # React 19 + Vite dashboard
docs/                          # Source of truth for design + API docs
```

## Backend stack

- **JDK 21** (Amazon Corretto), Kotlin **2.5.0**, Gradle wrapper (9.9+)
- **Ktor 3.6.3** (Netty) + `kotlinx.serialization`
- **Koog Agents 1.5.0** — `AIAgent`, strategy DSL, `@Tool` reflection
- **dotenv-kotlin** — loads `.env` from project root

## Frontend stack

- **React 19 + react-router-dom 7** on **Vite 8 + TypeScript 6.0**
- **axios** for `POST /run-test` and `POST /stop-test`, native `fetch` for `/models`, `/api-keys` and `/config`
- **Firebase Firestore** for scenario persistence
- Design system in [DESIGN.md](DESIGN.md), product context in [PRODUCT.md](PRODUCT.md); WCAG 2.2 AA is required in both themes
- Vite dev server proxies `/api/*` → `http://localhost:8080`

## LLM models

`agent/executor/ModelCatalog.kt` lists every tool-capable model in Koog. Selected via `POST /config` with an `executorInfoId` of the form `provider:model` (**case-sensitive**), e.g. `anthropic:claude-opus-5-6`. Old ids such as `Opus47` still work as aliases.

| Provider prefix | Koog client | Env var |
|---|---|---|
| `anthropic` | `AnthropicLLMClient` | `CLAUDE_API_KEY` |
| `openai` | `OpenAILLMClient` | `OPENAI_API_KEY` |
| `google` | `GoogleLLMClient` | `GEMINI_API_KEY` |
| `deepseek` *(default: `deepseek:deepseek-v4-flash`)* | `DeepSeekLLMClient` | `DEEP_SEEK_KEY` |
| `mistral` | `MistralAILLMClient` | `MISTRAL_API_KEY` |
| `openrouter` | `OpenRouterLLMClient` | `OPEN_ROUTER` |
| `ollama` | `OllamaClient` (local) | — |

`agent/executor/ApiKeys.kt` resolves keys. A key sent to `POST /api-keys` stays in memory and wins over `.env`. Never log or return a key.

## Critical conventions

These behaviors are load-bearing — see [docs/ai-agent.md](docs/ai-agent.md) and [docs/tools.md](docs/tools.md) for the full reasoning.

- **Status-prefixed tool returns.** Every `@Tool` returns a `String` starting with one of `OK | TAPPED | VISIBLE | NOT_VISIBLE | NOT_FOUND | AMBIGUOUS | ERROR | TIMEOUT`. The system prompt tells the LLM to pattern-match the prefix. Preserve this when adding tools — return strings, never throw.
- **Device serial pinning.** `AdbUtils.runAdb()` injects `-s <serial>` after `connectDevice()` picks a target. Don't bypass it with raw `ProcessBuilder("adb", …)` calls.
- **Agent finished ≠ test passed.** `status` says what happened to the agent, `outcome` whether the test passed. Show or gate on `outcome`. Missing evidence is never a pass.
- **Reports are redacted on write** by `ReportRecorder`. Text that leaves the run another way (console, response) goes through `ReportRecorder.redact`. Screenshots are not masked.
- **Compression threshold of 8000 tokens** (`DEFAULT_COMPRESSION_THRESHOLD`), adjustable in Settings. Lower values trigger compression too aggressively and the agent forgets which step it's on.
- **`startTestingScenario` once, first.** The system prompt forbids any "tap launcher to open the app" recovery — launch is handled programmatically. The agent stops immediately after the final-step summary; there is no explicit close step.
- **`hideKeyboard` uses `KEYCODE_BACK` (4)**, not `KEYCODE_ESCAPE`. Empirically required on the target device; documented inline.

## Common commands

```bash
./start.sh                          # Start backend (:8080) + web (:5173) and open browser
./gradlew run                       # Backend only
./gradlew compileKotlin             # Type-check Kotlin
adb devices                         # Confirm device/emulator visibility

cd web && npm install               # Frontend deps
cd web && npm run dev               # Vite dev server on :5173 (proxies /api → :8080)
cd web && npm run build             # tsc -b && vite build
cd web && npm run lint              # ESLint
```

## Environment

`.env` at project root (loaded by `dotenv-kotlin`, gitignored). See [.env.example](.env.example) for the template. At minimum one LLM key plus `HOME_PATH` (where screenshots/recordings are pulled to). For the dashboard, also `VITE_FIREBASE_*` keys.

## Adding things

- **New `@Tool`** — add a method to `MobileTestTools` with `@Tool` + `@LLMDescription`. Koog reflection picks it up; no registry edits needed. Return a status-prefixed string.
- **New model** — a Koog upgrade adds its models by itself. For one that Koog does not list, send `provider:model`, or add it to `ModelCatalog` to show it in Settings.
- **New provider** — add an entry to `ModelProvider` and its client to `AgentModel.createClient()`.

## Related repos

- Sample Android app under test: [mobile-tester-agent-sample-app](https://github.com/maikotrindade/mobile-tester-agent-sample-app)
- Background reading: [Building an Agentic AI Mobile Tester with Koog and Kotlin](https://maikotrindade.com/ai/kotlin/android/development/agents/2025/08/19/building-agentic-ai-mobile-tester-koog-kotlin.html)
