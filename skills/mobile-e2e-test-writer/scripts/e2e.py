#!/usr/bin/env python3
"""Run mobile-tester-agent scenarios and judge them on evidence, not on HTTP status.

  e2e.py doctor   [--package PKG]          backend, device and app checks
  e2e.py screen                            what is on the device screen right now
  e2e.py validate FILE...                  lint scenario files, no device needed
  e2e.py run      FILE... [--repeat N]     run, judge, and archive the evidence

Exit codes: 0 = every run PASS, 1 = a run was FAIL or UNPROVEN, 2 = INFRA (nothing was tested).
MTA_DEVICE picks the device by its serial when several are attached.
Standard library only. Needs `adb` on PATH, on the machine that runs the backend.
"""
import argparse
import datetime
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

BASE_URL = os.environ.get("MTA_URL", "http://localhost:8080")
DEVICE = os.environ.get("MTA_DEVICE")
REQUEST_FIELDS = ("goal", "packageName", "steps", "assertions", "setup", "persona", "secrets")
PASS, FAIL, UNPROVEN, INFRA = "PASS", "FAIL", "UNPROVEN", "INFRA"
ACTIONS = {"tap", "tapByCoordinates", "inputText", "goBack", "swipeUp", "swipeDown",
           "scrollVertically", "scrollHorizontally", "launchAppByPackage", "startTestingScenario",
           "longPress", "doubleTap", "drag", "handleDialog", "openLink",
           "setNetwork", "rotateScreen", "backgroundApp"}
VERDICT_RE = re.compile(r"Step[ \t]*(\d+)\b[ \t:*_.\-–—]*(PASS|FAIL)(?:ED)?\b[ \t:*_\-–—]*(.*)", re.I)
ASSERT_RE = re.compile(r"\b(verify|check|confirm|assert|ensure|expect|visible|shown|displayed)", re.I)

VERIFY_RE = re.compile(r"\b(?:verify|check|confirm|assert|ensure|expect)\b(.*)", re.I | re.S)
LABEL_RE = re.compile(r"(?<!\w)'(.+?)'(?!\w)")
NEGATIVE_RE = re.compile(r"\b(?:not|no longer|gone|absent|hidden|disappears?|disappeared)\b|n't\b", re.I)


class InfraError(Exception):
    pass


# --- backend and device ---------------------------------------------------------------

def request(method, path, body=None, timeout=15):
    """Return (status, headers, body)."""
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE_URL + path, data=data, method=method,
                                 headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as res:
            return res.status, res.headers, res.read()
    except urllib.error.HTTPError as e:
        return e.code, e.headers, e.read()
    except TimeoutError:
        raise
    except urllib.error.URLError as e:
        if isinstance(e.reason, TimeoutError):
            raise TimeoutError from e
        raise InfraError(f"backend unreachable at {BASE_URL}: {e.reason}") from e
    except OSError as e:
        raise InfraError(f"backend connection dropped: {e}") from e


def http(method, path, body=None, timeout=15):
    status, _, body = request(method, path, body, timeout)
    return status, body


def get_manifest(run_id=None):
    """The report of a run, or of the latest one when the id is unknown."""
    status, body = http("GET", f"/runs/{run_id}" if run_id else "/report")
    return json.loads(body) if status == 200 else None


def device():
    """The serial the run uses: MTA_DEVICE, or the backend's choice (first emulator, else first online device)."""
    try:
        out = subprocess.run(["adb", "devices"], capture_output=True, text=True, timeout=30).stdout
    except FileNotFoundError as e:
        raise InfraError("adb is not on PATH") from e
    online = [line.split("\t")[0] for line in out.splitlines()[1:] if line.endswith("\tdevice")]
    if not online:
        raise InfraError("no online device or emulator in `adb devices`")
    if DEVICE and DEVICE not in online:
        raise InfraError(f"MTA_DEVICE={DEVICE} is not online")
    if DEVICE:
        return DEVICE
    return next((s for s in online if s.startswith("emulator")), online[0])


def adb(*args, timeout=60):
    p = subprocess.run(["adb", "-s", device(), *args], capture_output=True, text=True,
                       errors="replace", timeout=timeout)
    return (p.stdout + p.stderr).strip()


def is_installed(package):
    return adb("shell", "pm", "path", package).startswith("package:")


