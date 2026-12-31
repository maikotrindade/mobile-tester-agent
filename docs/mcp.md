# MCP server

[mcp/server.py](../mcp/server.py) lets a coding agent such as Claude Code, Cursor or Codex run tests and read their reports, without leaving the conversation. It speaks [MCP](https://modelcontextprotocol.io) over stdio and forwards each call to the [HTTP API](api.md) of a running backend. It needs only Python 3.9+.

## Install

Start the backend with `./gradlew run`, then add the server to your agent. Use the absolute path of this repository.

```bash
claude mcp add mobile-tester -- python3 /path/to/mobile-tester-agent/mcp/server.py
```

Cursor, in `.cursor/mcp.json`:

```json
{
  "mcpServers": {
    "mobile-tester": { "command": "python3", "args": ["/path/to/mobile-tester-agent/mcp/server.py"] }
  }
}
```

Codex, in `~/.codex/config.toml`:

```toml
[mcp_servers.mobile-tester]
command = "python3"
args = ["/path/to/mobile-tester-agent/mcp/server.py"]
```

| Environment variable | Meaning |
|---|---|
| `MTA_URL` | Address of the backend, `http://localhost:8080` by default |
| `MTA_DEVICE` | Serial of the device to use when several are attached |

Set them in the configuration of the agent, for example with `claude mcp add -e MTA_DEVICE=emulator-5554 …`.

## Tools

| Tool | What it does |
|---|---|
| `check_setup` | Checks the model, the device and the app |
| `validate_test` | Finds mistakes in a test without running it |
| `run_test` | Runs a test and returns its report. Costs tokens |
| `replay_run` | Repeats an earlier run without an LLM |
| `wait_for_run` | Waits for the run in progress and returns its report |
| `stop_run` | Stops the run in progress |
| `list_runs` | Lists past runs with their outcome |
| `get_report` | Reads the report of one run |

- **Long runs.** Some agents give up on a tool call after a minute. `run_test` and `replay_run` therefore return after 45 seconds while the run goes on, and `wait_for_run` picks it up. If the agent closes in the meantime, find the run with `list_runs`.
- **A failed test is not a tool error.** The report says `PASSED`, `FAILED` or `INCONCLUSIVE`. A tool error means that nothing was tested, for example because the backend is not running.
- **Unknown arguments are refused**, so a misspelled `assertions` cannot turn into a test that checks less.
- **Untrusted text.** Reports quote the app under test. The server tells the agent to treat that as data.
- **Secrets.** `secrets` masks values in the report, but the coding agent has seen them, because it wrote the test. Use test accounts only.

API keys and settings cannot be changed from here. Use the dashboard or `.env`.
