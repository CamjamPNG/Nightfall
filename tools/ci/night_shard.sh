#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
#
# Deals a module's `@Category(Night::class)` test classes to one shard of a matrix, and prints the
# `--tests` flags for the classes it owns.
#
# The classes are discovered from the sources rather than named in a workflow. Naming them means a
# new Night-category test that no job mentions runs nowhere while every job stays green; dealing out
# the discovered list cannot miss one, because whichever shard count is used, every class lands in
# exactly one slice.
#
# usage: bash tools/ci/night_shard.sh <shard> <total> [src/test/kotlin]
#
#   <shard>  1-based shard number
#   <total>  number of shards (the matrix size)
#   source   the test source root, default `core/src/test/kotlin`
#
# Writes `tests=` (the flags, empty for a shard with nothing to run) and `empty=` to $GITHUB_OUTPUT
# when it is set, and prints the classes this shard runs so the job log says what it measured.
#
# The full class list is `sort`ed before dealing, so the assignment depends only on the set of
# classes, not on the order the filesystem returns them in.
set -uo pipefail

if [ "$#" -lt 2 ] || [ "$#" -gt 3 ]; then
  echo "usage: $0 <shard> <total> [src/test/kotlin]" >&2
  exit 2
fi

index=$1
total=$2
source=${3:-core/src/test/kotlin}

for value in "$index" "$total"; do
  case "$value" in
    '' | *[!0-9]*)
      echo "::error::'$value' is not a positive integer shard number or shard count"
      exit 2
      ;;
  esac
done
if [ "$total" -lt 1 ] || [ "$index" -lt 1 ] || [ "$index" -gt "$total" ]; then
  echo "::error::shard $index of $total is not a shard that exists"
  exit 2
fi
if [ ! -d "$source" ]; then
  echo "::error::no test source root at '$source', so this split would silently run nothing"
  exit 2
fi

# One `@Category(Night::class)` line tags the class declaration that follows it, and only that one:
# `tagged` is cleared after a declaration is emitted, so a second class in the same file is untagged
# unless it carries its own annotation. The package is the file's path below the source root this
# script was given, so a class in a nested package is dealt by its fully qualified name and nothing
# about where the test sources live is hardcoded.
root=$(cd "$source" && pwd)
mapfile -t tagged < <(
  find "$root" -type f -name '*.kt' | LC_ALL=C sort | xargs -r awk -v root="$root" '
    FNR == 1 {
      tagged = 0
      package = FILENAME
      if (index(package, root "/") == 1) package = substr(package, length(root) + 2)
      sub(/\/[^\/]*$/, "", package)
      gsub(/\//, ".", package)
    }
    /@Category\(Night::class\)/ { tagged = 1; next }
    /^(internal |abstract |open )*class [A-Za-z0-9_]+Test[ {(:<]/ {
      if (tagged) {
        name = $2
        sub(/[^A-Za-z0-9_].*/, "", name)
        print (package == "" ? name : package "." name)
      }
      tagged = 0
    }' | LC_ALL=C sort -u
)

if [ "${#tagged[@]}" -eq 0 ]; then
  echo "::error::No test class under $source carries @Category(Night::class), so these shards have nothing to run and the split is broken."
  exit 1
fi

flags=""
names=""
for i in "${!tagged[@]}"; do
  if [ $((i % total)) -eq $((index - 1)) ]; then
    names="$names ${tagged[$i]}"
    flags="$flags --tests ${tagged[$i]}"
  fi
done

if [ -z "$flags" ]; then
  empty=true
  echo "Shard $index of $total has no class: ${#tagged[@]} Night-category classes do not divide across $total shards."
else
  empty=false
  echo "Shard $index of $total runs:$names"
fi

if [ -n "${GITHUB_OUTPUT:-}" ]; then
  {
    printf 'tests=%s\n' "$flags"
    printf 'empty=%s\n' "$empty"
  } >>"$GITHUB_OUTPUT"
fi
