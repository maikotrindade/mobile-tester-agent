#!/usr/bin/env python3
"""Score scenarios, to compare LLMs or to see whether a change made the agent better or worse.

  benchmark.py run     FILE... [--executor ID]... [--repeat N]   run and score; repeat --executor to compare LLMs
  benchmark.py compare OLD.json NEW.json                         what changed between two benchmarks

Every run gets 0 to 100 points: 70% correctness, 30% efficiency against the scenario's "budget".
Exit codes: 0 = ok, 1 = compare found a regression, 2 = nothing, or not everything, could be measured.
"""
import argparse
import datetime
import json
import statistics
import subprocess
import sys
from pathlib import Path

import e2e

# Share of each budget in the efficiency score.
BUDGET_WEIGHTS = {"seconds": 0.40, "tokens": 0.35, "toolCalls": 0.25}
CORRECTNESS, EFFICIENCY = 0.7, 0.3
# A run that did not pass never beats one that did, however fast it was.
NOT_PASSED_CAP, FORBIDDEN_CALL_CAP, APP_ESCAPE_CAP = 60, 40, 0
REGRESSION_POINTS = 5


def cost(result):
    return {"seconds": result["seconds"],
            "tokens": (result.get("usage") or {}).get("totalTokens") or None,  # None: the LLM reported none
            "toolCalls": sum((result.get("toolCalls") or {}).values())}


def score(result, budget):
    """Points for one judged run, or None when nothing was tested."""
    if result["verdict"] == e2e.INFRA:
        return None
    assertions = result.get("assertions") or []
    checks = [(s["verdict"] == "PASS", 1) for s in result["steps"]]
    checks += [(a["passed"], a["weight"]) for a in assertions]
    correctness = sum(w for ok, w in checks if ok) / sum(w for _, w in checks)

    spent = cost(result)
    measured = {k: w for k, w in BUDGET_WEIGHTS.items() if budget.get(k) and spent[k] is not None}
    if measured:
        used = sum(w * min(1, budget[k] / max(spent[k], 1)) for k, w in measured.items()) / sum(measured.values())
        points = 100 * (CORRECTNESS * correctness + EFFICIENCY * used)
    else:
        points = 100 * correctness

    failed = {a["type"] for a in assertions if not a["passed"]}
    if result["verdict"] != e2e.PASS:
        points = min(points, NOT_PASSED_CAP)
    if "no_tool_called" in failed:
        points = min(points, FORBIDDEN_CALL_CAP)
    if "no_app_escape" in failed:
        points = min(points, APP_ESCAPE_CAP)
    return round(points, 1)


def lint_budget(budget):
    if not isinstance(budget, dict):
        return ["'budget' must be an object"]
    return [f"budget: '{k}' must be one of {', '.join(BUDGET_WEIGHTS)} with a positive number" for k, v in budget.items()
            if k not in BUDGET_WEIGHTS or isinstance(v, bool) or not isinstance(v, (int, float)) or v <= 0]


def summarize(name, executor, budget, results):
    tested = [r for r in results if r["verdict"] != e2e.INFRA]
    entry = {"scenario": name, "executor": executor,
             "model": next((r["model"] for r in tested if r.get("model")), None),
             "runs": len(tested), "passed": sum(r["verdict"] == e2e.PASS for r in tested),
             "infra": len(results) - len(tested), "score": None}
    if tested:
        entry["score"] = round(statistics.mean(score(r, budget) for r in tested), 1)
        for key in BUDGET_WEIGHTS:
            values = [cost(r)[key] for r in tested if cost(r)[key] is not None]
            entry[key] = statistics.median(values) if values else None
    return entry


def show(value):
    return "-" if value is None else f"{value:g}" if isinstance(value, float) else str(value)


def table(header, rows):
    lines = ["| " + " | ".join(header) + " |", "|" + "---|" * len(header)]
    return "\n".join(lines + ["| " + " | ".join(show(c).replace("|", "\\|") for c in row) + " |" for row in rows])


