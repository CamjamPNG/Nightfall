#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Decide whether a completed publish run earns one retry, from that run's job timings.

`retry-failed-publish.yml` used to read only the run's conclusion, so a publish that one of its own
`timeout-minutes` cancelled looked exactly like a person pressing Cancel: the run ends `cancelled`,
`publish` is skipped, and nothing retries. Run 46788465482 attempt 1 lost v2.14 that way — `core` ran
50m16s against a 50-minute cap and the release never shipped.

The rule is a clock, not a person: a `cancelled` run is retried when some cancelled job stopped within
TOLERANCE_SECONDS of that job's *declared* `timeout-minutes`. The caps are parsed from the workflow file
at the run's head commit rather than kept in a table here, because a table drifts: this repository has
changed three caps in two days. A job cancelled well inside every cap stays manual, because that is a
person or a concurrency rule. A `failure` run is retried as before, and attempt 2 always declines.

TOLERANCE_SECONDS is 60 because of what a cap-shaped cancellation actually measures. The sweep that
kills a job lands a few seconds after its cap, and the one measured example in this repository — run
46788465482's `core` — reports 50m16s against 50m00s. 16 s is the observed reporting overhead; 60 s
leaves room for a slower sweep and is still far inside the minutes that separate a cap kill from a
person choosing to stop. The tolerance is symmetric, because the comparison is against a duration the
API rounds to whole seconds in either direction.

Usage, with the workflow doing the two reads and this script doing no network I/O:

    python3 tools/publish_watchdog.py --jobs jobs.json --workflow release.yml \\
        --conclusion cancelled --attempt 1 --summary "$GITHUB_STEP_SUMMARY"

It prints one JSON object, {"action": "retry" | "decline", "reason": ..., "summary": ...}, and appends
`summary` to the file named by --summary when one is given.
"""
import argparse
import datetime
import json
import re
import sys

TOLERANCE_SECONDS = 60
# GitHub's own default for a job that declares no `timeout-minutes`. A job killed there is still a
# clock, so the default is read as the cap rather than treated as "no cap".
DEFAULT_TIMEOUT_MINUTES = 360

JOB_KEY = re.compile(r"^ {2}([A-Za-z0-9_-]+):\s*$")
JOB_FIELD = re.compile(r"^ {4}([A-Za-z0-9_-]+):\s*(.*?)\s*$")
MATRIX_INSTANCE = re.compile(r"^(.*?) \(\d+\)$")


def jobs_block(text):
    """The lines of the top-level `jobs:` mapping, and nothing after the next top-level key."""
    lines = text.splitlines()
    try:
        start = next(i for i, line in enumerate(lines) if line.rstrip() == "jobs:") + 1
    except StopIteration:
        raise ValueError("no top-level `jobs:` mapping in the workflow file") from None
    block = []
    for line in lines[start:]:
        if line and not line.startswith(" "):
            break
        block.append(line)
    return block


def caps(text):
    """{job key: {"name": ..., "timeout": minutes, "declared": bool}} from a workflow file."""
    table, current = {}, None
    for line in jobs_block(text):
        key = JOB_KEY.match(line)
        if key:
            current = key[1]
            table[current] = {"name": current, "timeout": DEFAULT_TIMEOUT_MINUTES, "declared": False}
            continue
        field = JOB_FIELD.match(line)
        if not field or current is None:
            continue
        name, value = field[1], field[2]
        if name == "timeout-minutes" and value.isdigit():
            table[current]["timeout"] = int(value)
            table[current]["declared"] = True
        elif name == "timeout-minutes":
            # An expression or a malformed value is a cap this script cannot read; it must not be
            # reported as the six-hour default, because that would make a short job look far from it.
            table[current]["timeout"] = None
        elif name == "name":
            table[current]["name"] = value.strip("'\"")
    return table


def lookup(job_name, table):
    """The declared job behind an API job name; `core-night (2)` is instance 2 of `core-night`."""
    candidates = [job_name]
    shard = MATRIX_INSTANCE.match(job_name)
    if shard:
        candidates.append(shard[1])
    for candidate in candidates:
        if candidate in table:
            return table[candidate]
    for record in table.values():
        if record["name"] in candidates:
            return record
    return None


def seconds(job):
    """The job's own wall time, or None when the API reports no pair of timestamps."""
    start, finish = job.get("started_at"), job.get("completed_at")
    if not start or not finish:
        return None
    try:
        started = datetime.datetime.fromisoformat(start.replace("Z", "+00:00"))
        finished = datetime.datetime.fromisoformat(finish.replace("Z", "+00:00"))
    except (AttributeError, TypeError, ValueError):
        return None
    return int((finished - started).total_seconds())


