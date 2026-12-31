# Changelog

Notable changes to this project. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow [Semantic Versioning](https://semver.org/spec/v2.0.0.html). [docs/releasing.md](docs/releasing.md) describes how a release is made.

## [Unreleased]

## [0.1.0] - 2026-12-31

First tagged release.

### Added

- **Agent**: runs natural-language scenarios on a device, stops on loops and time limits, detects crashes and ANRs, and can explore an app on its own.
- **Tools**: tap, type, swipe, drag, wait, deep links, system dialogs, network and rotation changes, accessibility audit, and questions about the screen picture.
- **Verdicts**: per-step results, declarative assertions, and an optional second model that checks passed steps.
- **Reports**: run history, comparison, token usage, secret masking, and export as Markdown or a Maestro flow.
- **Replays**: repeat a recorded run without a model, and let the agent take over when the replay no longer works.
- **Credentials**: typed into the app without showing them to the model.
- **Models**: Anthropic, OpenAI, Google, DeepSeek, Mistral, OpenRouter and local Ollama, selected at runtime.
- **Dashboard**: write and run scenarios, change settings, and browse reports, in light and dark themes.
- **Skills and MCP server**: let coding agents write, run and maintain E2E tests.

[Unreleased]: https://github.com/maikotrindade/mobile-tester-agent/compare/v0.1.0...HEAD
[0.1.0]: https://github.com/maikotrindade/mobile-tester-agent/releases/tag/v0.1.0
