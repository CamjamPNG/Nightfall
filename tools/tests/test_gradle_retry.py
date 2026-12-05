# SPDX-License-Identifier: MIT
"""`tools/ci/gradle_with_retry.sh` retries a lost dependency fetch and nothing else.

The defect these hold: a Maven Central 429 burst that outlasts the 315 s fetch budget turned
`core-night (3)` red in run 46155973538 with no test result written at all, and the same command
passed on the next attempt — so the run waited for a person to press re-run. The opposite mistake is
worse: a retry that fires on a genuinely failing test turns a flaky red green.

Each case drives the wrapper with a fake `./gradlew` that reproduces one failure shape, so the
decision is checked from the log and the result files the script actually reads. No network, no
Gradle, no JDK.
"""
import json
import os
import pathlib
import subprocess
import tempfile
import unittest

TOOLS = pathlib.Path(__file__).resolve().parents[1]
SCRIPT = TOOLS / "ci" / "gradle_with_retry.sh"

WORKING = "core/build/test-results/test/TEST-dev.nightfall.core.NightRunTest.xml"
BROKEN = "core/build/test-results/test/TEST-dev.nightfall.core.BrokenTest.xml"

RESOLUTION_429 = (
    "> Task :core:compileKotlin\n"
    "> Task :core:testClasses UP-TO-DATE\n"
    "> Task :core:compileTestKotlin FAILED\n"
    "\n"
    "FAILURE: Build failed with an exception.\n"
    "\n"
    "* What went wrong:\n"
    "Execution failed for task ':core:compileTestKotlin'.\n"
    "> Could not resolve all files for configuration ':core:testCompileClasspath'.\n"
    "   > Could not resolve io.github.jaredmdobson:concentus:1.0.2.\n"
    "     > Could not get resource 'https://repo.maven.apache.org/maven2/io/github/jaredmdobson/"
    "concentus/1.0.2/concentus-1.0.2.pom'.\n"
    "        > Could not GET 'https://repo.maven.apache.org/maven2/io/github/jaredmdobson/concentus/"
    "1.0.2/concentus-1.0.2.pom'. Received status code 429 from server: Too Many Requests\n"
    "\n"
    "BUILD FAILED in 15m 51s\n"
)

PASSING_SUITE = (
    '<testsuite name="dev.nightfall.core.NightRunTest" tests="4" skipped="0" failures="0" '
    'errors="0"></testsuite>\n'
)
FAILING_SUITE = (
    '<testsuite name="dev.nightfall.core.BrokenTest" tests="2" skipped="0" failures="1" '
    'errors="0"></testsuite>\n'
)

