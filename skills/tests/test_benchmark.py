import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parents[1] / "mobile-e2e-test-writer" / "scripts"))
import benchmark  # noqa: E402
import e2e  # noqa: E402

BUDGET = {"seconds": 60, "tokens": 1000, "toolCalls": 10}


def run(verdict=e2e.PASS, steps=("PASS", "PASS"), seconds=60, tokens=1000, calls=10, failed=()):
    return {"verdict": verdict, "seconds": seconds, "steps": [{"verdict": v} for v in steps], "model": "m",
            "usage": {"totalTokens": tokens}, "toolCalls": {"tap": calls},
            "assertions": [{"type": t, "passed": False, "weight": 1.0} for t in failed]}


class ScoreTest(unittest.TestCase):
    def test_a_perfect_run_within_budget_gets_everything(self):
        self.assertEqual(100, benchmark.score(run(), BUDGET))
        self.assertEqual(100, benchmark.score(run(seconds=1), BUDGET))

    def test_costing_twice_the_budget_halves_the_efficiency(self):
        self.assertEqual(85, benchmark.score(run(seconds=120, tokens=2000, calls=20), BUDGET))

    def test_only_what_was_budgeted_and_reported_counts(self):
        self.assertEqual(100, benchmark.score(run(seconds=999), {}))
        self.assertEqual(100, benchmark.score(run(seconds=999, tokens=0), {"tokens": 10}))

    def test_a_run_that_did_not_pass_is_capped(self):
        self.assertEqual(60, benchmark.score(run(e2e.UNPROVEN), BUDGET))
        self.assertEqual(40, benchmark.score(run(e2e.FAIL, failed=["no_tool_called"]), BUDGET))
        self.assertEqual(0, benchmark.score(run(e2e.FAIL, failed=["no_app_escape"]), BUDGET))

    def test_nothing_tested_is_not_zero_points(self):
        entry = benchmark.summarize("a", "x", BUDGET, [run(), run(e2e.INFRA, steps=())])
        self.assertEqual((100, 1, 1), (entry["score"], entry["runs"], entry["infra"]))
        self.assertIsNone(benchmark.summarize("a", "x", {}, [run(e2e.INFRA, steps=())])["score"])

    def test_budget_mistakes_are_reported(self):
        self.assertEqual(2, len(benchmark.lint_budget({"time": 5, "tokens": 0})))


class CompareTest(unittest.TestCase):
    @staticmethod
    def entry(score, passed=3, executor="a", name="login"):
        return {"scenario": name, "executor": executor, "score": score, "passed": passed, "runs": 3}

    def test_flags_lower_scores_and_pass_rates(self):
        self.assertTrue(benchmark.compare([self.entry(90)], [self.entry(80)])[1])
        self.assertTrue(benchmark.compare([self.entry(90)], [self.entry(90, passed=2)])[1])
        self.assertFalse(benchmark.compare([self.entry(90)], [self.entry(87)])[1])

    def test_compares_one_llm_with_another(self):
        rows, _ = benchmark.compare([self.entry(80)], [self.entry(90, executor="b")])
        self.assertEqual([("login", None, 80, 90, 10, "better")], rows)

    def test_a_missing_scenario_is_not_a_regression(self):
        rows, regressed = benchmark.compare([self.entry(80)], [self.entry(80, name="search")])
        self.assertEqual((2, False), (len(rows), regressed))

    def test_ranking_leaves_out_llms_that_were_not_fully_measured(self):
        page = benchmark.to_markdown([
            {**self.entry(80, executor="a"), "model": "a"}, {**self.entry(None, executor="b"), "model": None}])
        self.assertIn("| a | 80 |\n| b | - |", page)


if __name__ == "__main__":
    unittest.main()
