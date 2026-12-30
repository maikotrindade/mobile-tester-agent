# AI skills

Two [Agent Skills](https://agentskills.io) let a coding agent use this project to write and maintain end-to-end tests. They live in [skills/](../skills/) and work with Claude Code, Codex, Gemini CLI, and Grok Build.

| Skill | What it does |
|---|---|
| [mobile-e2e-test-writer](../skills/mobile-e2e-test-writer/SKILL.md) | Studies the app, chooses journeys, writes scenarios, and proves they pass |
| [mobile-e2e-test-maintainer](../skills/mobile-e2e-test-maintainer/SKILL.md) | Finds why a scenario fails, repairs it if the test is at fault, and reports app bugs instead of hiding them |

Both cover Android apps and React Native apps on Android. For React Native apps they also use [awesome-react-native-skills](https://github.com/maikotrindade/awesome-react-native-skills). iOS is not supported, because the backend drives devices through ADB.

## Install

Inside this repository there is nothing to install: `.agents/skills` (Codex, Gemini CLI) and `.claude/skills` (Claude Code, Grok Build) link to `skills/`.

To use them in your app's repository, install both, since the maintainer uses the writer's runner:

```bash
# Codex, Gemini CLI, Grok Build
mkdir -p ~/.agents/skills && cp -r skills/mobile-e2e-test-* ~/.agents/skills/
```

```bash
# Claude Code
mkdir -p ~/.claude/skills && cp -r skills/mobile-e2e-test-* ~/.claude/skills/
```

Then start the backend and a device, open your agent in the app's repository, and ask, for example, "write E2E tests for the search flow" or "the checkout scenario is failing, find out why".

## The runner

`POST /run-test` answers `200` even when steps fail. [e2e.py](../skills/mobile-e2e-test-writer/scripts/e2e.py) decides the real result from the per-step verdicts, the tool calls in the report of that run, and its own reading of the final screen. It needs only Python 3.9+ and `adb`.

```bash
python3 skills/mobile-e2e-test-writer/scripts/e2e.py run e2e/scenarios/search.json --repeat 3
```

| Exit code | Meaning |
|---|---|
| `0` | Every run passed, with evidence |
| `1` | A run failed, or passed without evidence |
| `2` | Nothing was tested: backend, device, app, or LLM problem |

### Compare LLMs

[benchmark.py](../skills/mobile-e2e-test-writer/scripts/benchmark.py) runs the same scenarios with several LLMs and scores each one. It also shows whether a prompt or tool change made the agent better or worse.

```bash
python3 skills/mobile-e2e-test-writer/scripts/benchmark.py run e2e/scenarios/*.json \
  --executor deepseek:deepseek-v4-flash --executor anthropic:claude-opus-5-6
```

```bash
python3 skills/mobile-e2e-test-writer/scripts/benchmark.py compare old/benchmark.json new/benchmark.json
```

A run gets 0 to 100 points:

- **70% correctness**: the share of steps and [assertions](assertions.md) that passed, by weight.
- **30% efficiency**: time (40%), tokens (35%) and tool calls (25%) against the scenario's `budget`. A run within its budget gets full marks. Without a budget, only correctness counts.
- A run that did not pass gets at most 60 points. A failed `no_tool_called` lowers that to 40, and a failed `no_app_escape` to 0.

Runs in which nothing was tested are left out of the score, and the command exits with `2`. `compare` exits with `1` when a scenario passes less often or loses 5 points or more. Each run calls a paid LLM, so scenarios × LLMs × `--repeat` (default 3) adds up.

The scenario format is described in [scenario-format.md](../skills/mobile-e2e-test-writer/references/scenario-format.md).