# What the fake `./gradlew` prints and leaves behind, per shape. `results` is written after the log,
# the way a test task writes its XML at the end.
SHAPES = {
    "passes": {"exit": 0, "log": "BUILD SUCCESSFUL in 7m 36s\n", "results": {WORKING: PASSING_SUITE}},
    "fetch-429": {"exit": 1, "log": RESOLUTION_429, "results": {}},
    "fetch-503": {
        "exit": 1,
        "log": RESOLUTION_429.replace(
            "Received status code 429 from server: Too Many Requests",
            "Received status code 503 from server: Service Unavailable",
        ),
        "results": {},
    },
    "fetch-reset": {
        "exit": 1,
        "log": RESOLUTION_429.replace(
            "Received status code 429 from server: Too Many Requests",
            "java.net.SocketException: Connection reset",
        ),
        "results": {},
    },
    "fetch-429-with-clean-result": {"exit": 1, "log": RESOLUTION_429, "results": {WORKING: PASSING_SUITE}},
    "fetch-429-with-failing-result": {"exit": 1, "log": RESOLUTION_429, "results": {BROKEN: FAILING_SUITE}},
    "test-failure": {
        "exit": 1,
        "log": (
            "> Task :core:test FAILED\n"
            "\n"
            "FAILURE: Build failed with an exception.\n"
            "\n"
            "* What went wrong:\n"
            "Execution failed for task ':core:test'.\n"
            "> There were failing tests. See the report at: file:///core/build/reports/tests/test/"
            "index.html\n"
            "\n"
            "BUILD FAILED in 8m 2s\n"
        ),
        "results": {BROKEN: FAILING_SUITE},
    },
    "not-found": {
        "exit": 1,
        "log": (
            "> Task :app:compileGithubDebugUnitTestKotlin FAILED\n"
            "\n"
            "* What went wrong:\n"
            "Execution failed for task ':app:compileGithubDebugUnitTestKotlin'.\n"
            "> Could not resolve all files for configuration ':app:githubDebugUnitTestCompileClasspath'.\n"
            "   > Could not resolve com.example:missing:2.0.\n"
            "     > Could not GET 'https://repo.maven.apache.org/maven2/com/example/missing/2.0/"
            "missing-2.0.pom'. Received status code 404 from server: Not Found\n"
            "\n"
            "BUILD FAILED in 1m 4s\n"
        ),
        "results": {},
    },
    "verification": {
        "exit": 1,
        "log": (
            "> Task :app:compileGithubDebugUnitTestKotlin FAILED\n"
            "\n"
            "* What went wrong:\n"
            "Execution failed for task ':app:compileGithubDebugUnitTestKotlin'.\n"
            "> Could not resolve all files for configuration ':app:githubDebugUnitTestCompileClasspath'.\n"
            "   > Dependency verification failed for configuration '"
            ":app:githubDebugUnitTestCompileClasspath'\n"
            "     2 artifacts failed verification.\n"
            "     These files failed checksum verification:\n"
            "       - guava-33.0.0.jar (expected sha256 but was a different one)\n"
            "   > Received status code 503 from server: Service Unavailable\n"
            "\n"
            "BUILD FAILED in 2m 11s\n"
        ),
        "results": {},
    },
    "compile-error": {
        "exit": 1,
        "log": (
            "> Task :app:compileGithubDebugUnitTestKotlin FAILED\n"
            "\n"
            "* What went wrong:\n"
            "Execution failed for task ':app:compileGithubDebugUnitTestKotlin'.\n"
            "> Compilation error. See log for more details\n"
            "e: file:///app/src/test/kotlin/dev/nightfall/FooTest.kt:3:5 Unresolved reference: bar\n"
            "\n"
            "BUILD FAILED in 1m 12s\n"
        ),
        "results": {},
    },
    # The shape `api36` was cancelled by on #81: the daemon forks, writes two lines, and then nothing
    # at all for as long as anyone is willing to wait. It still sleeps when replayed, so a wrapper
    # with no watchdog would sit here rather than pass, which is what its cap saw.
    "stall-before-task": {
        "exit": 137,
        "log": (
            "To honour the JVM settings for this build a single-use Daemon process will be forked.\n"
            "Daemon will be stopped at the end of the build \n"
        ),
        "sleep": 60,
        "results": {},
    },
    # Silence that is not a stall: a task line, then the task itself runs without writing a byte.
    "silent-test-task": {
        "exit": 0,
        "log": "> Task :app:testGithubDebugUnitTest\n",
        "sleep": 4,
        "postlog": "BUILD SUCCESSFUL in 9m 29s\n",
        "results": {WORKING: PASSING_SUITE},
    },
    # A fetch that is slow before the first task line and then fails on a missing artifact: the
    # watchdog must leave it alone, and the existing 404 rule must refuse the retry.
    "slow-fetch-then-404": {
        "exit": 1,
        "log": "To honour the JVM settings for this build a single-use Daemon process will be forked.\n",
        "sleep": 2,
        "postlog": (
            "> Task :app:compileGithubDebugUnitTestKotlin FAILED\n"
            "\n"
            "* What went wrong:\n"
            "Execution failed for task ':app:compileGithubDebugUnitTestKotlin'.\n"
            "> Could not resolve all files for configuration ':app:githubDebugUnitTestCompileClasspath'.\n"
            "   > Could not resolve com.example:missing:2.0.\n"
            "     > Could not GET 'https://repo.maven.apache.org/maven2/com/example/missing/2.0/"
            "missing-2.0.pom'. Received status code 404 from server: Not Found\n"
            "\n"
            "BUILD FAILED in 2m 4s\n"
        ),
        "results": {},
    },
}

FAKE_GRADLEW = '''#!/usr/bin/env python3
"""A stand-in for ./gradlew: replays one shape per invocation, from FAKE_SHAPES."""
import json
import os
import pathlib
import sys
import time

SHAPES = json.loads(os.environ["FAKE_SHAPE_TABLE"])

state = pathlib.Path(os.environ["FAKE_STATE"])
index = int(state.read_text()) if state.exists() else 0
state.write_text(str(index + 1))
shapes = json.loads(os.environ["FAKE_SHAPES"])
shape = shapes[min(index, len(shapes) - 1)]
with open(os.environ["FAKE_CALLS"], "a") as calls:
    calls.write(shape + "\\n")
spec = SHAPES[shape]
sys.stdout.write("[fake gradlew] invocation %d: %s\\n" % (index + 1, shape))
sys.stdout.write(spec["log"])
sys.stdout.flush()
if spec.get("sleep"):
    time.sleep(spec["sleep"])
sys.stdout.write(spec.get("postlog", ""))
sys.stdout.flush()
for name, body in spec["results"].items():
    target = pathlib.Path(name)
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(body)
sys.exit(spec["exit"])
'''