def read_screen():
    """Return (nodes, raw_xml). Raises InfraError when the hierarchy cannot be read."""
    remote = "/sdcard/e2e_dump.xml"
    adb("shell", "rm", "-f", remote)  # so a failed dump cannot return an older screen
    out = adb("shell", "uiautomator", "dump", remote)
    raw = adb("shell", "cat", remote)
    if "<hierarchy" not in raw:
        raise InfraError(f"uiautomator could not read the screen: {out or raw}")
    nodes = []
    for n in ET.fromstring(raw[raw.index("<"):]).iter("node"):
        node = {"text": n.get("text", ""), "desc": n.get("content-desc", ""), "id": n.get("resource-id", "")}
        if any(node.values()) or n.get("clickable") == "true":
            flags = [k for k in ("clickable", "scrollable", "checked", "selected", "password") if n.get(k) == "true"]
            if n.get("enabled") == "false":
                flags.append("disabled")
            nodes.append({**node, "class": n.get("class", "").split(".")[-1], "flags": flags,
                          "bounds": n.get("bounds", "")})
    return nodes, raw


def on_screen(nodes, needle):
    needle = needle.lower()
    return any(needle in n[k].lower() for n in nodes for k in ("text", "desc", "id"))


# --- scenarios --------------------------------------------------------------------------

def load(path):
    try:
        s = json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, ValueError) as e:
        raise InfraError(f"{path}: {e}") from e
    return s


def lint(s):
    """Return (errors, warnings)."""
    if not isinstance(s, dict):
        return ["scenario must be a JSON object"], []
    errors, warnings = [], []
    for key in ("goal", "packageName"):
        if not isinstance(s.get(key), str) or not s[key].strip():
            errors.append(f"'{key}' must be a non-empty string")
    steps = s.get("steps")
    if not isinstance(steps, list) or not steps or not all(isinstance(x, str) and x.strip() for x in steps):
        errors.append("'steps' must be a non-empty list of non-empty strings")
        steps = []
    for key in ("expect", "expectAbsent"):
        v = s.get(key, [])
        if not isinstance(v, list) or not all(isinstance(x, str) and x.strip() for x in v):
            errors.append(f"'{key}' must be a list of non-empty strings")
    # The backend checks what is inside these when the run starts.
    for key, kind, name in (("assertions", list, "a list"), ("setup", dict, "an object")):
        if key in s and not isinstance(s[key], kind):
            errors.append(f"'{key}' must be {name}")
    if errors:
        return errors, warnings
    if len(steps) > 10:
        warnings.append(f"{len(steps)} steps: long runs hit history compression; split the scenario")
    if not ASSERT_RE.search(steps[-1]):
        warnings.append("last step asserts nothing; end on an observable outcome")
    if not s.get("expect") and not s.get("assertions"):
        warnings.append("no 'expect' or 'assertions': the verdict rests on the LLM alone")
    if re.search(r"\b(open|launch|start) the app\b", steps[0], re.I):
        warnings.append("step 1 opens the app; the backend already launches it")
    return errors, warnings


# --- judging ------------------------------------------------------------------------------

def clean(result):
    return (result or "").strip().strip('"')


def is_observation(event):
    name, result = event.get("toolName"), clean(event.get("result"))
    if name in ("verifyElementVisible", "verifyElementNotVisible", "waitForElement", "scrollUntilVisible",
                "verifyElementState"):
        return result.startswith(("VISIBLE", "OK"))
    if name == "perceiveScreen":
        return result.startswith("OK")
    if name == "findUiElementsByText":
        return result.startswith("OK")
    return False


def labels_to_see(step):
    """Quoted labels a step asks to verify as present. Labels it expects to be gone are left out."""
    m = VERIFY_RE.search(step)
    if not m:
        return []
    clause, wanted, negative = m.group(1), [], False
    end = len(clause)
    for label in reversed(list(LABEL_RE.finditer(clause))):
        after = clause[label.end():end]
        if not re.fullmatch(r"[\s,]*(?:and|or)?\s*", after) or end == len(clause):
            negative = bool(NEGATIVE_RE.search(after))  # else: "'A' and 'B' are gone" shares one verb
        if not negative and not re.search(r"\b(?:no|not|without)\s+(?:the\s+)?$", clause[:label.start()], re.I):
            wanted.insert(0, label.group(1))
        end = label.start()
    return wanted


