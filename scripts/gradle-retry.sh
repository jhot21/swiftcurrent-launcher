#!/usr/bin/env bash
# Runs gradle and runs it again, up to three times in all, only when it failed because a dependency or
# plugin could not be fetched. The gate runs in a container with empty caches, so every CI run downloads
# everything, and one dropped request used to fail a release. A test or lint failure is never retried,
# so a real failure is not hidden by a second run.
#
#   scripts/gradle-retry.sh <gradle arguments>
#
# GRADLE_RETRY_CMD (default ./gradlew) and GRADLE_RETRY_PAUSE (seconds, default 20) exist for the tests.
set -uo pipefail

cmd=${GRADLE_RETRY_CMD:-./gradlew}
pause=${GRADLE_RETRY_PAUSE:-20}
attempts=3
fetch_failure='was not found in any of the following sources|Could not (resolve|GET|HEAD|download) |Read timed out|Connection reset|Remote host terminated|Connection refused|Unable to (connect|tunnel)'

log=$(mktemp)
trap 'rm -f "$log"' EXIT

for ((attempt = 1; attempt <= attempts; attempt++)); do
  "$cmd" --no-daemon "$@" 2>&1 | tee "$log"
  rc=${PIPESTATUS[0]}
  [[ $rc -eq 0 ]] && exit 0
  if [[ $attempt -lt $attempts ]] && grep -qE "$fetch_failure" "$log"; then
    echo "gradle-retry: a download failed (attempt $attempt of $attempts), trying again in ${pause}s" >&2
    sleep "$pause"
  else
    exit "$rc"
  fi
done
