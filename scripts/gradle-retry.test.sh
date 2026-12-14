#!/usr/bin/env bash
# Tests for gradle-retry.sh with a fake gradle. Prints ok/FAIL per case and exits non-zero on any failure.
set -euo pipefail

here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
script="$here/gradle-retry.sh"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
fails=0

pass() { echo "ok   $1"; }
fail() { echo "FAIL $1"; fails=$((fails + 1)); }

# fake <message> <failures>: a gradle that prints <message> and fails <failures> times, then succeeds.
fake() {
  : >"$work/calls"
  cat >"$work/gradle" <<FAKE
#!/usr/bin/env bash
echo run >>"$work/calls"
if [ "\$(wc -l <"$work/calls")" -le "$2" ]; then echo "$1"; exit 1; fi
exit 0
FAKE
  chmod +x "$work/gradle"
}

# expect <name> <exit code> <calls>
expect() {
  local rc=0
  GRADLE_RETRY_CMD="$work/gradle" GRADLE_RETRY_PAUSE=0 bash "$script" test >/dev/null 2>&1 || rc=$?
  local calls
  calls=$(wc -l <"$work/calls")
  if [[ $rc -eq $2 && $calls -eq $3 ]]; then pass "$1"; else fail "$1 (rc=$rc calls=$calls, wanted rc=$2 calls=$3)"; fi
}

fake "" 0
expect "a build that passes runs once" 0 1

fake "Plugin [id: 'x'] was not found in any of the following sources:" 1
expect "a plugin that could not be fetched is tried again" 0 2

fake "Could not GET 'https://repo.example/a.pom'. Received status code 503" 2
expect "a dependency that could not be fetched is tried again" 0 3

fake "RenameShellTest > a_granted_permission FAILED" 5
expect "a failing test is not tried again" 1 1

fake "Could not resolve com.example:gone:1.0" 9
expect "a fetch that keeps failing gives up after three runs" 1 3

[[ $fails -eq 0 ]]
