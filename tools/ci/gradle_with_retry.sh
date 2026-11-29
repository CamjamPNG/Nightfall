#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
#
# Run one Gradle command, and run it a second time only when the first attempt failed on a
# transient repository fetch before any test ran. Maven Central answers a burst of 429s for
# minutes at a time; `gradle.properties` gives each fetch seven tentatives (315 s of backoff), and
# a burst longer than that turns every job that resolves inside the window red. Measured: job
# 141012596238 in run 46155973538 (`core-night (3)` on #63) failed 15m51s into its attempt with
#
#     Execution failed for task ':core:compileTestKotlin'.
#     > Could not resolve all files for configuration ':core:testCompileClasspath'.
#        > Could not GET '.../concentus-1.0.2.pom'. Received status code 429 from server
#
# wrote no test result at all, and the same command passed on the next attempt. That is the failure
# this recovers. A retry that also fired on a genuinely failing test would turn a flaky red green
# and hide it, so the decision is read from the failed attempt's own log and result files, never
# from the outcome alone.
#
# The retry happens when, and only when, all four hold:
#
#   1. No failing test result was produced. Every `TEST-*.xml` the attempt wrote has
#      `failures="0" errors="0"`, or it wrote none at all. A run that executed tests and failed is
#      never retried; that is a defect to read, not weather.
#   2. The failing task is compilation of test classes: the log's `Execution failed for task ':<…>'`
#      names a task whose name starts with `compile` or is `testClasses`, and its cause names
#      `Could not resolve`. A `:test` task, a lint failure or a plain Kotlin error never matches.
#   3. The cause is a transient HTTP status from a repository host: `Received status code 429`, a
#      `status code 5xx`, or a connection reset or timeout.
#   4. None of the permanent shapes appear anywhere in the log: a `status code 404`, a
#      `Dependency verification failed`, a checksum error, or a missing artifact. Those are real
#      and are never retried, even when a 429 also appears in the same log.
#
# What this still cannot do, said as plainly as the rest:
#
#   - A burst that outlasts both attempts still ends red. The retry buys one more window of
#     minutes, not immunity.
#   - A runner that fails for a reason the log does not name — killed for memory, a full disk, a
#     docker or daemon failure — still ends red, because nothing in the log matches.
#   - A job whose own `timeout-minutes` expires before the second attempt finishes is cancelled,
#     and a cancelled job reads worse than a red one. `core-night`'s cap is sized for two attempts;
#     the other jobs in `android.yml` are sized for one, so a slow failed attempt there can leave no
#     room for the retry. The summary states the decision either way, so a retried job is never
#     silent.
#
# Every decision and its evidence goes to the job summary (`$GITHUB_STEP_SUMMARY`), and a retry
# also emits a workflow annotation, so a job that was run twice never reads as a first-attempt pass.
#
# usage: bash tools/ci/gradle_with_retry.sh ./gradlew --no-daemon :core:test
#
# The decisions are held by tools/tests/test_gradle_retry.py, which drives this script with a fake
# `gradlew` and needs neither a network nor a Gradle installation.
set -uo pipefail

if [ "$#" -eq 0 ]; then
  echo "usage: $0 <gradle command and its arguments>" >&2
  exit 2
fi

work=$(mktemp -d "${TMPDIR:-/tmp}/gradle-retry.XXXXXX")
trap 'rm -rf "$work"' EXIT

FAILING='failures="[1-9]|errors="[1-9]'
FORBIDDEN='status code 404|Dependency verification failed|[Cc]hecksum|Could not find [a-zA-Z]'
TRANSIENT='Received status code 429|status code 5[0-9][0-9]|Connection reset|Connection timed out|Read timed out|connect timed out|Remote host terminated the handshake|Connection closed'

# Paths to the XML results a Gradle test task leaves behind, absolute so the same file compares
# equal before and after an attempt.
list_results() {
  find "$PWD" -path '*/build/test-results/*' -name 'TEST-*.xml' -type f 2>/dev/null | LC_ALL=C sort
}

# The result files this attempt wrote: ones that were not there before it started, plus ones whose
# mtime moved after it started, since a rewritten file keeps its path and would otherwise be missed.
attempt_results() {
  local index=$1
  {
    list_results > "$work/results-after-$index.txt"
    LC_ALL=C comm -13 "$work/results-before-$index.txt" "$work/results-after-$index.txt"
    find "$PWD" -path '*/build/test-results/*' -name 'TEST-*.xml' -type f \
      -newer "$work/started-$index" 2>/dev/null
  } | LC_ALL=C sort -u
}

# Prints the first result file carrying a failure or an error, plus its counts.
failing_test() {
  local file counts
  while IFS= read -r file; do
    [ -n "$file" ] || continue
    if grep -Eq "$FAILING" "$file" 2>/dev/null; then
      counts=$(grep -Eo 'tests="[0-9]+" skipped="[0-9]+" failures="[0-9]+" errors="[0-9]+"' "$file" 2>/dev/null | head -n1)
      printf '%s: %s\n' "$file" "${counts:-a result with failures or errors}"
      return 0
    fi
  done
  return 1
}

