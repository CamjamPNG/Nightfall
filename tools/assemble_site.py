#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Assemble the single GitHub Pages artifact for one published release.

GitHub Pages serves one artifact per deployment, so the landing page and the F-Droid repository
cannot be published by separate workflows: whichever deployed last would erase the other. The
repository lives at `fdroid/repo` because that is the path the documented client URL and the
fingerprint URL already point at.

`docs/site/index.html` is a template. Every number it states about a release — the version, how
many APKs there are, what each one weighs, the range those sizes span — is a `{{token}}` filled
here from the release the workflow hands over (the JSON `gh release view --json tagName,name,assets`
prints), because a number in published copy is generated or it is absent. The catalogue, preset,
clip and core-test counts are read from this tree the same way, so a page cannot advertise a
previous release or a catalogue it no longer ships.

The page's local links are checked against the assembled directory, so a screenshot or a clip that
moved fails the build instead of shipping a 404.
"""
import argparse
import html.parser
import json
import pathlib
import re
import shutil
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import count_tests  # noqa: E402  the counts are measured from this tree, not typed here

ROOT = pathlib.Path(__file__).resolve().parents[1]
LANDING = ROOT / "docs/site"
TEMPLATE = LANDING / "index.html"
SAMPLES = ROOT / "docs/samples"
LIBRARY = ROOT / "core/src/main/kotlin/dev/nightfall/core/Library.kt"
REPOSITORY_FILES = ("index-v1.json", "index-v1.jar", "index.xml", "entry.json")
TOKEN = re.compile(r"\{\{\s*([a-z0-9_]+)\s*\}\}")
VERSION = re.compile(r"\d+\.\d+(?:\.\d+){0,2}")

# Every token the template must use. A value the page stopped mentioning is copy that stopped being
# generated, so the render fails rather than leaving the token silently unused.
REQUIRED_TOKENS = (
    "version", "apk_count", "github_count", "apk_rows", "apk_size_min", "apk_size_max",
    "arm64_note", "repo_note", "sample_count", "sample_items", "catalog_sounds",
    "presets_plain", "presets_themed", "core_tests", "core_tests_default",
)

# The APKs one release carries, in the order the table lists them, with the sentence that tells a
# reader when to pick that one. A name outside this map is refused: a new variant needs its own
# copy here rather than a row the page guessed at.
APK_GUIDANCE = {
    "arm64-v8a": "You have a 64-bit phone — the last several years of devices, Pixel&nbsp;7 included.",
    "armeabi-v7a": "You have an older or 32-bit-only device.",
    "x86": "You are installing into an emulator or an Intel-based device.",
    "x86_64": "You are installing into an emulator or an Intel-based device.",
    "universal": "You do not know which one you need. It contains every architecture.",
    "fdroid-universal": (
        "The same app with no network permission at all and no updater — you update it by "
        "installing the next APK yourself. It installs over the GitHub build without uninstalling, "
        "because both are signed with the same key."
    ),
}
APK_ORDER = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64", "universal", "fdroid-universal")

# The clips in `docs/samples`, in the order the README's "Hear it" list uses them. Each entry is
# asserted to exist and the directory is asserted to hold nothing else, so a clip added or removed
# without this list fails the build instead of leaving the page quieter than the repository.
CLIPS = (
    ("nine-layer-dream", "Nine-Layer Dream",
     "The preset the app opens on: lo-fi music, brown noise, rain, a blizzard, hail, rolling "
     "thunder, wind, fire and a 440&nbsp;Hz tone, layered at once."),
    ("storm-that-passes", "Storm That Passes",
     "A themed night from second zero, where the storm is at its loudest and three more phases "
     "are still ahead."),
    ("heavy-rain-metal-roof-fire", "Heavy rain on a metal roof, with a fire",
     "The phrase box building a three-layer mix out of a sentence."),
    ("rain-on-tent", "Rain on tent", "One synthesized rain, alone."),
    ("ocean-waves", "Ocean waves",
     "The surf generator: a slow swell, a long low wash and a little spray."),
    ("campfires", "Campfires",
     "A fire whose crackles are generated at a settable rate rather than looped."),
    ("brown-noise", "Brown noise", "1/f² noise, the plainest thing the app makes."),
    ("lo-fi-sleep-music", "Lo-fi sleep music", "The lo-fi music profile, generated at 42&nbsp;BPM."),
    ("piano-rain", "Piano Rain",
     "The preset: a soft piano above rain on a window, piano-led at the balance v2.13 gave it."),
    ("thunderstorm", "Thunderstorm",
     "The storm family alone: rain with thunder events, no themed plan moving under it."),
    ("howling-wind", "Howling wind", "The wind family at its brightest."),
    ("airplane-cabin", "Airplane cabin",
     "One hum, from the thirteen machines v2.12 rebuilt, on its own."),
    ("rain-on-tent-brightness-1", "Rain on tent at brightness 1.0",
     "The same rain with the brightness slider at the top of its range, so the harshest the "
     "control allows can be heard instead of only measured."),
)

# The 1.11 release's `arm64-v8a` APK, the last one that carried raw PCM. It is a recorded
# measurement from README.md, and it is the denominator of the one size comparison the page makes.
ARM64_1_11_BYTES = 79_465_722

NO_REPOSITORY_NOTE = (
    '<p class="note" id="repository-state"><strong>The self-hosted F-Droid repository is not live '
    "yet.</strong> This copy of the page was published without it, so the signed APKs on the "
    "Releases page are the way to install Nightfall today. When the repository does go live it "
    "will serve the offline build alone, from the address above.</p>"
)
REPOSITORY_NOTE = (
    '<p class="note" id="repository-state"><strong>The self-hosted F-Droid repository is live and '
    'carries this release.</strong> The F-Droid client installs and updates the offline build from '
    '<code>fdroid/repo</code> on this site. It is not F-Droid-verified: adding it means trusting '
    "this project's repository key.</p>"
)


def megabytes(size):
    return f"{size / 1_000_000:.1f}"


def apk_assets(release):
    """The release's APK assets as `{kind: (name, size)}`, refusing names this page cannot describe."""
    version = release_version(release)
    assets = release.get("assets")
    if not isinstance(assets, list) or not assets:
        raise ValueError("The release document carries no assets to describe")
    found = {}
    for asset in assets:
        name, size = asset.get("name", ""), asset.get("size")
        if not name.startswith("Nightfall-") or not name.endswith(".apk"):
            continue
        prefix = f"Nightfall-{version}-"
        kind = name[len(prefix):-len(".apk")] if name.startswith(prefix) else None
        if kind not in APK_GUIDANCE:
            raise ValueError(
                f"Release asset {name} is not a Nightfall-{version}-<kind>.apk this page describes; "
                "add its row to APK_GUIDANCE and APK_ORDER in tools/assemble_site.py")
        if not isinstance(size, int) or size <= 0:
            raise ValueError(f"Release asset {name} has no size, so the page cannot state one")
        found[kind] = (name, size)
    if not found:
        raise ValueError(f"Release {release['tagName']} publishes no APK asset to describe")
    unknowns = sorted(set(found) - set(APK_ORDER))
    if unknowns: raise ValueError("Unordered APK kinds: " + ", ".join(unknowns))
    if "fdroid-universal" not in found:
        raise ValueError(
            f"Release {release['tagName']} publishes no fdroid-universal APK, and this page describes "
            "two channels; refusing to state a split the release cannot show")
    return found


