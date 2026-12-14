#!/usr/bin/env bash
# Runs the unit tests, the screenshot check and lint inside the pinned image (docker/gate), so a
# baseline means the same thing on a laptop, on a remote Docker host and in CI.
#
#   scripts/gate.sh          the gate: tests, screenshot check, lint
#   scripts/gate.sh record   re-record the screenshot baselines into app/src/test/snapshots
#
# The source goes in as a tar stream and the results come back with `docker cp`, so nothing is
# bind-mounted and the same script works against a remote Docker host (DOCKER_HOST=ssh://...).
# Only files git tracks, or would track, are sent; the host's build output stays out.
# Failure reports and screenshot comparisons land in build/gate-out.
set -euo pipefail

mode=${1:-gate}
cd "$(git rev-parse --show-toplevel)"

image=swiftcurrent-gate
name=swiftcurrent-gate-$$
out=build/gate-out

case $mode in
  gate)
    # The build cache and a plain test task would hand back old results without comparing the
    # PNGs again (they are not task inputs), so the tests are always rerun.
    gradle_args=(--no-build-cache :app:cleanTestDebugUnitTest test verifyRoborazziDebug lint)
    ;;
  record) gradle_args=(--no-build-cache :app:recordRoborazziDebug) ;;
  *)
    echo "usage: $0 [gate|record]" >&2
    exit 2
    ;;
esac

docker build --platform linux/amd64 -t "$image" docker/gate

cleanup() { docker rm -f "$name" >/dev/null 2>&1 || true; }
trap cleanup EXIT

# Named volumes keep the Gradle and Maven caches (Robolectric downloads its Android jars from
# Maven) and the incremental build state between runs. The source is replaced on every run.
docker create --name "$name" --platform linux/amd64 -i \
  -v swiftcurrent-gate-gradle:/root/.gradle \
  -v swiftcurrent-gate-m2:/root/.m2 \
  -v swiftcurrent-gate-build:/work/build \
  -v swiftcurrent-gate-app-build:/work/app/build \
  -v swiftcurrent-gate-project-gradle:/work/.gradle \
  "$image" \
  bash -c 'tar -x -C /work && scripts/gradle-retry.sh "$@"' bash "${gradle_args[@]}" >/dev/null

rc=0
# COPYFILE_DISABLE stops macOS tar from adding ._* files, which tests would count as sources.
git ls-files -co --exclude-standard -z |
  COPYFILE_DISABLE=1 tar --null -T - -cf - 2>/dev/null |
  docker start -ai "$name" || rc=$?

rm -rf "$out"
mkdir -p "$out"
if [ "$mode" = record ] && [ "$rc" -eq 0 ]; then
  docker cp "$name:/work/app/src/test/snapshots/." app/src/test/snapshots/
fi
if [ "$rc" -ne 0 ]; then
  for p in app/build/outputs/roborazzi app/build/reports/tests app/build/test-results; do
    docker cp "$name:/work/$p" "$out/" 2>/dev/null || true
  done
  echo "Failure reports and screenshot comparisons are in $out" >&2
fi
exit "$rc"
