"""Run with: python3 -m unittest discover mcp/tests"""
import json
import subprocess
import sys
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).parents[1]))
import server  # noqa: E402

TEST = {"goal": "Search works", "packageName": "com.app", "steps": ["Verify 'Results' is visible"]}


class Backend(BaseHTTPRequestHandler):
    """Answers like the real backend. A run lasts until `done` is set."""
    done = threading.Event()
    seen = []
    refuse = None

    def do_GET(self):
        self.seen.append((self.path, None))
        found = self.path == "/runs/r1/markdown"
        self.send(200 if found or self.path.startswith("/runs?") else 404, "# Search works: PASSED" if found else "[]")

    def do_POST(self):
        self.seen.append((self.path, json.loads(self.rfile.read(int(self.headers.get("Content-Length") or 0)) or "null")))
        if self.path == "/stop-test":
            self.done.set()
            return self.send(200, "Test stopped")
        if self.refuse:
            return self.send(409, self.refuse)
        self.done.wait(5)
        self.send(200, "onAgentFinished", {"X-Run-Id": "r1"})

    def send(self, status, body, headers=None):
        self.send_response(status)
        for name, value in {"Content-Length": len(body), **(headers or {})}.items():
            self.send_header(name, str(value))
        self.end_headers()
        self.wfile.write(body.encode())

    def log_message(self, *args):
        pass


def call(name, **arguments):
    result = server.answer({"id": 1, "method": "tools/call", "params": {"name": name, "arguments": arguments}})["result"]
    return result["isError"], result["content"][0]["text"]


class ToolsTest(unittest.TestCase):
    def setUp(self):
        Backend.done, Backend.seen, Backend.refuse = threading.Event(), [], None
        http = ThreadingHTTPServer(("127.0.0.1", 0), Backend)
        threading.Thread(target=http.serve_forever, daemon=True).start()
        self.addCleanup(http.server_close)
        self.addCleanup(http.shutdown)
        self.addCleanup(Backend.done.set)
        for name, value in (("BASE_URL", f"http://127.0.0.1:{http.server_port}"), ("WAIT_SECONDS", 0.2),
                            ("DEVICE", None), ("run", None)):
            patch = mock.patch.object(server, name, value)
            patch.start()
            self.addCleanup(patch.stop)

    def test_returns_the_report_of_the_run_it_started(self):
        Backend.done.set()
        self.assertEqual((False, "Run r1\n\n# Search works: PASSED"), call("run_test", **TEST))
        self.assertEqual(("/run-test", TEST), Backend.seen[0])

    def test_a_long_run_goes_on_and_is_picked_up_later(self):
        failed, text = call("run_test", **TEST)
        self.assertFalse(failed)
        self.assertIn("wait_for_run", text)
        self.assertEqual((True, "A run is already in progress. Call wait_for_run or stop_run."), call("run_test", **TEST))
        self.assertEqual((False, "Test stopped"), call("stop_run"))
        self.assertIn("PASSED", call("wait_for_run")[1])

    def test_a_refused_run_is_an_error(self):
        Backend.refuse = "A test is already running"
        self.assertEqual((True, "The run did not finish (409): A test is already running"), call("run_test", **TEST))

    def test_wrong_arguments_never_reach_the_backend(self):
        self.assertIn("asserts", call("run_test", **TEST, asserts=[])[1])
        self.assertIn("steps", call("run_test", goal="g", packageName="p")[1])
        self.assertTrue(call("wait_for_run")[0])
        self.assertEqual([], Backend.seen)

    def test_uses_the_device_of_the_environment_and_escapes_the_run_id(self):
        Backend.done.set()
        with mock.patch.object(server, "DEVICE", "emulator-5554"):
            call("replay_run", runId="r1", values=["x"])
        self.assertEqual(("/runs/r1/replay", {"values": ["x"], "deviceSerial": "emulator-5554"}), Backend.seen[0])
        self.assertTrue(call("get_report", runId="r1/../../config?a=")[0])
        self.assertEqual("/runs/r1%2F..%2F..%2Fconfig%3Fa%3D/markdown", Backend.seen[-1][0])

    def test_tells_how_to_start_a_missing_backend(self):
        with mock.patch.object(server, "BASE_URL", "http://127.0.0.1:1"):
            failed, text = call("list_runs")
        self.assertTrue(failed)
        self.assertIn("./gradlew run", text)


class ProtocolTest(unittest.TestCase):
    def ask(self, method, version=None, **params):
        if version:
            params["_meta"] = {server.META + "protocolVersion": version}
        return server.answer({"id": 7, "method": method, "params": params})

    def test_answers_clients_that_open_with_initialize(self):
        self.assertEqual("2025-06-18", self.ask("initialize", protocolVersion="2025-06-18")["result"]["protocolVersion"])
        self.assertEqual("2025-11-25", self.ask("initialize", protocolVersion="1.0")["result"]["protocolVersion"])
        self.assertIsNone(server.answer({"method": "notifications/initialized"}))
        self.assertNotIn("resultType", self.ask("tools/list")["result"])

    def test_answers_clients_that_send_the_version_each_time(self):
        self.assertIn(server.MODERN, self.ask("server/discover", server.MODERN)["result"]["supportedVersions"])
        self.assertEqual("complete", self.ask("tools/list", server.MODERN)["result"]["resultType"])
        self.assertEqual(-32022, self.ask("tools/list", "1900-01-01")["error"]["code"])

    def test_reports_unknown_methods_and_tools(self):
        self.assertEqual(-32601, self.ask("resources/list")["error"]["code"])
        self.assertEqual(-32602, self.ask("tools/call", name="nope")["error"]["code"])
        self.assertEqual(-32600, server.answer([])["error"]["code"])

    def test_writes_one_message_per_line(self):
        process = subprocess.Popen([sys.executable, server.__file__], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
        self.addCleanup(process.stdout.close)
        process.stdin.write('not json\n{"jsonrpc":"2.0","id":"a","method":"ping"}\n')
        process.stdin.flush()
        self.assertEqual({None, "a"}, {json.loads(process.stdout.readline())["id"] for _ in range(2)})
        process.stdin.close()
        self.assertEqual(0, process.wait(5))


if __name__ == "__main__":
    unittest.main()