def release_version(release):
    tag = release.get("tagName") or ""
    version = tag[1:] if tag.startswith("v") else ""
    if not VERSION.fullmatch(version):
        raise ValueError(f"Release tag {tag!r} is not v<version>, so the page cannot state a version")
    return version


def apk_rows(apks):
    rows = []
    for kind in APK_ORDER:
        if kind not in apks: continue
        name, size = apks[kind]
        rows.append(
            "        <tr>\n"
            f"          <th scope=\"row\"><code>{kind}</code></th>\n"
            f"          <td>{megabytes(size)}&nbsp;MB</td>\n"
            f"          <td>{APK_GUIDANCE[kind]}</td>\n"
            "        </tr>")
    return "\n".join(rows)


def preset_counts(root=ROOT):
    """Presets are built by `p(` and `theme(` calls inside Library.kt's `object Presets`.

    Nothing in the tree records how many there are — `Presets.all` is built at runtime — so the
    copy here counts the call sites that construct them. An entry starts a line with `p(` or
    `theme(`; the private helpers are declared as `private fun p(` and cannot match. The count is
    pinned by a test, so a catalogue change fails the build instead of leaving the page stale.
    """
    source = (root / LIBRARY.relative_to(ROOT)).read_text()
    if "object Presets {" not in source:
        raise ValueError(f"{LIBRARY.relative_to(ROOT)} has no Presets object to count")
    calls = [match[1] for match in
             (re.match(r"^\s*(p|theme)\(", line) for line in source.split("object Presets {", 1)[1].splitlines())
             if match]
    plain, themed = calls.count("p"), calls.count("theme")
    if plain < 2 or themed < 1:
        raise ValueError(f"Counted {plain} plain and {themed} themed presets, which is too few to be the catalogue")
    return plain, themed