def span(length):
    if length < 60:
        return f"{length}s"
    if length < 3600:
        return f"{length // 60}m{length % 60:02d}s"
    return f"{length // 3600}h{(length % 3600) // 60:02d}m{length % 60:02d}s"


def distance(length, cap):
    gap = length - cap
    if gap == 0:
        return "exactly at it"
    return f"{span(abs(gap))} over it" if gap > 0 else f"{span(-gap)} short of it"


def rows(jobs, table):
    """One row per job: its conclusion, its wall time, and the cap it ran against."""
    result = []
    for job in jobs:
        name = job.get("name") or "(unnamed)"
        record = lookup(name, table)
        cap_minutes = record["timeout"] if record else None
        result.append({
            "name": name,
            "conclusion": job.get("conclusion") or "unknown",
            "seconds": seconds(job),
            "cap_seconds": cap_minutes * 60 if cap_minutes else None,
            "cap_label": ("cap" if record and record["declared"] else "default cap") if cap_minutes else "no cap read",
        })
    return result


def table_markdown(entries):
    lines = ["| job | conclusion | ran | cap | from its cap |", "| --- | --- | --- | --- | --- |"]
    for entry in entries:
        cap = f"{span(entry['cap_seconds'])} {entry['cap_label']}" if entry["cap_seconds"] else "—"
        if entry["conclusion"] == "skipped":
            lines.append(f"| `{entry['name']}` | skipped | not run | {cap} | — |")
        elif entry["seconds"] is None:
            lines.append(f"| `{entry['name']}` | {entry['conclusion']} | no timestamps | {cap} | — |")
        elif entry["cap_seconds"] is None:
            lines.append(f"| `{entry['name']}` | {entry['conclusion']} | {span(entry['seconds'])} | {cap} | — |")
        else:
            lines.append(f"| `{entry['name']}` | {entry['conclusion']} | {span(entry['seconds'])} | {cap} | "
                         f"{distance(entry['seconds'], entry['cap_seconds'])} |")
    return lines


def decision(action, reason, summary_lines):
    return {"action": action, "reason": reason, "summary": "\n".join(summary_lines)}


def decline(reason, summary_lines):
    return decision("decline", reason, summary_lines)


