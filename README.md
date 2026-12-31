# Mobile Tester Agent

[![Kotlin](https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![JDK](https://img.shields.io/badge/JDK-21-007396?logo=openjdk&logoColor=white)](https://adoptium.net)
[![Ktor](https://img.shields.io/badge/Ktor-3.6.3-087CFA?logo=ktor&logoColor=white)](https://ktor.io)
[![Koog](https://img.shields.io/badge/Koog-1.5.0-FF6F00)](https://docs.koog.ai)
[![Gradle](https://img.shields.io/badge/Gradle-9.9+-02303A?logo=gradle&logoColor=white)](https://gradle.org)
[![React](https://img.shields.io/badge/React-19-61DAFB?logo=react&logoColor=black)](https://react.dev)
[![Vite](https://img.shields.io/badge/Vite-8-646CFF?logo=vite&logoColor=white)](https://vitejs.dev)
[![Release](https://img.shields.io/github/v/release/maikotrindade/mobile-tester-agent?include_prereleases)](https://github.com/maikotrindade/mobile-tester-agent/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![PRs Welcome](https://img.shields.io/badge/PRs-welcome-brightgreen.svg)](https://github.com/maikotrindade/mobile-tester-agent/pulls)

AI-powered UI test automation for **Android, iOS, and React Native** — author scenarios in natural language, let a [Koog](https://docs.koog.ai)-powered LLM agent drive a real device or emulator.

![The dashboard runs a four-step chat scenario while the agent drives the sample app on an Android emulator, then shows the passed report](docs/assets/dashboard-demo.gif)

---

## Get Started

**Prerequisites:** JDK 21, Android Platform Tools (`adb`), Node 24.15+ for the dashboard, one LLM API key (DeepSeek, Gemini, Claude, OpenRouter, or local Ollama).

```bash
# 1. Configure environment
cp .env.example .env          # then fill in at least one LLM key + HOME_PATH

# 2. One-shot: backend (:8080) + dashboard (:5173) + open browser
./start.sh

# — or run them separately —
./gradlew run                                  # backend only
cd web && npm install && npm run dev           # dashboard only
```

To run only the backend without building it, download the jar from the [latest release](https://github.com/maikotrindade/mobile-tester-agent/releases), and start it in a folder that has your `.env`:

```bash
java -jar mobile-tester-agent-0.1.0.jar
```

Trigger a test scenario:

```bash
curl -X POST http://localhost:8080/run-test \
  -H "Content-Type: application/json" \
  -d '{
    "goal": "Verify the login flow",
    "packageName": "com.example.myapp",
    "steps": [
      "Tap Login",
      "Enter username test@example.com",
      "Enter password hunter2",
      "Tap Submit",
      "Verify Profile screen is visible"
    ]
  }'
```

> `packageName` is the platform-native identifier of the app under test — Android package id, iOS bundle id, or the bundle of a React Native app. It is supplied by the caller (or set in the dashboard's **Settings → App Identifier** field); there is no hardcoded default.
Full walkthrough: [docs/getting-started.md](docs/getting-started.md).

---

## Architecture

A Kotlin/Ktor server receives a scenario, a Koog `AIAgent` reasons step-by-step, and a platform-aware tool layer drives the device under test.

```mermaid
flowchart LR
    UI("🖥️ <b>Dashboard</b><br/>React + Vite")
    API("⚡ <b>API</b><br/>Ktor")
    AGENT("🤖 <b>Agent</b><br/>Koog")
    LLM("🧠 <b>LLM</b><br/>cloud or local")
    TOOLS("🛠️ <b>Tools</b><br/>tap · swipe · verify")
    APP("📱 <b>Mobile app</b><br/>Android · iOS<br/>React Native")

    UI <-->|scenario / report| API
    API <--> AGENT
    AGENT <-->|reason| LLM
    AGENT <-->|act| TOOLS
    TOOLS <--> APP

    classDef edge fill:#334155,stroke:#334155,color:#ffffff
    classDef core fill:#4f46e5,stroke:#4f46e5,color:#ffffff
    classDef target fill:#047857,stroke:#047857,color:#ffffff
    class UI,API edge
    class AGENT,LLM,TOOLS core
    class APP target
```

Detailed design lives in [docs/](docs/):

| Doc | What it covers |
|---|---|
| [Architecture](docs/architecture.md) | Runtime topology, request lifecycle, module map |
| [Getting Started](docs/getting-started.md) | Prerequisites, env vars, first test run |
| [HTTP API](docs/api.md) | `POST /run-test`, `POST /stop-test`, `GET /models`, `POST /api-keys`, `POST /config`, payloads and errors |
| [Assertions](docs/assertions.md) | Checks decided by code: tools used, final screen, budgets |
| [AI Agent](docs/ai-agent.md) | Strategy graph, system prompt, LLM models |
| [Tools](docs/tools.md) | Full `MobileTestTools` catalog and ADB/UiAutomator utilities |
| [AI Skills](docs/ai-skills.md) | Skills for Claude, Codex, Gemini and Grok that write and maintain E2E tests |
| [MCP server](docs/mcp.md) | Run tests and read reports from Claude Code, Cursor or Codex |
| [Frontend (web)](docs/frontend.md) | React 19 + Vite dashboard, theming, i18n, Firestore |
| [Dependencies](docs/dependencies.md) | Every third-party library used in backend and frontend |
| [Releasing](docs/releasing.md) | Versions, changelog and how to publish a release |

---

## References

- [Koog Documentation](https://docs.koog.ai) — the agentic framework powering the LLM ↔ tool loop
- [Building an Agentic AI Mobile Tester with Koog and Kotlin](https://maikotrindade.com/ai/kotlin/android/development/agents/2025/08/19/building-agentic-ai-mobile-tester-koog-kotlin.html) — the blog post behind this project
- [mobile-tester-agent-sample-app](https://github.com/maikotrindade/mobile-tester-agent-sample-app) — sample Android app under test
- [How to Actually Test Autonomous AI Agents](https://maikotrindade.com/ai-agents/testing/2026/05/20/testing-autonomous-ai-agents.html)

---

## Contributing

Fixes, tools, models and docs are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) for the code rules, the checks to run and the commit format.

---

## License

Released under the [MIT License](LICENSE). © 2026 Maiko Trindade.