class GradleRetryTest(unittest.TestCase):
    def run_wrapper(self, shapes, summary=True, first_task_timeout=None):
        """Runs the wrapper on a fake `./gradlew` that replays `shapes`, one per invocation."""
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        root = pathlib.Path(temporary.name)
        checkout = root / "checkout"
        checkout.mkdir()
        gradlew = checkout / "gradlew"
        gradlew.write_text(FAKE_GRADLEW)
        gradlew.chmod(0o755)
        environment = {
            key: value
            for key, value in os.environ.items()
            if not key.startswith(("GITHUB_", "FAKE_"))
        }
        environment.update(
            FAKE_SHAPES=json.dumps(shapes),
            FAKE_SHAPE_TABLE=json.dumps(SHAPES),
            FAKE_STATE=str(root / "invocations"),
            FAKE_CALLS=str(root / "calls"),
        )
        if summary:
            environment["GITHUB_STEP_SUMMARY"] = str(root / "summary.md")
        if first_task_timeout is not None:
            environment["GRADLE_FIRST_TASK_TIMEOUT"] = str(first_task_timeout)
        run = subprocess.run(
            ["bash", str(SCRIPT), "./gradlew", "--no-daemon", ":core:test"],
            cwd=checkout,
            env=environment,
            capture_output=True,
            text=True,
            timeout=60,
        )
        calls = root / "calls"
        report = root / "summary.md"
        return (
            run,
            calls.read_text().split() if calls.exists() else [],
            report.read_text() if report.exists() else "",
        )

    def test_transient_fetch_with_no_results_is_retried_once_and_passes(self):
        run, calls, report = self.run_wrapper(["fetch-429", "passes"])
        self.assertEqual(calls, ["fetch-429", "passes"], "one retry, and the second attempt is the last")
        self.assertEqual(run.returncode, 0, "the job's status is the second attempt's")
        self.assertIn("::warning title=Gradle retried::", run.stdout)
        self.assertIn("**Decision:** retried once", report)
        self.assertIn("no TEST-*.xml was written by attempt 1", report)
        self.assertIn("Execution failed for task ':core:compileTestKotlin'", report)
        self.assertIn("Received status code 429 from server: Too Many Requests", report)
        self.assertIn("green because of the retry", report)

    def test_server_error_and_connection_reset_are_transient_too(self):
        for shape in ("fetch-503", "fetch-reset"):
            with self.subTest(shape=shape):
                run, calls, report = self.run_wrapper([shape, "passes"])
                self.assertEqual(calls, [shape, "passes"])
                self.assertEqual(run.returncode, 0)
                self.assertIn("**Decision:** retried once", report)

    def test_a_clean_test_result_does_not_block_the_retry(self):
        run, calls, report = self.run_wrapper(["fetch-429-with-clean-result", "passes"])
        self.assertEqual(calls, ["fetch-429-with-clean-result", "passes"])
        self.assertEqual(run.returncode, 0)
        self.assertIn('every one with failures="0" errors="0"', report)

    def test_a_failing_test_is_never_retried(self):
        run, calls, report = self.run_wrapper(["test-failure", "passes"])
        self.assertEqual(calls, ["test-failure"], "a failed test is a defect to read, not weather")
        self.assertEqual(run.returncode, 1)
        self.assertNotIn("::warning", run.stdout)
        self.assertIn("not retried — attempt 1 wrote a test result with failures or errors", report)

    def test_a_failing_test_result_outranks_a_transient_log(self):
        run, calls, report = self.run_wrapper(["fetch-429-with-failing-result", "passes"])
        self.assertEqual(calls, ["fetch-429-with-failing-result"])
        self.assertEqual(run.returncode, 1)
        self.assertIn("ran tests and failed", report)

    def test_a_404_is_never_retried(self):
        run, calls, report = self.run_wrapper(["not-found", "passes"])
        self.assertEqual(calls, ["not-found"])
        self.assertEqual(run.returncode, 1)
        self.assertIn("status code 404", report)
        self.assertIn("**Decision:** not retried", report)

    def test_dependency_verification_failure_is_never_retried_even_beside_a_5xx(self):
        run, calls, report = self.run_wrapper(["verification", "passes"])
        self.assertEqual(calls, ["verification"], "a 503 elsewhere in the log does not excuse a verification failure")
        self.assertEqual(run.returncode, 1)
        self.assertIn("Dependency verification failed", report)

    def test_a_compilation_error_is_not_a_lost_download(self):
        run, calls, report = self.run_wrapper(["compile-error", "passes"])
        self.assertEqual(calls, ["compile-error"])
        self.assertEqual(run.returncode, 1)
        self.assertIn("Compilation error", run.stdout)
        self.assertIn("**Decision:** not retried", report)

    def test_a_first_attempt_that_passes_is_never_repeated(self):
        run, calls, report = self.run_wrapper(["passes", "fetch-429"])
        self.assertEqual(calls, ["passes"])
        self.assertEqual(run.returncode, 0)
        self.assertEqual(report, "", "a first-attempt pass needs no summary")
        self.assertNotIn("::warning", run.stdout)

    def test_a_second_attempt_that_fails_exits_with_its_own_status(self):
        run, calls, report = self.run_wrapper(["fetch-429", "compile-error"])
        self.assertEqual(calls, ["fetch-429", "compile-error"])
        self.assertEqual(run.returncode, 1)
        self.assertIn("::error title=Gradle retry failed::", run.stdout)
        self.assertIn("Attempt 2:** failed with exit code 1", report)
        self.assertIn("Unresolved reference: bar", run.stdout, "the second attempt's own output is kept")

    def test_a_stall_before_the_first_task_line_is_ended_and_retried(self):
        run, calls, report = self.run_wrapper(["stall-before-task", "passes"], first_task_timeout=2)
        self.assertEqual(calls, ["stall-before-task", "passes"], "the stalled attempt is the one retried")
        self.assertEqual(run.returncode, 0, "the job is the retry's")
        self.assertIn("Gradle attempt stalled", run.stdout)
        self.assertIn("**Decision:** retried once", report)
        self.assertIn("never reached a task line and wrote nothing for 2s", report)
        self.assertIn("green because of the retry", report)

    def test_a_stall_that_repeats_fails_the_job_instead_of_waiting_for_the_cap(self):
        run, calls, report = self.run_wrapper(["stall-before-task", "stall-before-task"], first_task_timeout=2)
        self.assertEqual(calls, ["stall-before-task", "stall-before-task"], "two attempts, and no third")
        self.assertEqual(run.returncode, 1, "red, which reads better than the cancellation this replaces")
        self.assertIn("::error title=Gradle stalled twice::", run.stdout)
        self.assertIn("rather than at its cap", report)

    def test_a_task_line_disarms_the_watchdog_for_the_silence_inside_a_task(self):
        run, calls, report = self.run_wrapper(["silent-test-task"], first_task_timeout=2)
        self.assertEqual(calls, ["silent-test-task"], "a test task that writes nothing for its duration is work, not a stall")
        self.assertEqual(run.returncode, 0)
        self.assertNotIn("stalled", run.stdout)
        self.assertIn("BUILD SUCCESSFUL in 9m 29s", run.stdout, "the attempt's output still streams")

    def test_without_the_variable_a_slow_start_is_left_alone(self):
        run, calls, report = self.run_wrapper(["slow-fetch-then-404", "passes"])
        self.assertEqual(calls, ["slow-fetch-then-404"], "no watchdog, and a 404 is never retried either")
        self.assertEqual(run.returncode, 1)
        self.assertNotIn("stalled", run.stdout)
        self.assertIn("status code 404", report)

    def test_the_watchdog_does_not_override_the_permanent_failure_rules(self):
        run, calls, report = self.run_wrapper(["slow-fetch-then-404", "passes"], first_task_timeout=30)
        self.assertEqual(calls, ["slow-fetch-then-404"], "a fetch that answers 404 is a defect, not weather")
        self.assertEqual(run.returncode, 1)
        self.assertNotIn("stalled", run.stdout)
        self.assertIn("**Decision:** not retried", report)

    def test_the_wrapper_runs_without_a_job_summary(self):
        run, calls, _ = self.run_wrapper(["fetch-429", "passes"], summary=False)
        self.assertEqual(calls, ["fetch-429", "passes"])
        self.assertEqual(run.returncode, 0)
        self.assertNotIn("GITHUB_STEP_SUMMARY", run.stderr)


if __name__ == "__main__":
    unittest.main()
