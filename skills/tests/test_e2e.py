"""Run with: python3 -m unittest discover skills/tests"""
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).parents[1] / "mobile-e2e-test-writer" / "scripts"))
import e2e  # noqa: E402

SCENARIO = {"goal": "Search works", "packageName": "com.app", "steps": ["Verify 'Results' is visible"],
            "expect": ["Results"]}
NODES = [{"text": "Results", "desc": "", "id": ""}]
BODY = "onAgentFinished: Step 1: PASS — seen"


def tool(name, result):
    return {"type": "tool", "toolName": name, "result": result}


def manifest(**changes):
    return {"scenario": "Search works", "status": "completed", "logsEnabled": True, "events": [
        tool("startTestingScenario", "OK"), tool("verifyElementVisible", "VISIBLE: Results")], **changes}


def judge(scenario=SCENARIO, body=BODY, report=None, nodes=NODES):
    return e2e.judge(scenario, 200, body, report or manifest(), nodes, None)[:2]


class JudgeTest(unittest.TestCase):
    def test_passes_with_evidence(self):
        self.assertEqual((e2e.PASS, []), judge())

    def test_a_failed_assertion_fails_the_run(self):
        checked = [{"id": "stayed", "passed": False, "detail": "left the app"}]
        verdict, reasons = judge({**SCENARIO, "assertions": [{}]}, report=manifest(assertions=checked))
        self.assertEqual((e2e.FAIL, ["assertion stayed failed: left the app"]), (verdict, reasons))

    def test_assertions_nobody_checked_prove_nothing(self):
        self.assertEqual(e2e.UNPROVEN, judge({**SCENARIO, "assertions": [{}]})[0])

    def test_a_crashed_agent_is_no_test_result(self):
        self.assertEqual(e2e.INFRA, judge(body="Agent failed: timed out after 5 s")[0])


class RunOnceTest(unittest.TestCase):
    def paths(self, headers):
        """The paths read after a run whose report has a screenshot and does not pass."""
        asked = []
        report = manifest(status="failed", events=[{"type": "screenshot", "screenshotPath": "screenshots/1.png"}])

        def request(method, path, body=None, timeout=15):
            asked.append(path)
            if path == "/run-test":
                return 200, headers, BODY.encode()
            return 200, {}, b"png" if "/file?" in path else json.dumps(report).encode()

        with tempfile.TemporaryDirectory() as out, mock.patch.object(e2e, "request", request), \
                mock.patch.object(e2e, "read_screen", return_value=(NODES, "<hierarchy/>")):
            e2e.run_once(SCENARIO, Path(out), 5)
        return asked[1:]

    def test_reads_the_report_of_its_own_run(self):
        self.assertEqual(["/runs/20260101-100000-000", "/runs/20260101-100000-000/file?path=screenshots/1.png"],
                         self.paths({"X-Run-Id": "20260101-100000-000"}))

    def test_reads_the_latest_report_when_the_backend_sends_no_id(self):
        self.assertEqual(["/report", "/report/file?path=screenshots/1.png"], self.paths({}))


class DeviceTest(unittest.TestCase):
    def pick(self, wanted):
        listed = mock.Mock(stdout="List of devices attached\nphone\tdevice\nemulator-5554\tdevice\nold\toffline\n")
        with mock.patch.object(e2e, "DEVICE", wanted), mock.patch.object(e2e.subprocess, "run", return_value=listed):
            return e2e.device()

    def test_prefers_an_emulator_unless_told_otherwise(self):
        self.assertEqual("emulator-5554", self.pick(None))
        self.assertEqual("phone", self.pick("phone"))

    def test_refuses_a_device_that_is_not_online(self):
        with self.assertRaises(e2e.InfraError):
            self.pick("old")


class LintTest(unittest.TestCase):
    def test_assertions_replace_expect(self):
        s = {k: v for k, v in SCENARIO.items() if k != "expect"}
        self.assertEqual(1, len(e2e.lint(s)[1]))
        self.assertEqual(([], []), e2e.lint({**s, "assertions": [{"type": "no_app_escape"}]}))
        self.assertEqual(["'setup' must be an object"], e2e.lint({**SCENARIO, "setup": []})[0])


if __name__ == "__main__":
    unittest.main()
