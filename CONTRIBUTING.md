# Contributing

Thanks for helping improve Mobile Tester Agent. An LLM reads this project's tool results and prompts while it drives a real device, so a small wording change can alter how a test runs. Keep changes focused, and show how you checked them.

## What to contribute

- **Fixes**: wrong verdicts, failed taps, crashes, dashboard bugs, outdated docs.
- **Tools** that let the agent do or verify something new on the device.
- **Models and providers** that the catalog does not cover.
- **Dashboard** improvements, including accessibility and translations.
- **Skills** in `skills/` that help coding agents write and maintain E2E tests.

For a new feature or a change to the agent's strategy or system prompt, open an issue first so we can agree on scope before you write it.

## Repository layout

```
src/main/kotlin/
  server/              # Ktor routes and request/response models
  agent/               # Koog agent, strategy, tools, assertions, reporting
src/test/kotlin/       # backend tests
web/                   # React + Vite dashboard
skills/                # E2E test writer and maintainer skills
  tests/               # tests for the Python runner scripts
docs/                  # design and API docs
```

[docs/architecture.md](docs/architecture.md) has the full module map.

## Set up

You need JDK 21, `adb`, a device or emulator, and Node 24.15+ for the dashboard. You also need one LLM API key, or a local Ollama.

```bash
cp .env.example .env    # add an LLM key and HOME_PATH
./start.sh              # backend on :8080, dashboard on :5173
```

[docs/getting-started.md](docs/getting-started.md) has the full walkthrough. If you have no app to test against, use the [sample app](https://github.com/maikotrindade/mobile-tester-agent-sample-app).

The automated tests need neither a device nor an API key.

## Code rules

### Agent and tools

- **Start every tool result with a status prefix.** Use one from the [status-prefix table](docs/tools.md#1-status-prefix-convention). The LLM matches on it to choose its next move.
- **Return errors, don't throw them.** Return `"ERROR: <reason>"`. An exception ends the run.
- **Do one thing per tool.** Keep acting and verifying separate.
- **Call `adb` through `AdbUtils.runAdb()`.** It targets the selected device. A raw `ProcessBuilder("adb", …)` can reach the wrong one.
- **Gate on `outcome`, not `status`.** `status` says what happened to the agent, and `outcome` says whether the test passed. Missing evidence is never a pass.
- **Protect secrets.** Never log or return an API key. Pass run text that leaves outside the report through `ReportRecorder.redact`.

[Adding a new tool](docs/tools.md#5-adding-a-new-tool) covers the annotations and description format.

### Dashboard

- Meet WCAG 2.2 AA in both the light and dark themes. [DESIGN.md](DESIGN.md) describes the design system.
- Add every UI string to both `en` and `fr` in `web/src/i18n/translations.ts`.

### Skills

- Edit the files in `skills/`. `.agents/skills` and `.claude/skills` are links to that folder.
- Add or update tests in `skills/tests/` when you change a runner script.

## Keeping the docs in sync

Update the matching doc in the same pull request:

| You changed | Update |
|---|---|
| An endpoint or payload | [docs/api.md](docs/api.md) |
| A tool | [docs/tools.md](docs/tools.md) |
| The strategy, system prompt or models | [docs/ai-agent.md](docs/ai-agent.md) |
| An assertion type | [docs/assertions.md](docs/assertions.md) |
| The dashboard | [docs/frontend.md](docs/frontend.md) |
| A skill or its runner | [docs/ai-skills.md](docs/ai-skills.md) |
| The MCP server | [docs/mcp.md](docs/mcp.md) |
| A dependency | [docs/dependencies.md](docs/dependencies.md) |
| Anything users will notice | The `Unreleased` section of [CHANGELOG.md](CHANGELOG.md) |
| An environment variable | [.env.example](.env.example) and [docs/getting-started.md](docs/getting-started.md) |

## Checks before opening a pull request

CI runs these same checks. Run the ones for the parts you changed, from the repo root.

```bash
# Backend
./gradlew test
```

```bash
# Skill runner scripts
python3 -m unittest discover skills/tests
```

```bash
# MCP server
python3 -m unittest discover mcp/tests
```

```bash
# Dashboard
(cd web && npm ci && npm run lint && npm test && npm run build)
```

If you changed a tool, the strategy or the system prompt, also run a scenario on a device or emulator. Unit tests can't show how the LLM reacts. To compare results before and after your change, use the [benchmark script](docs/ai-skills.md#compare-llms). It calls your LLM provider, so runs may cost money.

## Commits and pull requests

- Branch from `main` with a descriptive kebab-case name, such as `fix/exploration-history` or `feature/system-dialogs`.
- Write commit messages in [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) form, in 15 words or fewer:
  - `feat`: a new capability
  - `fix`: a bug fix
  - `docs`: documentation only
  - `test`: tests only
  - `refactor`: a code change that keeps behavior the same
  - `ci`: workflow changes
  - `build`: dependencies and build configuration
  - `chore`: other maintenance
- Add a scope when it helps, such as `agent`, `tools`, `report`, `web` or `skills`: `feat(tools): read and answer system dialogs`.
- Keep each commit to one logical change. A pull request can hold several commits.
- In the pull request, say what changed, why, and how you tested it. Name the device and LLM if you ran a scenario, and add screenshots for dashboard changes.

Maintainers publish versions as described in [docs/releasing.md](docs/releasing.md).

## Reporting a problem

[Open an issue](https://github.com/maikotrindade/mobile-tester-agent/issues) with:

- the scenario: goal, steps and app type
- what you expected and what happened
- the device, OS version and LLM (`provider:model`)
- the relevant part of the run report or backend log

Remove API keys, passwords and personal data first. Reports mask text that looks like a credential, but not personal data, and screenshots are not masked at all.

## License

By contributing, you agree that your contributions are licensed under the [MIT License](LICENSE), the license of this repository.
