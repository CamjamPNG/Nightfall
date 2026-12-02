# SPDX-License-Identifier: MIT
"""`tools/ci/night_shard.sh` deals every Night-category class to exactly one shard.

The defect these hold: a workflow that names the render proofs in each matrix shard runs a new one
nowhere when somebody adds it, and every job stays green while a whole proof is skipped. The split is
therefore discovered from the sources, and the property that matters is arithmetic — the shards
partition the tagged set. The double is a throwaway source tree, so no Gradle, no JDK, no network.
"""
import os
import pathlib
import subprocess
import tempfile
import unittest

TOOLS = pathlib.Path(__file__).resolve().parents[1]
SCRIPT = TOOLS / "ci" / "night_shard.sh"

TAGGED = """
@Category(Night::class)
class SlowRunTest {
    @Test fun renders() {}
}
"""

UNTAGGED = """
class QuickTest {
    @Test fun adds() {}
}
"""

# A tagged class in a sub-package, and a second class in the same file that carries no annotation of
# its own: neither may be lost, and the second may not be swept into the shard by its neighbour.
NESTED = """
package dev.nightfall.core.sub

@Category(Night::class)
class AnotherSlowTest {
}

class NeighbourTest {
}
"""


def tree(files):
    root = pathlib.Path(tempfile.mkdtemp())
    for relative, body in files.items():
        path = root / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(body)
    return root


def deal(source, shard, total, github_output=None):
    env = dict(os.environ)
    env.pop("GITHUB_OUTPUT", None)
    if github_output:
        env["GITHUB_OUTPUT"] = str(github_output)
    return subprocess.run(
        ["bash", str(SCRIPT), str(shard), str(total), str(source)],
        capture_output=True,
        text=True,
        env=env,
    )


def classes(result):
    if "runs:" not in result.stdout:
        return []
    return sorted(result.stdout.split("runs:", 1)[1].split())


class ReleasesNightShardTest(unittest.TestCase):
    def setUp(self):
        self.source = tree(
            {
                "dev/nightfall/core/SlowRunTest.kt": TAGGED,
                "dev/nightfall/core/QuickTest.kt": UNTAGGED,
                "dev/nightfall/core/sub/AnotherSlowTest.kt": NESTED,
            }
        )

    def test_every_tagged_class_lands_in_exactly_one_shard(self):
        seen = []
        for shard in range(1, 4):
            result = deal(self.source, shard, 3)
            self.assertEqual(result.returncode, 0, result.stderr + result.stdout)
            seen.extend(classes(result))
        self.assertEqual(
            sorted(seen),
            ["dev.nightfall.core.SlowRunTest", "dev.nightfall.core.sub.AnotherSlowTest"],
            "each tagged class must be dealt once and only once, by its fully qualified name",
        )

    def test_untagged_classes_are_never_dealt(self):
        for shard in range(1, 4):
            self.assertNotIn("QuickTest", deal(self.source, shard, 3).stdout)
            self.assertNotIn("NeighbourTest", deal(self.source, shard, 3).stdout)

    def test_more_shards_than_classes_leaves_shards_empty_rather_than_failing(self):
        result = deal(self.source, 3, 5)
        self.assertEqual(result.returncode, 0, result.stderr + result.stdout)
        self.assertIn("has no class", result.stdout)

    def test_github_output_carries_the_flags_and_the_empty_marker(self):
        output = pathlib.Path(tempfile.mkdtemp()) / "out"
        output.write_text("")
        deal(self.source, 1, 2, github_output=output)
        written = output.read_text()
        self.assertIn("--tests dev.nightfall.core.SlowRunTest", written)
        self.assertIn("empty=false", written)

    def test_a_module_with_no_tagged_class_fails_instead_of_running_nothing(self):
        source = tree({"dev/nightfall/core/QuickTest.kt": UNTAGGED})
        result = deal(source, 1, 3)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("::error::", result.stdout + result.stderr)

    def test_a_missing_source_root_fails(self):
        result = deal(self.source / "nowhere", 1, 3)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("::error::", result.stdout + result.stderr)

    def test_a_shard_outside_the_matrix_fails(self):
        for shard, total in ((0, 3), (4, 3)):
            result = deal(self.source, shard, total)
            self.assertNotEqual(result.returncode, 0, f"{shard} of {total} must be refused")

    def test_the_real_core_suite_is_dealt_completely(self):
        root = TOOLS.parent / "core" / "src" / "test" / "kotlin"
        seen = []
        for shard in range(1, 4):
            result = deal(root, shard, 3)
            self.assertEqual(result.returncode, 0, result.stderr + result.stdout)
            seen.extend(classes(result))
        self.assertEqual(
            sorted(seen),
            [
                "dev.nightfall.core.EndlessNightRunTest",
                "dev.nightfall.core.NightRunTest",
                "dev.nightfall.core.ThemedNightRunTest",
            ],
            "the three render proofs `-PwithoutNight` excludes must be exactly what the shards run",
        )


if __name__ == "__main__":
    unittest.main()
