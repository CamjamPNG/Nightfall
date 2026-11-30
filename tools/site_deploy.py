#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Decide what one deploy of the Nightfall site may publish.

The landing page and the F-Droid repository are one Pages artifact, so every deploy replaces both.
That makes "publish the page alone" safe only while no index is being served: once one is, a
landing-page-only deploy would take it out from under everybody updating through it.

Three facts decide it, and this is the one place they are read together:

- whether the release window holds an F-Droid APK (`indexable`),
- whether the repository signing key is configured (`keystore`),
- the HTTP status the documented index URL answered (`index_status`), measured by the workflow
  immediately before this runs. `none` means the probe was not needed.

A 404 (or 410) is the honest answer to "is an index live": nothing is served at the documented
address, so a landing-page-only deploy cannot remove something that is not there. Anything else —
200, an error page, a timeout, a probe that never ran — leaves the question open, and the deploy
fails rather than gambling a published repository on it.
"""
import argparse
import pathlib
import sys

INDEX_URL = "https://camjampng.github.io/Nightfall/fdroid/repo/index-v1.jar"
KEYSTORE_HINT = ("Add FDROID_REPO_KEYSTORE_BASE64 and FDROID_REPO_KEYSTORE_PASSWORD in repository "
                 "Actions secrets. See docs/FDROID.md.")
ABSENT_STATUSES = (404, 410)


class Refused(Exception):
    """This deploy must not publish anything, and the message says why."""


def decide(indexable, keystore, index_status):
    """Return `(plan, reason)` for `plan == "index"` or `plan == "landing-only"`, or raise Refused."""
    if not indexable:
        return "landing-only", (
            "No release in the requested window publishes an F-Droid-channel APK, so there is no "
            "repository to build and the page is published alone")
    if keystore:
        return "index", "The signing key is configured, so the index is built, signed and published with the page"
    if index_status in ABSENT_STATUSES:
        return "landing-only", (
            f"No index is served at {INDEX_URL} (HTTP {index_status}), so a landing-page-only deploy "
            "cannot take a repository out from under anyone. The page says the repository is not live")
    if index_status == 200:
        raise Refused(
            f"A repository index is live at {INDEX_URL} and the signing key is not configured. A "
            "landing-page-only deploy would take that repository out from under everyone updating "
            "through it, so nothing was published and the last good site stands. " + KEYSTORE_HINT)
    raise Refused(
        f"Could not tell whether a repository index is served at {INDEX_URL} (HTTP status "
        f"{index_status!r}), and a landing-page-only deploy would drop one that exists. Nothing was "
        "published; the last good site stands. " + KEYSTORE_HINT)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--indexable", required=True, choices=("true", "false"))
    parser.add_argument("--keystore", required=True, choices=("true", "false"))
    parser.add_argument("--index-status", required=True,
                        help="HTTP status the documented index URL answered, or 'none' when not probed")
    parser.add_argument("--github-output", type=pathlib.Path,
                        help="File to append plan= and reason= to, for $GITHUB_OUTPUT")
    args = parser.parse_args(argv)
    status = None if args.index_status in ("none", "", "000") else int(args.index_status) if args.index_status.isdigit() else args.index_status
    try:
        plan, reason = decide(args.indexable == "true", args.keystore == "true", status)
    except Refused as refusal:
        print(f"::error::{refusal}")
        return 1
    print(f"::notice::{reason}")
    if args.github_output:
        with args.github_output.open("a") as out:
            out.write(f"plan={plan}\n")
            out.write("reason=" + reason.replace("\n", " ") + "\n")
    print(plan)
    return 0


if __name__ == "__main__": sys.exit(main())