def sample_items(root=ROOT, clips=CLIPS):
    present = sorted(path.stem for path in (root / SAMPLES.relative_to(ROOT)).glob("*.ogg"))
    expected = sorted(stem for stem, _, _ in clips)
    if present != expected:
        raise ValueError(
            "docs/samples holds " + (", ".join(present) or "no clips") + " but the page lists "
            + ", ".join(expected) + "; update CLIPS in tools/assemble_site.py")
    items = []
    for stem, label, blurb in clips:
        items.append(
            "      <li>\n"
            f"        <audio controls preload=\"none\" src=\"samples/{stem}.ogg\"></audio>\n"
            f"        <p><a href=\"samples/{stem}.ogg\">{label}</a> — {blurb}</p>\n"
            "      </li>")
    return "\n".join(items)


def page_values(release, has_repository, root=ROOT):
    """Every token the page may use, derived from the release and this tree."""
    apks = apk_assets(release)
    version = release_version(release)
    sizes = [size for _, size in apks.values()]
    arm64 = apks.get("arm64-v8a")
    arm64_note = ""
    if arm64:
        percent = 100 * arm64[1] / ARM64_1_11_BYTES
        arm64_note = (f"The <code>arm64-v8a</code> download is {arm64[1]:,} bytes, "
                      f"{percent:.1f}% of the {ARM64_1_11_BYTES:,} bytes of 1.11, the last release "
                      "that carried PCM.")
    facts = count_tests.facts(root)
    plain, themed = preset_counts(root)
    return {
        "version": version,
        "apk_count": len(apks),
        "github_count": len([kind for kind in apks if kind != "fdroid-universal"]),
        "apk_rows": apk_rows(apks),
        "apk_size_min": megabytes(min(sizes)),
        "apk_size_max": megabytes(max(sizes)),
        "arm64_note": arm64_note,
        "repo_note": REPOSITORY_NOTE if has_repository else NO_REPOSITORY_NOTE,
        "sample_count": len(CLIPS),
        "sample_items": sample_items(root),
        "catalog_sounds": facts[count_tests.CATALOGUE],
        "presets_plain": plain,
        "presets_themed": themed,
        "core_tests": facts[count_tests.CORE],
        "core_tests_default": facts[count_tests.CORE_RUN],
    }


TYPED_CLAIMS = (
    (re.compile(r"\d+\.\d+\s*(?:&nbsp;|\s)MB\b"), "a download size"),
    (re.compile(r"\b\d+\s+APKs?\b"), "an APK count"),
    (re.compile(r"(?:current release is|this release is)\D{0,20}\d"), "the release version"),
)


def check_template(template):
    """Refuse a template that types a number the release is supposed to supply.

    `tools/check_release.py` runs this on every push, so a version, a size or an APK count typed
    back into the page is caught before it ships rather than after a release overtakes it.
    """
    if "{{version}}" not in template:
        raise ValueError("docs/site/index.html no longer states the release version as {{version}}")
    for pattern, what in TYPED_CLAIMS:
        match = pattern.search(template)
        if match:
            raise ValueError(
                f"docs/site/index.html types {what} ({match.group(0)!r}); every number about a "
                "release is generated by tools/assemble_site.py, and this one has to leave or become a token")


def render(template, values):
    missing = [name for name in REQUIRED_TOKENS if name not in template]
    if missing:
        raise ValueError("docs/site/index.html no longer uses " + ", ".join("{{%s}}" % n for n in missing)
                         + "; a number that left the page is a number nobody generates")

    def fill(match):
        name = match[1]
        if name not in values:
            raise ValueError(f"docs/site/index.html uses {{{{{name}}}}}, which tools/assemble_site.py does not provide")
        return str(values[name])

    page = TOKEN.sub(fill, template)
    if "{{" in page or "}}" in page:
        raise ValueError("docs/site/index.html still holds an unrendered token after assembly")
    return page


