# SPDX-License-Identifier: MIT
"""The landing page is rendered from a release, not typed.

Every number the page states about a release has one source: the `gh release view` document the
workflow hands over, or this tree for the catalogue, preset and clip counts. These tests hold that
shape — a sentinel version must appear, a typed size or count must be refused, a token the page
stopped using must fail the render, an APK the page cannot describe must fail the assembly, and the
assembled artifact's own links must resolve.
"""
import importlib.util
import pathlib
import re
import tempfile
import unittest

TOOLS = pathlib.Path(__file__).resolve().parents[1]
ROOT = TOOLS.parent


def load(name):
    spec = importlib.util.spec_from_file_location(name, TOOLS / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


site = load("assemble_site")

SENTINEL = "7.3"
SIZES = {"arm64-v8a": 20_400_000, "armeabi-v7a": 20_500_000, "x86": 20_600_000,
         "x86_64": 20_700_000, "universal": 20_800_000, "fdroid-universal": 20_900_000}


def release(version=SENTINEL, sizes=None, drop=(), extra=()):
    sizes = SIZES if sizes is None else sizes
    assets = [{"name": f"Nightfall-{version}-{kind}.apk", "size": size}
              for kind, size in sizes.items() if kind not in drop]
    assets += [{"name": f"Nightfall-{version}-fdroid-mapping.txt", "size": 1234},
               {"name": "SHA256SUMS.txt", "size": 900},
               {"name": "release-manifest.json", "size": 3070}]
    assets += list(extra)
    return {"tagName": "v" + version, "name": "Nightfall " + version, "assets": assets}


class RenderTest(unittest.TestCase):
    def testThePageStatesTheReleaseItWasGivenAndNothingElse(self):
        values = site.page_values(release(), has_repository=False)
        page = site.render(site.TEMPLATE.read_text(), values)
        self.assertIn(f"current release is <strong>{SENTINEL}</strong>", page)
        self.assertIn(f"6 APKs are attached to the current release, {SENTINEL}", page)
        self.assertIn("5 <code>github</code> files are the <strong>GitHub build</strong>", page)
        self.assertIn("between\n    20.4 and 20.9&nbsp;MB", page)
        for size in SIZES.values():
            self.assertIn(f"{size / 1_000_000:.1f}&nbsp;MB", page)
        self.assertNotIn("{{", page)
        # Every sentence that claims to describe the current release names the one it was given.
        stated = {version.rstrip(".") for version in
                  re.findall(r"current release(?: is <strong>,? ?|, )(\d[\d.]*)", page)}
        stated |= set(re.findall(r"on release (\d[\d.]*),", page))
        self.assertEqual(stated, {SENTINEL}, "the page still states a release it was not given")

    def testTheTemplateStatesNoReleaseNumberOfItsOwn(self):
        template = site.TEMPLATE.read_text()
        site.check_template(template)
        self.assertIsNone(re.search(r"\b2\.0\b", template), "the template names release 2.0")

    def testATypedDownloadSizeIsRefused(self):
        for typed in ("11.9&nbsp;MB", "12.0 MB"):
            with self.assertRaises(ValueError):
                site.check_template(site.TEMPLATE.read_text() + f"\n<p>{typed}</p>\n")

    def testATypedApkCountIsRefused(self):
        with self.assertRaises(ValueError):
            site.check_template(site.TEMPLATE.read_text() + "\n<p>6 APKs are attached.</p>\n")

    def testATypedReleaseVersionIsRefused(self):
        with self.assertRaises(ValueError):
            site.check_template(site.TEMPLATE.read_text() + "\n<p>The current release is 2.0.</p>\n")

    def testATokenThePageStoppedUsingIsRefused(self):
        with self.assertRaises(ValueError):
            site.render(site.TEMPLATE.read_text().replace("{{sample_items}}", ""),
                        site.page_values(release(), False))

    def testATokenTheScriptDoesNotProvideIsRefused(self):
        with self.assertRaises(ValueError):
            site.render(site.TEMPLATE.read_text() + "\n<p>{{not_a_token}}</p>\n",
                        site.page_values(release(), False))

    def testTheRepositoryNoteFollowsWhatTheDeployCarries(self):
        without = site.page_values(release(), has_repository=False)["repo_note"]
        with_repository = site.page_values(release(), has_repository=True)["repo_note"]
        self.assertIn("not live", without)
        self.assertIn("is live", with_repository)
        self.assertNotIn("is live", without)


class ReleaseValidationTest(unittest.TestCase):
    def testAnApkThePageCannotDescribeIsRefused(self):
        with self.assertRaises(ValueError) as caught:
            site.page_values(release(extra=[{"name": f"Nightfall-{SENTINEL}-riscv64.apk", "size": 5}]), False)
        self.assertIn("riscv64", str(caught.exception))
        self.assertIn("APK_GUIDANCE", str(caught.exception))

    def testAReleaseWithoutTheFdroidApkIsRefused(self):
        with self.assertRaises(ValueError) as caught:
            site.page_values(release(drop=("fdroid-universal",)), False)
        self.assertIn("two channels", str(caught.exception))

    def testATagThatIsNotAVersionIsRefused(self):
        with self.assertRaises(ValueError):
            site.apk_assets({"tagName": "nightly", "assets": [{"name": "Nightfall-nightly-x86.apk", "size": 1}]})

    def testAnAssetWithoutASizeIsRefused(self):
        assets = release()["assets"]
        assets[0]["size"] = None
        with self.assertRaises(ValueError):
            site.apk_assets({"tagName": "v" + SENTINEL, "assets": assets})


class TreeCountTest(unittest.TestCase):
    def testThePresetCountsMatchTheCatalogue(self):
        # Pinned because the number is published copy. A catalogue change is meant to fail here, so
        # the page is re-read against Library.kt rather than silently quoting a count it no longer has.
        self.assertEqual(site.preset_counts(), (21, 4),
                         "Library.kt's presets changed; re-check the landing page's copy and update this pin")

    def testTheClipListMatchesTheSamplesDirectory(self):
        present = sorted(p.stem for p in (ROOT / "docs/samples").glob("*.ogg"))
        self.assertEqual(present, sorted(stem for stem, _, _ in site.CLIPS),
                         "docs/samples and CLIPS in tools/assemble_site.py disagree")

    def testTheCatalogueAndTestCountsComeFromTheCensus(self):
        values = site.page_values(release(), False)
        import count_tests
        facts = count_tests.facts(ROOT)
        self.assertEqual(values["catalog_sounds"], facts[count_tests.CATALOGUE])
        self.assertEqual(values["core_tests"], facts[count_tests.CORE])
        self.assertEqual(values["core_tests_default"], facts[count_tests.CORE_RUN])
        self.assertEqual(values["sample_count"], facts[count_tests.CLIPS])


class AssembleTest(unittest.TestCase):
    def assemble(self, out, **kwargs):
        return site.assemble(out, release(), **kwargs)

    def testTheArtifactCarriesThePageTheShotsAndTheClips(self):
        with tempfile.TemporaryDirectory() as folder:
            out = self.assemble(pathlib.Path(folder) / "site")
            page = (out / "index.html").read_text()
            self.assertIn(f"<strong>{SENTINEL}</strong>", page)
            self.assertTrue((out / ".nojekyll").is_file())
            self.assertTrue((out / "shots/07-first-run-card.png").is_file())
            clips = sorted(p.name for p in (out / "samples").glob("*.ogg"))
            self.assertEqual(len(clips), len(site.CLIPS))
            self.assertIn("samples/nine-layer-dream.ogg", page)

    def testAClipThatIsNotThereBreaksTheAssembly(self):
        with tempfile.TemporaryDirectory() as folder:
            out = pathlib.Path(folder) / "site"
            self.assemble(out)
            (out / "samples" / "campfires.ogg").unlink()
            with self.assertRaises(ValueError) as caught:
                site.check_links(out)
            self.assertIn("campfires.ogg", str(caught.exception))

    def testAnExternalLinkIsNotTreatedAsALocalFile(self):
        with tempfile.TemporaryDirectory() as folder:
            out = pathlib.Path(folder) / "site"
            self.assemble(out)
            (out / "index.html").write_text(
                '<a href="https://example.invalid/x.html">x</a><a href="#top">top</a>'
                '<audio src="samples/brown-noise.ogg"></audio>')
            site.check_links(out)

    def testTheRepositoryIsOnlyAddedWhenThereIsOne(self):
        with tempfile.TemporaryDirectory() as folder:
            out = self.assemble(pathlib.Path(folder) / "site")
            self.assertFalse((out / "fdroid").exists())
        with tempfile.TemporaryDirectory() as folder, tempfile.TemporaryDirectory() as repo:
            repository = pathlib.Path(repo)
            for name in site.REPOSITORY_FILES: (repository / name).write_text("{}")
            (repository / "Nightfall-7.3-fdroid-universal.apk").write_bytes(b"apk")
            out = self.assemble(pathlib.Path(folder) / "site", repository=repository)
            self.assertIn("is live", (out / "index.html").read_text())
            for name in site.REPOSITORY_FILES:
                self.assertTrue((out / "fdroid/repo" / name).is_file())


if __name__ == "__main__":
    unittest.main()