def judge(scenario, http_status, body, manifest, nodes, screen_problem):
    """Return (verdict, reasons, steps). Anything short of proof is not a PASS."""
    n = len(scenario["steps"])
    if http_status != 200 or not body.startswith("onAgentFinished:"):
        return INFRA, [f"HTTP {http_status}: {body[:300]}"], []

    found = {}
    for num, verdict, why in VERDICT_RE.findall(body):
        found.setdefault(int(num), []).append((verdict.upper(), why.strip()))
    steps = [{"step": i, "text": scenario["steps"][i - 1],
              "verdict": "FAIL" if any(v == "FAIL" for v, _ in found[i]) else "PASS",
              "reason": found[i][-1][1]} if i in found else
             {"step": i, "text": scenario["steps"][i - 1], "verdict": "MISSING", "reason": ""}
             for i in range(1, n + 1)]

    tools = [e for e in (manifest or {}).get("events", []) if e.get("type") == "tool"]
    if manifest and manifest.get("logsEnabled") and not tools and not found:
        return INFRA, [f"the agent stopped without using any tool: {body[:200]}"], steps
    starts = [clean(e.get("result")) for e in tools if e["toolName"] == "startTestingScenario"]
    if starts and not any(r.startswith("OK") for r in starts):
        return INFRA, [f"app did not launch: {starts[0]}"], steps

    failures = [f"step {s['step']} FAIL: {s['reason']}" for s in steps if s["verdict"] == "FAIL"]
    if nodes is not None:
        failures += [f"expected on the final screen but absent: '{t}'"
                     for t in scenario.get("expect", []) if not on_screen(nodes, t)]
        failures += [f"must be gone from the final screen but present: '{t}'"
                     for t in scenario.get("expectAbsent", []) if on_screen(nodes, t)]
    checked = (manifest or {}).get("assertions", [])
    failures += [f"assertion {a['id']} failed: {a['detail']}" for a in checked if not a["passed"]]
    if failures:
        return FAIL, failures, steps

    doubts = [f"no verdict for step {s['step']}" for s in steps if s["verdict"] == "MISSING"]
    if manifest is None or manifest.get("scenario") != scenario["goal"]:
        doubts.append("the run report is missing or belongs to another run")
    elif manifest.get("status") != "completed":
        doubts.append(f"run status is '{manifest.get('status')}'")
    elif not manifest.get("logsEnabled"):
        doubts.append("logs are disabled in /config, so there is no tool evidence")
    else:
        if not starts:
            doubts.append("the app was never launched")
        last_action = max((i for i, e in enumerate(tools) if e["toolName"] in ACTIONS), default=-1)
        if not any(is_observation(e) for e in tools[last_action + 1:]):
            doubts.append("nothing was observed after the last action")
        # The LLM may accept a lookalike, so each label must appear in what the tools really returned.
        seen = " ".join(clean(e.get("result")) for e in tools
                        if is_observation(e) and e["toolName"] != "verifyElementNotVisible"
                        and " is gone after " not in clean(e.get("result"))).lower()
        doubts += [f"step {i} asks to verify '{label}', which was never seen"
                   for i, step in enumerate(scenario["steps"], 1) for label in labels_to_see(step)
                   if label.lower() not in seen and not on_screen(nodes or [], label)]
    if len(checked) != len(scenario.get("assertions", [])):
        doubts.append("the backend did not check the assertions; it may be too old for them")
    if nodes is None and (scenario.get("expect") or scenario.get("expectAbsent")):
        doubts.append(f"'expect' could not be checked: {screen_problem}")
    return (UNPROVEN, doubts, steps) if doubts else (PASS, [], steps)


def run_once(scenario, out, timeout):
    payload = {k: scenario[k] for k in REQUEST_FIELDS if k in scenario}
    if DEVICE:
        payload["deviceSerial"] = DEVICE
    began = datetime.datetime.now()
    run_id = None  # stays unknown after a timeout, or with an older backend
    try:
        status, headers, raw = request("POST", "/run-test", payload, timeout)
        run_id = headers.get("X-Run-Id")
        body = raw.decode("utf-8", "replace").strip()
    except TimeoutError:
        http("POST", "/stop-test")
        status, body = 0, f"timed out after {timeout}s; /stop-test was sent"
    seconds = round((datetime.datetime.now() - began).total_seconds())

    nodes = screen_problem = None
    try:
        nodes, xml = read_screen()
        (out / "final-screen.xml").write_text(xml, encoding="utf-8")
    except (InfraError, ET.ParseError, subprocess.TimeoutExpired) as e:
        screen_problem = str(e)
    manifest = get_manifest(run_id)
    verdict, reasons, steps = judge(scenario, status, body, manifest, nodes, screen_problem)

    (out / "response.txt").write_text(body, encoding="utf-8")
    if manifest:
        (out / "manifest.json").write_text(json.dumps(manifest, indent=2, ensure_ascii=False), encoding="utf-8")
        files = f"/runs/{run_id}/file" if run_id else "/report/file"
        if verdict != PASS:  # the backend only keeps recent runs
            for e in manifest["events"]:
                rel = e.get("screenshotPath")
                if rel:
                    code, png = http("GET", f"{files}?path=" + urllib.parse.quote(rel))
                    if code == 200:
                        (out / Path(rel).name).write_bytes(png)
    result = {"verdict": verdict, "reasons": reasons, "seconds": seconds, "steps": steps}
    if manifest and manifest.get("scenario") == scenario["goal"]:
        result.update({k: manifest.get(k) for k in ("model", "usage", "toolCalls", "assertions")})
    (out / "result.json").write_text(json.dumps(result, indent=2, ensure_ascii=False), encoding="utf-8")
    return result