def to_markdown(entries):
    rows = [(e["scenario"], e["model"] or e["executor"], e["score"], f"{e['passed']}/{e['runs']}",
             e.get("seconds"), e.get("tokens"), e.get("toolCalls")) for e in entries]
    page = table(("Scenario", "Model", "Score", "Passed", "Seconds", "Tokens", "Tool calls"), rows)
    executors = list(dict.fromkeys(e["executor"] for e in entries))
    if len(executors) > 1:
        ranking = []
        for x in executors:
            scores = [e["score"] for e in entries if e["executor"] == x]
            # A mean over fewer scenarios would not be comparable with the others.
            ranking.append((x, None if None in scores else round(statistics.mean(scores), 1)))
        ranking.sort(key=lambda r: -1 if r[1] is None else r[1], reverse=True)
        page += "\n\n" + table(("Executor", "Mean score"), ranking)
    return page


def cmd_run(args):
    scenarios = [(f, e2e.load(f)) for f in args.files]
    names = [Path(f).stem for f in args.files]
    if len(set(names)) != len(names):
        raise e2e.InfraError("two scenario files have the same name, so their results could not be told apart")
    if e2e.cmd_validate(args):
        return 2
    problems = [f"{f}: {p}" for f, s in scenarios for p in lint_budget(s.get("budget", {}))]
    if problems:
        raise e2e.InfraError("; ".join(problems))
    e2e.check_ready(scenarios)

    root = Path(args.out) / datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
    entries = []
    for number, executor in enumerate(args.executor or [None], 1):
        if executor:
            e2e.use_executor(executor)
        for name, (_, s) in zip(names, scenarios):
            results = []
            for i in range(1, args.repeat + 1):
                out = root / f"executor-{number}" / name / f"run-{i}"
                out.mkdir(parents=True)
                results.append(e2e.run_once(s, out, args.timeout))
                print(f"{results[-1]['verdict']} {name} {executor or ''} run {i}/{args.repeat}", flush=True)
                if results[-1]["verdict"] == e2e.INFRA:
                    print(f"  - {results[-1]['reasons'][0]}")
                    break
            entries.append(summarize(name, executor or "current", s.get("budget", {}), results))

    page = to_markdown(entries)
    (root / "benchmark.json").write_text(json.dumps(entries, indent=2, ensure_ascii=False), encoding="utf-8")
    (root / "benchmark.md").write_text(page + "\n", encoding="utf-8")
    print(f"\n{page}\n\nSaved in {root}")
    return 2 if any(e["infra"] for e in entries) else 0


def by_key(entries, with_executor):
    return {(e["scenario"], e["executor"] if with_executor else None): e for e in entries}


def compare(old, new):
    """Return (rows, regressed). Two benchmarks of one executor each are compared even if it is not the same."""
    several = any(len({e["executor"] for e in entries}) > 1 for entries in (old, new))
    before, after = by_key(old, several), by_key(new, several)
    rows, regressed = [], False
    for key in before.keys() | after.keys():
        a, b = before.get(key), after.get(key)
        if not a or not b or a["score"] is None or b["score"] is None:
            rows.append((key[0], key[1], a and a["score"], b and b["score"], None, "not comparable"))
            continue
        change = round(b["score"] - a["score"], 1)
        worse = change <= -REGRESSION_POINTS or b["passed"] / b["runs"] < a["passed"] / a["runs"]
        regressed = regressed or worse
        rows.append((key[0], key[1], a["score"], b["score"], change,
                     "worse" if worse else "better" if change >= REGRESSION_POINTS else "same"))
    return sorted(rows, key=lambda r: (r[0], r[1] or "")), regressed


def cmd_compare(args):
    rows, regressed = compare(e2e.load(args.old), e2e.load(args.new))
    print(table(("Scenario", "Executor", "Old", "New", "Change", "Result"), rows))
    if regressed:
        return 1
    return 2 if any(r[-1] == "not comparable" for r in rows) else 0


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)
    r = sub.add_parser("run")
    r.add_argument("files", nargs="+")
    r.add_argument("--executor", action="append", help="executorInfoId to measure; replaces the whole backend config")
    r.add_argument("--repeat", type=int, default=3)
    r.add_argument("--timeout", type=int, default=600, help="seconds per run")
    r.add_argument("--out", default="e2e/results/benchmarks")
    c = sub.add_parser("compare")
    c.add_argument("old")
    c.add_argument("new")
    args = p.parse_args()
    try:
        return {"run": cmd_run, "compare": cmd_compare}[args.cmd](args)
    except (e2e.InfraError, TimeoutError, subprocess.TimeoutExpired) as e:
        print(f"INFRA {e or 'timeout'}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