def decide(conclusion, attempt, jobs, table, run_url=None):
    entries = rows(jobs, table)
    where = f"the run at {run_url}" if run_url else "this run"

    if attempt != 1:
        reason = (f"Attempt {attempt} of {where} concluded `{conclusion}` too, and was not retried: "
                  f"this workflow retries a publish once. A retry is not a fix.")
        return decline(reason, [
            "## Not retrying again",
            "",
            f"Attempt {attempt} of {where} concluded `{conclusion}`. This workflow retries a publish once, so nothing was re-run: a retry is not a fix, and this one already happened.",
            "",
            *table_markdown(entries),
        ])

    if conclusion == "failure":
        failed = [entry for entry in entries if entry["conclusion"] not in ("success", "skipped")]
        names = ", ".join(f"`{entry['name']}` ({entry['conclusion']})" for entry in failed)
        if not failed:
            return decline(
                f"Run of {where} concluded `failure`, but no job reports a failure, so there is nothing "
                f"to re-run. The release needs a person.",
                ["## Nothing to retry",
                 "",
                 f"{where} concluded `failure`, but no job reports a failure. The release needs a person, because there is nothing `rerun-failed-jobs` would re-run.",
                 "",
                 *table_markdown(entries)])
        return decision(
            "retry",
            f"Attempt 1 of {where} failed in {names}. Re-running only those jobs; a retry is not a fix, "
            f"so a second failure stays red for a person.",
            ["## Re-running this publish once",
             "",
             f"Attempt 1 of {where} concluded a `failure` in {names}.",
             "",
             "GitHub is asked to re-run only the jobs that did not succeed (`rerun-failed-jobs`), so a job that had already succeeded — a built APK, a signed release — is not rebuilt or uploaded again.",
             "",
             "**A retry is not a fix.** If attempt 2 fails, nothing retries it a third time and that run stays red for a person to read.",
             "",
             *table_markdown(entries)])

    if conclusion == "cancelled":
        timed = [entry for entry in entries
                 if entry["conclusion"] in ("cancelled", "timed_out")
                 and entry["seconds"] is not None and entry["cap_seconds"] is not None]
        at_cap = [entry for entry in timed
                  if abs(entry["seconds"] - entry["cap_seconds"]) <= TOLERANCE_SECONDS]
        if at_cap:
            clock = at_cap[0]
            reason = (f"`{clock['name']}` ran {span(clock['seconds'])} against its "
                      f"{span(clock['cap_seconds'])} `timeout-minutes` — "
                      f"{distance(clock['seconds'], clock['cap_seconds'])}. That is a clock, not a person, "
                      f"so attempt 1 is re-run once.")
            return decision("retry", reason, [
                "## Retrying this cancelled publish: a job was killed by its own cap",
                "",
                f"Attempt 1 of {where} concluded `cancelled`. A cancellation is retried only when a cancelled job stopped within {TOLERANCE_SECONDS} s of its declared `timeout-minutes`, which is what a clock does; a cancellation further inside every cap stays manual, because that is a person or a concurrency rule.",
                "",
                *table_markdown(entries),
                "",
                f"**Decision:** `{clock['name']}` ran {span(clock['seconds'])} against its {span(clock['cap_seconds'])} cap — {distance(clock['seconds'], clock['cap_seconds'])} — inside the {TOLERANCE_SECONDS} s tolerance, so it is a clock. Attempt 1 of this publish is re-run once, and only the jobs that did not succeed.",
                "",
                "**A retry is not a fix.** If attempt 2 fails or is cancelled, nothing retries it a third time and that run stays red for a person to read."])

        if not timed:
            stopped = ", ".join(f"`{entry['name']}`" for entry in entries
                                if entry["conclusion"] in ("cancelled", "timed_out"))
            return decline(
                f"Run of {where} was cancelled, but no cancelled job reported both timestamps and a "
                f"readable cap, so there is no clock to see. A person or a concurrency rule stopped it.",
                ["## Not retrying a cancelled publish",
                 "",
                 f"Attempt 1 of {where} concluded `cancelled`, but {stopped or 'its jobs'} has no start and finish that can be compared with a declared cap. Without that pair there is no evidence of a clock, so this run waits for a person.",
                 "",
                 *table_markdown(entries)])

        nearest = min(timed, key=lambda entry: abs(entry["seconds"] - entry["cap_seconds"]))
        stopped = ", ".join(f"`{entry['name']}` after {span(entry['seconds'])} in a "
                            f"{span(entry['cap_seconds'])} cap" for entry in timed)
        reason = (f"{stopped}: every cancelled job stopped more than {TOLERANCE_SECONDS} s inside its "
                  f"cap. That is a person or a concurrency rule, not a clock, so this run waits for a "
                  f"person.")
        return decline(reason, [
            "## Not retrying a cancelled publish",
            "",
            f"Attempt 1 of {where} concluded `cancelled`, and no cancelled job stopped within {TOLERANCE_SECONDS} s of its declared `timeout-minutes`:",
            "",
            *table_markdown(entries),
            "",
            f"**Decision:** the closest was `{nearest['name']}`, {distance(nearest['seconds'], nearest['cap_seconds'])} — more than {TOLERANCE_SECONDS} s inside it. A cancellation that far inside every cap is a person or a concurrency rule, not a clock, so this run waits for a person.",
            "",
            "Re-running a publish somebody stopped would ship a release they halted, so the next move here is a person's."])

    return decline(
        f"Run of {where} concluded `{conclusion}`, which this workflow does not retry.",
        ["## Not retrying",
         "",
         f"{where} concluded `{conclusion}`. This workflow retries a `failure`, and a `cancelled` run only when a job was killed by its own cap. Nothing was re-run.",
         "",
         *table_markdown(entries)])


def read_jobs(text):
    """Jobs from `/actions/runs/{id}/jobs`, or from `gh api --paginate --slurp` pages of it."""
    document = json.loads(text)
    pages = document if isinstance(document, list) else [document]
    jobs = []
    for page in pages:
        jobs.extend(page.get("jobs", []))
    return jobs


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--jobs", required=True, type=argparse.FileType("r"),
                        help="JSON from GET /repos/{owner}/{repo}/actions/runs/{run_id}/jobs")
    parser.add_argument("--workflow", required=True, type=argparse.FileType("r"),
                        help="the publish workflow file at the run's head commit")
    parser.add_argument("--conclusion", required=True)
    parser.add_argument("--attempt", required=True, type=int)
    parser.add_argument("--run-url")
    parser.add_argument("--summary", type=str, help="append the markdown explanation to this file")
    arguments = parser.parse_args(argv)

    result = decide(arguments.conclusion, arguments.attempt, read_jobs(arguments.jobs.read()),
                    caps(arguments.workflow.read()), arguments.run_url)
    if arguments.summary:
        with open(arguments.summary, "a") as summary:
            summary.write(result["summary"] + "\n")
    json.dump(result, sys.stdout)
    sys.stdout.write("\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