summary() {
  [ -n "${GITHUB_STEP_SUMMARY:-}" ] || return 0
  printf '%s\n' "$@" >> "$GITHUB_STEP_SUMMARY" 2>/dev/null || true
}

# `::warning`/`::error` values must be one line; Gradle's own lines are, so trimming is enough.
annotation() {
  local level=$1 title=$2 message=$3
  message=$(printf '%s' "$message" | tr -d '\r\n' | cut -c1-400 | sed 's/%/%25/g')
  echo "::${level} title=${title}::${message}"
}

# Fills VERDICT (retry or keep), REASON, TESTS_NOTE, TASK_LINE, CONFIG_LINE and TRANSIENT_LINE from
# the first attempt's log and the result files it wrote.
decide() {
  local log=$1 results=$2 task name evidence cause forbidden transient
  VERDICT=keep
  REASON=""
  TASK_LINE=""
  CONFIG_LINE=""
  TRANSIENT_LINE=""

  if [ -s "$results" ] && evidence=$(failing_test < "$results"); then
    TESTS_NOTE="attempt 1 wrote a failing test result"
    REASON="attempt 1 wrote a test result with failures or errors, so it ran tests and failed"
    TASK_LINE=""
    return
  fi
  if [ -s "$results" ]; then
    TESTS_NOTE="$(wc -l < "$results" | tr -d ' ') TEST-*.xml written by attempt 1, every one with failures=\"0\" errors=\"0\""
  else
    TESTS_NOTE="no TEST-*.xml was written by attempt 1, so no test ran"
  fi

  task=$(grep -Eo "Execution failed for task ':[^']*'" "$log" 2>/dev/null | head -n1 |
    sed "s/^Execution failed for task '\(:[^']*\)'\$/\1/")
  if [ -z "$task" ]; then
    REASON="the log names no 'Execution failed for task', so this was not a task cut short by a fetch"
    return
  fi
  TASK_LINE="Execution failed for task '${task}'"
  name=${task##*:}
  case "$name" in
    compile* | testClasses) ;;
    *)
      REASON="the failing task is ':${name}', which is neither compilation of test classes nor testClasses"
      return
      ;;
  esac

  if ! grep -q -- 'Could not resolve' "$log" 2>/dev/null; then
    REASON="':${name}' failed, but nothing in the log says 'Could not resolve', so this is a compilation error rather than a lost download"
    return
  fi
  cause=$(grep -E -m1 'Could not resolve all files for configuration' "$log" 2>/dev/null | sed 's/^ *> *//')
  CONFIG_LINE=$cause

  forbidden=$(grep -E -m1 "$FORBIDDEN" "$log" 2>/dev/null | sed 's/^ *> *//')
  if [ -n "$forbidden" ]; then
    REASON="the log contains a permanent failure that a retry cannot fix: ${forbidden}"
    return
  fi

  transient=$(grep -E -m1 "$TRANSIENT" "$log" 2>/dev/null | sed 's/^ *> *//')
  if [ -z "$transient" ]; then
    REASON="':${name}' lost a download, but the log names no transient status (429, 5xx, reset or timeout) behind it"
    return
  fi
  TRANSIENT_LINE=$transient
  VERDICT=retry
  REASON="no test ran and '${task}' failed fetching a dependency with a transient status"
}

run_attempt() {
  local index=$1 status
  shift
  list_results > "$work/results-before-$index.txt"
  : > "$work/started-$index"
  "$@" 2>&1 | tee "$work/attempt-$index.log"
  status=${PIPESTATUS[0]}
  return "$status"
}

first_status=0
run_attempt 1 "$@" || first_status=$?

if [ "$first_status" -eq 0 ]; then
  exit 0
fi

results=$(mktemp "$work/results.XXXXXX")
attempt_results 1 > "$results"
decide "$work/attempt-1.log" "$results"

summary "" "### Gradle retry: attempt 1 failed" ""
summary "- **Command:** \`$(printf '%s' "$*" | tr '\n' ' ')\`"
summary "- **Tests:** $TESTS_NOTE"
if [ -n "$TASK_LINE" ]; then
  summary "- **Failing task:** \`$TASK_LINE\`"
fi
if [ -n "$CONFIG_LINE" ]; then
  summary "- **Resolution:** \`$CONFIG_LINE\`"
fi
if [ -n "$TRANSIENT_LINE" ]; then
  summary "- **Transient status:** \`$TRANSIENT_LINE\`"
fi

if [ "$VERDICT" != retry ]; then
  summary "- **Decision:** not retried — $REASON"
  exit "$first_status"
fi

summary "- **Decision:** retried once — $REASON"
annotation warning "Gradle retried" "attempt 1 failed on a transient repository fetch with no test result written; the same command is running once more"

second_status=0
run_attempt 2 "$@" || second_status=$?

if [ "$second_status" -eq 0 ]; then
  summary "- **Attempt 2:** succeeded, so this job is green because of the retry, not the first attempt"
  exit 0
fi

summary "- **Attempt 2:** failed with exit code $second_status, so the job is red for whatever the second attempt reported"
annotation error "Gradle retry failed" "the retried attempt failed too (exit $second_status); this is no longer a transient fetch"
exit "$second_status"