class _Links(html.parser.HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.local = []

    def handle_starttag(self, tag, attrs):
        for name, value in attrs:
            if value and name in (("href", "src") if tag in ("a", "link", "img", "audio", "source") else ()):
                if not re.match(r"^[a-zA-Z][a-zA-Z0-9+.-]*:", value) and not value.startswith("#"):
                    self.local.append(value.split("#", 1)[0])


def check_links(out):
    """Refuse an assembled site whose own links point at a file it does not carry."""
    parser = _Links()
    parser.feed((out / "index.html").read_text())
    broken = sorted(link for link in parser.local if not (out / link).is_file())
    if broken:
        raise ValueError("The page links to files the artifact does not carry: " + ", ".join(broken))


class _Players(html.parser.HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.players = []

    def handle_starttag(self, tag, attrs):
        if tag == "audio":
            self.players.append(dict(attrs))


def check_audio(out):
    """Refuse an artifact whose players would 404, or would fetch a clip before a press.

    `preload="none"` is the whole reason a visitor who does not want to listen downloads nothing:
    a browser left to guess pulls the clips on the page up front. A player whose `src` the artifact
    does not carry is worse than an absent one — it draws a control that cannot play. Returns the
    players it accepted, so a test can count them instead of trusting its own grep.
    """
    parser = _Players()
    parser.feed((out / "index.html").read_text())
    if not parser.players:
        raise ValueError("docs/site/index.html ships no <audio> element, so the page cannot play a clip")
    missing, eager = [], []
    for player in parser.players:
        src = player.get("src", "")
        if not src or not (out / src).is_file():
            missing.append(src or "(a player with no src)")
        if player.get("preload") != "none":
            eager.append(src or "(a player with no src)")
    if missing:
        raise ValueError("The page plays clips the artifact does not carry: " + ", ".join(missing))
    if eager:
        raise ValueError(
            "These players would fetch their clip before a press: " + ", ".join(eager)
            + "; every <audio> needs preload=\"none\" so a visitor downloads nothing until they ask")
    return parser.players


def assemble(out, release, repository=None, summary=None, root=ROOT):
    """Render the landing page for `release`, and add the generated repository when there is one."""
    out = pathlib.Path(out)
    values = page_values(release, repository is not None, root)
    if out.exists(): shutil.rmtree(out)
    shutil.copytree(root / LANDING.relative_to(ROOT), out)
    (out / "index.html").write_text(render((LANDING / "index.html").read_text(), values))
    (out / ".nojekyll").touch()
    samples = out / "samples"
    samples.mkdir()
    for stem, _, _ in CLIPS:
        shutil.copyfile(root / SAMPLES.relative_to(ROOT) / f"{stem}.ogg", samples / f"{stem}.ogg")
    if repository is not None:
        target = out / "fdroid/repo"
        shutil.copytree(repository, target)
        if summary: shutil.copyfile(summary, target / "index-summary.json")
        for name in REPOSITORY_FILES:
            if not (target / name).is_file(): raise ValueError("Repository index is missing fdroid/repo/" + name)
        if not list(target.glob("*.apk")): raise ValueError("Repository carries no APK")
    for name in ("style.css", "icon.png"):
        if not (out / name).is_file(): raise ValueError("Landing page is missing " + name)
    check_links(out)
    check_audio(out)
    return out


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--release", type=pathlib.Path, required=True,
                        help="JSON from `gh release view <tag> --json tagName,name,assets`")
    parser.add_argument("--repo", type=pathlib.Path, help="Generated fdroidserver repository, when one exists")
    parser.add_argument("--summary", type=pathlib.Path, help="Build summary to publish with the index")
    parser.add_argument("--out", type=pathlib.Path, required=True, help="Deployable site directory")
    args = parser.parse_args()
    out = assemble(args.out, json.loads(args.release.read_text()), args.repo, args.summary)
    for file in sorted(out.rglob("*")):
        if file.is_file(): print(file.relative_to(out).as_posix(), flush=True)


if __name__ == "__main__": main()
