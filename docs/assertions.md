# Assertions

The agent judges its own steps, and an LLM can be wrong about that: it may accept a lookalike label or skip a check. Assertions are decided by code, from what the run recorded. A run is `PASSED` only when every step **and** every assertion passed.

Send them with `POST /run-test`:

```json
{
  "goal": "Search finds an article",
  "packageName": "com.example.myapp",
  "steps": ["Tap 'Search'", "Type 'kotlin' in the search field", "Verify 'Results' is visible"],
  "assertions": [
    { "id": "typed-query", "type": "tool_called", "tool": "inputText", "argsMatch": { "text": "^kotlin$" } },
    { "id": "results-shown", "type": "screen_contains", "pattern": "Results", "weight": 2 },
    { "id": "stayed-in-app", "type": "no_app_escape" },
    { "id": "efficient", "type": "tool_calls_at_most", "max": 25 }
  ]
}
```

## Types

| `type` | Fields | Passes when |
|---|---|---|
| `tool_called` | a call selector | At least one tool call matches |
| `no_tool_called` | a call selector | No tool call matches |
| `tool_call_sequence` | `sequence`: list of call selectors | The calls happened in this order. Other calls may come in between |
| `tool_calls_at_most` | `max` | The run made at most `max` tool calls |
| `tokens_at_most` | `max` | The run used at most `max` tokens |
| `output_contains`, `no_output_contains` | `pattern` | The agent's closing summary matches, or does not |
| `screen_contains`, `no_screen_contains` | `pattern` | A text, content description or resource id on the final screen matches, or none does |
| `no_app_escape` | `allow`: extra package names, optional | The app under test was in front after every tool call. Permission dialogs are always allowed |

Each one also takes an optional `id`, unique within the scenario, and a `weight` (default 1).

**Call selector:** `tool` (exact name) or `toolPattern`, plus optional `argsMatch` (argument name to pattern) and `resultPattern`. The tool names are in [tools.md](tools.md). An argument the agent left out counts as empty text.

**Patterns** are regular expressions that may match anywhere in the text. Use `^…$` for the whole text and `(?i)` at the start to ignore case.

## Good to know

- The final screen is read from the device after the agent stops, not through the agent's tools.
- When the evidence is missing, the assertion fails, including the `no_…` ones: nothing was proven.
- Assertions are also evaluated on a run that was stopped or that failed. The run stays `INCONCLUSIVE`, or `FAILED` if a step failed, but the results help the diagnosis.
- `no_app_escape` reads the foreground app after every tool call, which adds a little time to each.
- Mistakes such as an invalid pattern are reported before the run starts. Use [`POST /validate-test`](api.md#post-validate-test) to check a scenario on its own.

Results are in the [run report](api.md#get-report) under `assertions` and `score`. The code is in [agent/assertion/](../src/main/kotlin/agent/assertion/).
