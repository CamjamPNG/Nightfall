# SPDX-License-Identifier: MIT
"""A publish cancelled by its own `timeout-minutes` is retried; one a person stopped is not.

The defect these hold: `retry-failed-publish.yml` fired on `conclusion == 'failure'` only, because a
`cancelled` run may be somebody pressing Cancel. Run 46788465482 attempt 1 — the release that became
v2.14 — proves the blind spot: `core` ran 50m16s against a 50-minute cap, `publish` was skipped, and the
run concluded `cancelled`, so nothing retried. The job timings below are that run's, from the jobs API.
"""
import importlib.util
import json
import pathlib
import re
import unittest

TOOLS = pathlib.Path(__file__).resolve().parents[1]
ROOT = TOOLS.parent
WORKFLOW = ROOT / ".github/workflows/release.yml"
WATCHDOG = ROOT / ".github/workflows/retry-failed-publish.yml"


def load(name):
    spec = importlib.util.spec_from_file_location(name, TOOLS / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


watchdog = load("publish_watchdog")

# Shaped like the publish workflow: same job keys, same placement of `timeout-minutes`.
PIPELINE = """
name: Publish Android release
on:
  push:
    branches: [main]
jobs:
  prepare:
    runs-on: ubuntu-latest
    timeout-minutes: 10
  core:
    runs-on: ubuntu-latest
    timeout-minutes: 50
  apk:
    runs-on: ubuntu-latest
    timeout-minutes: 25
  publish:
    needs: core
    runs-on: ubuntu-latest
    timeout-minutes: 20
"""

SHARDED = """
name: Publish Android release
jobs:
  prepare:
    timeout-minutes: 10
  core-tests:
    timeout-minutes: 25
  core-night:
    timeout-minutes: 31
    strategy:
      matrix:
        shard: [1, 2, 3]
  core:
    timeout-minutes: 5
  publish:
    timeout-minutes: 20
"""

UNREADABLE = """
name: Publish Android release
jobs:
  prepare:
    timeout-minutes: 10
  core:
    timeout-minutes: ${{ inputs.core-cap }}
  publish:
    timeout-minutes: 20
"""

# Run 46788465482 attempt 1, unedited: the job destroyed by its cap and the jobs around it.
LOST_V214 = {"total_count": 4, "jobs": [
    {"name": "prepare", "conclusion": "success",
     "started_at": "2026-12-02T01:35:44Z", "completed_at": "2026-12-02T01:36:22Z"},
    {"name": "apk", "conclusion": "success",
     "started_at": "2026-12-02T01:36:25Z", "completed_at": "2026-12-02T01:54:30Z"},
    {"name": "core", "conclusion": "cancelled",
     "started_at": "2026-12-02T01:36:25Z", "completed_at": "2026-12-02T02:26:41Z"},
    {"name": "publish", "conclusion": "skipped",
     "started_at": "2026-12-02T02:26:41Z", "completed_at": "2026-12-02T02:26:41Z"},
]}


def jobs(*entries):
    return {"total_count": len(entries), "jobs": [
        {"name": name, "conclusion": conclusion, "started_at": start, "completed_at": end}
        for name, conclusion, start, end in entries]}


# Somebody pressed Cancel four minutes in: every job stopped far inside its own cap.
STOPPED_BY_A_PERSON = jobs(
    ("prepare", "success", "2026-12-02T01:35:44Z", "2026-12-02T01:36:22Z"),
    ("apk", "cancelled", "2026-12-02T01:36:25Z", "2026-12-02T01:45:25Z"),
    ("core", "cancelled", "2026-12-02T01:36:25Z", "2026-12-02T01:40:37Z"),
    ("publish", "skipped", "2026-12-02T01:40:37Z", "2026-12-02T01:40:37Z"),
)


def decide(document, text=PIPELINE, conclusion="cancelled", attempt=1):
    return watchdog.decide(conclusion, attempt, watchdog.read_jobs(json.dumps(document)),
                           watchdog.caps(text), "https://example.invalid/run")


class CapKillTest(unittest.TestCase):
    def test_a_job_killed_at_its_cap_retries_once(self):
        result = decide(LOST_V214)
        self.assertEqual(result["action"], "retry")
        self.assertIn("`core`", result["reason"])
        self.assertIn("50m16s", result["reason"])
        self.assertIn("50m00s", result["reason"])
        self.assertIn("16s over it", result["reason"])
        self.assertIn("| `core` | cancelled | 50m16s | 50m00s cap | 16s over it |", result["summary"])
        self.assertIn("**Decision:** `core` ran 50m16s against its 50m00s cap", result["summary"])

    def test_the_second_attempt_records_a_decline_and_calls_nothing(self):
        result = decide(LOST_V214, attempt=2)
        self.assertEqual(result["action"], "decline")
        self.assertIn("Attempt 2", result["reason"])
        self.assertIn("retries a publish once", result["reason"])
        self.assertIn("## Not retrying again", result["summary"])

    def test_the_tolerance_is_the_documented_minute(self):
        self.assertEqual(watchdog.TOLERANCE_SECONDS, 60)

    def test_a_cap_met_exactly_counts_and_a_minute_past_it_still_counts(self):
        for reached in (50 * 60, 50 * 60 + 60, 50 * 60 - 60):
            document = jobs(("core", "cancelled", "2026-12-02T01:36:25Z",
                             _plus("2026-12-02T01:36:25Z", reached)))
            self.assertEqual(decide(document)["action"], "retry", f"{reached}s against a 50m cap")

    def test_a_minute_and_a_second_past_the_cap_is_not_a_clock(self):
        document = jobs(("core", "cancelled", "2026-12-02T01:36:25Z",
                         _plus("2026-12-02T01:36:25Z", 50 * 60 + 61)))
        result = decide(document)
        self.assertEqual(result["action"], "decline")
        self.assertIn("1m01s over it", result["summary"])


class PersonTest(unittest.TestCase):
    def test_a_cancellation_well_inside_every_cap_waits_for_a_person(self):
        result = decide(STOPPED_BY_A_PERSON)
        self.assertEqual(result["action"], "decline")
        self.assertIn("`core` after 4m12s in a 50m00s cap", result["reason"])
        self.assertIn("person or a concurrency rule", result["reason"])
        self.assertIn("| `core` | cancelled | 4m12s | 50m00s cap | 45m48s short of it |",
                      result["summary"])

    def test_the_closest_job_is_named_in_the_decline(self):
        result = decide(STOPPED_BY_A_PERSON)
        # `core` is 45m48s inside its cap and `apk` is 16m00s inside its own, so `apk` is closest.
        self.assertIn("the closest was `apk`, 16m00s short of it", result["summary"])

    def test_a_job_whose_cap_cannot_be_read_is_not_evidence(self):
        result = decide(LOST_V214, text=UNREADABLE)
        self.assertEqual(result["action"], "decline")
        self.assertIn("no clock to see", result["reason"])

    def test_a_job_that_never_started_is_not_evidence(self):
        document = jobs(("core", "cancelled", None, None),
                        ("publish", "skipped", None, None))
        result = decide(document)
        self.assertEqual(result["action"], "decline")
        self.assertIn("| `core` | cancelled | no timestamps | 50m00s cap | — |", result["summary"])


class ShapeTest(unittest.TestCase):
    def test_a_matrix_shard_is_matched_to_its_declared_job(self):
        document = jobs(("prepare", "success", "2026-12-02T01:35:44Z", "2026-12-02T01:36:22Z"),
                        ("core-night (2)", "cancelled", "2026-12-02T01:36:25Z", "2026-12-02T02:07:27Z"),
                        ("publish", "skipped", None, None))
        result = decide(document, text=SHARDED)
        self.assertEqual(result["action"], "retry")
        self.assertIn("`core-night (2)` ran 31m02s against its 31m00s", result["reason"])

    def test_the_cap_is_read_from_the_workflow_not_remembered(self):
        """The same timings against a shorter declared cap are no longer a clock."""
        shorter = PIPELINE.replace("timeout-minutes: 50", "timeout-minutes: 40")
        result = decide(LOST_V214, text=shorter)
        self.assertEqual(result["action"], "decline")
        self.assertIn("10m16s over it", result["summary"])

    def test_a_failure_run_is_still_retried(self):
        document = jobs(("prepare", "success", "2026-12-02T01:35:44Z", "2026-12-02T01:36:22Z"),
                        ("core", "failure", "2026-12-02T01:36:25Z", "2026-12-02T01:50:00Z"),
                        ("publish", "skipped", None, None))
        result = decide(document, conclusion="failure")
        self.assertEqual(result["action"], "retry")
        self.assertIn("`core` (failure)", result["reason"])

    def test_paginated_jobs_are_all_read(self):
        pages = [{"jobs": LOST_V214["jobs"][:2]}, {"jobs": LOST_V214["jobs"][2:]}]
        self.assertEqual(decide(pages)["action"], "retry")

    def test_a_successful_run_is_not_retried(self):
        self.assertEqual(decide(LOST_V214, conclusion="success")["action"], "decline")


class GuardTest(unittest.TestCase):
    def test_the_workflow_asks_this_script_and_retries_only_the_failed_jobs(self):
        text = WATCHDOG.read_text()
        self.assertIn("conclusion == 'cancelled'", text)
        self.assertIn("tools/publish_watchdog.py", text)
        self.assertIn("rerun-failed-jobs", text)
        self.assertIn('--summary "$GITHUB_STEP_SUMMARY"', text)
        self.assertIn("actions: write", text)
        # The caps come from the run's own commit, not from the branch the watchdog runs on.
        self.assertIn("head_sha", text)
        self.assertIn("contents/.github/workflows/release.yml?ref=$HEAD_SHA", text)

    def test_the_publish_workflow_declares_a_cap_the_parser_can_read(self):
        text = WORKFLOW.read_text()
        table = watchdog.caps(text)
        self.assertGreaterEqual(len(table), 6)
        declared = [key for key, record in table.items() if record["declared"]]
        self.assertEqual(sorted(declared), sorted(table))
        for key, record in table.items():
            self.assertIsInstance(record["timeout"], int, f"{key} has no numeric cap")
            self.assertGreater(record["timeout"], 0)
        self.assertEqual(len(re.findall(r"(?m)^ {4}timeout-minutes:", text)), len(declared))


def _plus(stamp, seconds):
    import datetime
    base = datetime.datetime.fromisoformat(stamp.replace("Z", "+00:00"))
    return (base + datetime.timedelta(seconds=seconds)).strftime("%Y-%m-%dT%H:%M:%SZ")


if __name__ == "__main__":
    unittest.main()