# --- commands -----------------------------------------------------------------------------

def cmd_doctor(args):
    ok = True

    def report(name, good, detail):
        nonlocal ok
        ok = ok and good
        print(f"{'ok  ' if good else 'FAIL'} {name}: {detail}")

    try:
        m = get_manifest()
        report("backend", True, BASE_URL)
        if m and m["status"] == "running":
            report("idle", False, f"a run is in progress: {m['scenario']}")
        status, body = http("GET", "/doctor")
        for check in json.loads(body)["checks"] if status == 200 else []:
            if check["name"] in ("model", "reports"):  # the rest is checked below, from here
                report(check["name"], check["ok"], check["detail"])
    except (InfraError, TimeoutError) as e:
        report("backend", False, f"{e or 'timeout'} (start it with ./gradlew run)")
    try:
        report("device", True, device())
        if args.package:
            report("app", is_installed(args.package), args.package)
        nodes, _ = read_screen()
        report("screen", True, f"{len(nodes)} useful nodes")
    except InfraError as e:
        report("device", False, e)
    return 0 if ok else 2


def cmd_screen(_):
    for n in read_screen()[0]:
        label = " ".join(f"{k}={n[k]!r}" for k in ("text", "desc", "id") if n[k]) or "(unlabelled)"
        print(f"{n['class']:<14} {label} {n['bounds']} {','.join(n['flags'])}")
    return 0


def cmd_validate(args):
    bad = False
    for f in args.files:
        errors, warnings = lint(load(f))
        bad = bad or bool(errors)
        print(f"{'INVALID' if errors else 'valid  '} {f}")
        for e in errors:
            print(f"  error: {e}")
        for w in warnings:
            print(f"  warning: {w}")
    return 2 if bad else 0


def check_ready(scenarios, force=False):
    m = get_manifest()
    if m and m["status"] == "running" and not force:
        raise InfraError("a run is already in progress (the backend handles one at a time); "
                         "use --force only if that run is dead")
    for _, s in scenarios:
        if not is_installed(s["packageName"]):
            raise InfraError(f"{s['packageName']} is not installed on {device()}")


def use_executor(executor):
    # /config replaces every field, so send them all.
    status, body = http("POST", "/config", {
        "executorInfoId": executor, "llmTemperature": 0.0, "maxAgentIterations": 80,
        "logTokensConsumption": True, "logsEnabled": True, "screenshotsEnabled": True,
        "recordingEnabled": False})
    if status != 200:
        raise InfraError(body.decode())


def cmd_run(args):
    scenarios = [(f, load(f)) for f in args.files]
    if cmd_validate(args):
        return 2
    check_ready(scenarios, args.force)
    if args.executor:
        use_executor(args.executor)

    stamp = datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
    verdicts = []
    for f, s in scenarios:
        tally = []
        for i in range(1, args.repeat + 1):
            if args.clear_data:
                adb("shell", "pm", "clear", s["packageName"])
            out = Path(args.out) / stamp / Path(f).stem / f"run-{i}"
            out.mkdir(parents=True, exist_ok=True)
            r = run_once(s, out, args.timeout)
            tally.append(r["verdict"])
            print(f"\n{r['verdict']} {f} run {i}/{args.repeat} ({r['seconds']}s) evidence: {out}")
            for reason in r["reasons"]:
                print(f"  - {reason}")
            if r["verdict"] == INFRA:
                break
        verdicts += tally
        print(f"  {tally.count(PASS)}/{len(tally)} passed")
    if INFRA in verdicts:
        return 2
    return 0 if all(v == PASS for v in verdicts) else 1


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)
    d = sub.add_parser("doctor")
    d.add_argument("--package")
    sub.add_parser("screen")
    v = sub.add_parser("validate")
    v.add_argument("files", nargs="+")
    r = sub.add_parser("run")
    r.add_argument("files", nargs="+")
    r.add_argument("--repeat", type=int, default=1)
    r.add_argument("--timeout", type=int, default=600, help="seconds per run")
    r.add_argument("--out", default="e2e/results")
    r.add_argument("--executor", help="executorInfoId to switch to; replaces the whole backend config")
    r.add_argument("--clear-data", action="store_true", help="wipe the app's data before every run")
    r.add_argument("--force", action="store_true", help="ignore a report stuck on 'running'")
    args = p.parse_args()
    try:
        return {"doctor": cmd_doctor, "screen": cmd_screen, "validate": cmd_validate, "run": cmd_run}[args.cmd](args)
    except (InfraError, TimeoutError, subprocess.TimeoutExpired) as e:
        print(f"INFRA {e or 'timeout'}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
