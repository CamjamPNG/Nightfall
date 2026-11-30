# SPDX-License-Identifier: MIT
"""What one site deploy is allowed to publish.

The landing page and the F-Droid repository are one Pages artifact, so "publish the page alone" is
safe only while no index is live. `tools/site_deploy.py` is the one place those facts are read
together; these tests hold its three outcomes and pin that the workflow asks it.
"""
import importlib.util
import pathlib
import unittest

TOOLS = pathlib.Path(__file__).resolve().parents[1]
ROOT = TOOLS.parent


def load(name):
    spec = importlib.util.spec_from_file_location(name, TOOLS / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


deploy = load("site_deploy")
WORKFLOW = ROOT / ".github/workflows/fdroid-repo.yml"

PUBLISHES = (
    # (indexable, keystore, index status), plan
    ((True, True, None), "index"),
    ((True, True, 404), "index"),
    ((True, False, 404), "landing-only"),
    ((True, False, 410), "landing-only"),
    ((False, False, None), "landing-only"),
    ((False, True, 200), "landing-only"),
)

REFUSALS = (
    (True, False, 200),     # an index is live and cannot be rebuilt
    (True, False, None),    # the probe never ran, so nobody knows
    (True, False, 403),     # a proxy answer is not an absence
    (True, False, 500),
)


class DecideTest(unittest.TestCase):
    def testEachStateGetsThePlanItProves(self):
        for (indexable, keystore, status), plan in PUBLISHES:
            with self.subTest(indexable=indexable, keystore=keystore, status=status):
                self.assertEqual(deploy.decide(indexable, keystore, status)[0], plan)

    def testAConfiguredKeyBuildsTheIndexWhateverTheAddressSays(self):
        plan, reason = deploy.decide(True, True, 500)
        self.assertEqual(plan, "index")
        self.assertIn("signing key is configured", reason)

    def testNoIndexableReleasePublishesThePageAlone(self):
        plan, reason = deploy.decide(False, True, 200)
        self.assertEqual(plan, "landing-only")
        self.assertIn("no repository to build", reason)

    def testALiveIndexWithoutAKeyIsRefusedAndSaysWhatToAdd(self):
        with self.assertRaises(deploy.Refused) as caught:
            deploy.decide(True, False, 200)
        message = str(caught.exception)
        self.assertIn(deploy.INDEX_URL, message)
        self.assertIn("take that repository out from under", message)
        self.assertIn("FDROID_REPO_KEYSTORE_BASE64", message)

    def testAnUnreadableAnswerIsRefusedRatherThanGuessed(self):
        for status in (None, 403, 500, "timeout"):
            with self.subTest(status=status):
                with self.assertRaises(deploy.Refused) as caught:
                    deploy.decide(True, False, status)
                self.assertIn("Could not tell", str(caught.exception))

    def testTheCliPrintsThePlanAndAnnotatesTheReason(self):
        import contextlib
        import io
        import tempfile
        with tempfile.TemporaryDirectory() as folder:
            output = pathlib.Path(folder) / "out"
            output.touch()
            stream = io.StringIO()
            with contextlib.redirect_stdout(stream):
                code = deploy.main(["--indexable", "true", "--keystore", "false",
                                    "--index-status", "404", "--github-output", str(output)])
            self.assertEqual(code, 0)
            self.assertEqual(stream.getvalue().strip().splitlines()[-1], "landing-only")
            self.assertIn("plan=landing-only", output.read_text())
            self.assertIn("::notice::", stream.getvalue())

    def testTheCliFailsTheStepWithAnAnnotationWhenItRefuses(self):
        import contextlib
        import io
        stream = io.StringIO()
        with contextlib.redirect_stdout(stream):
            code = deploy.main(["--indexable", "true", "--keystore", "false", "--index-status", "200"])
        self.assertEqual(code, 1)
        self.assertIn("::error::", stream.getvalue())


class WorkflowTest(unittest.TestCase):
    def testTheWorkflowDelegatesTheDecisionAndFollowsItsPlan(self):
        workflow = WORKFLOW.read_text()
        self.assertIn("tools/site_deploy.py", workflow)
        self.assertIn("steps.channel.outputs.plan == 'index'", workflow)
        self.assertIn('"$PLAN" = "index"', workflow)
        # The key is decoded only after the plan says an index will be built, so a landing-page-only
        # deploy never handles the keystore at all.
        decode = workflow.index("base64 --decode")
        self.assertLess(workflow.index("tools/site_deploy.py"), decode)

    def testThePageIsAlwaysRenderedFromTheLatestRelease(self):
        workflow = WORKFLOW.read_text()
        self.assertIn("gh release list --limit 1", workflow)
        self.assertIn('gh release view "$TAG" --json tagName,url,assets', workflow)
        self.assertIn('--release "$RUNNER_TEMP/release.json"', workflow)


if __name__ == "__main__":
    unittest.main()
