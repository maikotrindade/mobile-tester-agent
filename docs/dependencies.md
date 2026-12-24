# Dependencies

Every third-party library shipped in this project, with a one-line description of why it's here. The stack supports test
runs across **Android, iOS, and React Native**. Sources of truth:

* Backend: [build.gradle.kts](../build.gradle.kts) + [gradle.properties](../gradle.properties)
* Frontend: [web/package.json](../web/package.json)

---

## Backend (JVM)

Built on **JDK 21** (Kotlin `jvmToolchain(21)`) with **Gradle 9.9+** and **Kotlin 2.5.0**.

### Production dependencies

| Library                                                         | Version  | Role                                                                                                                                                                                                                                       |
|-----------------------------------------------------------------|----------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **[Koog Agents](https://docs.koog.ai)** (`ai.koog:koog-agents`) | `1.5.0`  | The agentic framework. Provides `AIAgent`, strategy DSL, `@Tool` reflection, executors for major LLM providers (Google, Anthropic, OpenAI, DeepSeek, Mistral AI, OpenRouter, Ollama), and event handlers. The single most important dependency in this project |
| **[Ktor Server Core](https://ktor.io)**                         | `3.6.3`  | HTTP framework — application lifecycle, routing, request/response primitives                                                                                                                                                               |
| **Ktor Server Netty**                                           | `3.6.3`  | Netty-backed engine that actually accepts connections on `:8080`                                                                                                                                                                           |
| **Ktor Server YAML Config**                                     | `3.6.3`  | Loads [application.yaml](../src/main/resources/application.yaml) (modules, deployment port)                                                                                                                                                |
| **Ktor Server Content Negotiation**                             | `3.6.3`  | Plumbs the JSON serializer into request/response bodies                                                                                                                                                                                    |
| **Ktor Serialization kotlinx-json**                             | `3.6.3`  | `kotlinx.serialization` adapter — pretty-prints, lenient, ignores unknown keys                                                                                                                                                             |
| **Ktor Server Call Logging**                                    | `3.6.3`  | Logs every incoming HTTP call at `INFO`                                                                                                                                                                                                    |
| **[Logback Classic](https://logback.qos.ch/)**                  | `1.6.10` | The SLF4J implementation; configured via [logback.xml](../src/main/resources/logback.xml)                                                                                                                                                  |
| **[dotenv-kotlin](https://github.com/cdimascio/dotenv-kotlin)** | `6.6.0`  | Loads `.env` from the project root for API keys (`GEMINI_API_KEY`, `CLAUDE_API_KEY`, `DEEP_SEEK_KEY`, `OPEN_ROUTER`, `HOME_PATH`)                                                                                                          |

### Kotlin plugins

| Plugin                           | Version | Role                                                                                                                                    |
|----------------------------------|---------|-----------------------------------------------------------------------------------------------------------------------------------------|
| `kotlin("jvm")`                  | `2.5.0` | Kotlin JVM compilation                                                                                                                  |
| `kotlin("plugin.serialization")` | `2.5.0` | Generates serializers for `@Serializable` data classes (`AgentRequest`, `MobileTesterConfigAPI`, `UiMatchResult`, `TestScenarioReport`) |
| `io.ktor.plugin`                 | `3.6.3` | Ktor Gradle plugin — fat-jar packaging and the `./gradlew run` task                                                                     |

### Runtime tooling (not a dependency, but required)

* **`adb` (Android Debug Bridge)** — every device action is a child process of `adb`. The host machine must have Android
  Platform Tools installed and an emulator/device discoverable via `adb devices`.
  See [AdbUtils.kt](../src/main/kotlin/agent/tool/mobile/test/utils/AdbUtils.kt).
* **Android `uiautomator`** — invoked over `adb shell uiautomator dump` to extract the UI hierarchy XML. Ships on every
  Android device.
* **`screencap` / `screenrecord`** — standard Android binaries used
  by [MediaUtils.kt](../src/main/kotlin/agent/tool/mobile/test/utils/MediaUtils.kt).

---

## Frontend (web)

Built with **Node 24.15+** and **TypeScript 6.0**.

### Production dependencies

| Library                                          | Version   | Role                                                                                                                                 |
|--------------------------------------------------|-----------|--------------------------------------------------------------------------------------------------------------------------------------|
| **[React](https://react.dev/)**                  | `^19.3.1` | UI library                                                                                                                           |
| **react-dom**                                    | `^19.3.1` | DOM renderer for React                                                                                                               |
| **[react-router-dom](https://reactrouter.com/)** | `^7.18.8` | Client-side routing (`/`, `/settings`, `/about`)                                                                                     |
| **[axios](https://axios-http.com/)**             | `^1.23.0` | HTTP client used to POST `/api/run-test` with a 3-min timeout and Axios-aware error handling                                         |
| **[Firebase](https://firebase.google.com/)**     | `^13.5.1` | Firestore — persists user-authored test scenarios for live sync across reloads. Initialised in [firebase.ts](../web/src/firebase.ts) |
| **[Atkinson Hyperlegible](https://fontsource.org/fonts/atkinson-hyperlegible-next)** | `^5.3.1` | Self-hosted interface and code fonts (Next + Mono) that keep similar characters distinct |
| **[axe-core](https://github.com/dequelabs/axe-core)** *(dev)* | `^4.14.1` | Accessibility checks for every route in `web/src/a11y.test.tsx` |

### Dev dependencies

| Library                             | Version   | Role                                                                |
|-------------------------------------|-----------|---------------------------------------------------------------------|
| **[Vite](https://vite.dev/)**       | `^8.4.6`  | Dev server (with the `/api` → `:8080` proxy) and production bundler |
| **@vitejs/plugin-react**            | `^6.4.0`  | React Fast Refresh + JSX transform                                  |
| **TypeScript**                      | `~6.0.3`  | Type checking (`tsc -b` runs before `vite build`)                   |
| **@types/react / @types/react-dom** | `^19.3.x` | Type definitions                                                    |
| **ESLint**                          | `^10.17.0`| Linting via the new flat-config format                              |
| **@eslint/js**                      | `^10.0.1` | Bundled ESLint recommended rules                                    |
| **typescript-eslint**               | `^8.77.0` | TS-aware lint rules                                                 |
| **eslint-plugin-react-hooks**       | `^7.1.1`  | Catches Hook-rule violations                                        |
| **eslint-plugin-react-refresh**     | `^0.5.8`  | Warns on non-component exports that break Fast Refresh              |
| **globals**                         | `^17.15.1`| Standard global variable definitions for ESLint envs                |

---

## Where versions are pinned

* **JVM versions** live in [gradle.properties](../gradle.properties):
  ```
  kotlin_version=2.5.0
  ktor_version=3.6.3
  logback_version=1.6.10
  koog_agents_version=1.5.0
  koog_beta_version=1.5.0-beta
  dotenv_kotlin_version=6.6.0
  ```
  > Note: the Kotlin and Ktor versions are also written directly in [build.gradle.kts](../build.gradle.kts); keep both in sync.
* **Frontend versions** are pinned in [web/package.json](../web/package.json) and locked
  by [web/package-lock.json](../web/package-lock.json).

---

## Why Koog?

Koog ships with everything we needed off the shelf:

* `AIAgent` + strategy DSL → no need to hand-roll the LLM ↔ tool loop.
* `@Tool` / `@LLMDescription` reflection → tools are auto-described to the LLM from their Kotlin signatures.
* Built-in executors for Google (Gemini), Anthropic (Claude), OpenAI, DeepSeek, Mistral AI, OpenRouter (GPT-4 and others), and Ollama →
  swapping providers is a one-line change.
* `nodeLLMCompressHistory` → context-window management as a node, not a special case.
* Event handlers → simple `onAgentStarting` / `onToolCallStarting` / `onAgentCompleted` callbacks for logging and result
  capture.

The trade-off is coupling: anything strange about Koog's behaviour is also strange about ours. So far that has been a
net win.
