# Contributing

## Building

You need JDK 17 and an Android SDK with platform 37.1. If you use [mise](https://mise.jdx.dev),
`mise.toml` pins JDK 17 and ktlint.

```sh
export ANDROID_HOME=/path/to/android-sdk   # or create local.properties with sdk.dir=...
./gradlew assembleDebug                    # app/build/outputs/apk/debug/
./gradlew test verifyRoborazziDebug        # unit tests and screenshot check
./gradlew lint                             # Android lint
```

With [Task](https://taskfile.dev), `task test` runs ktlint, the tests, the screenshot check and
lint in one go. That is the gate to pass before opening a pull request. The screenshot check runs
in a pinned Linux image (see below), so `task test` needs Docker. Without it, `task test:fast` runs
the unit tests on your machine, and CI runs the full gate on your pull request.

`./gradlew assembleRelease` produces an unsigned APK unless you create a
`keystore.properties` in the project root:

```properties
storeFile=release.keystore
storePassword=…
keyAlias=…
keyPassword=…
```

That file and any keystore are gitignored — never commit them. Published releases are
built from tags; see [releasing.md](releasing.md).

To use the launcher, install the APK and pick Swiftcurrent under
Settings → Apps → Default apps → Home app.

## README screenshots

`task screenshots` regenerates the images in `docs/images/`. It boots the emulator, installs the debug
build and a few empty placeholder apps, **wipes the launcher's data on the emulator**, loads made-up
contacts, calendars and a home layout (`scripts/screenshots/layout.json`), and saves each screen. It needs
`uv` and ImageMagick, and an emulator image with Google Maps, Messages and Chrome. Weather is live, so it
needs network access. Look at the images before committing them.

## Code style

ktlint enforces the style, configured in `.editorconfig` (`task ktlint` to check, `task format` to
fix what it can). Match the surrounding code rather than reformatting files you are only partly
touching.

Comments here explain *why*, not *what* — several parts of this codebase look
wrong until you know the constraint that shaped them (see `docs/ARCHITECTURE.md`).
If you change one of those, update the comment with it.

## Tests

- `app/src/test/` runs on the JVM with `./gradlew test`: plain logic tests, plus Robolectric and
  Compose tests for the UI.
- Screenshot tests compare against the PNGs in `app/src/test/snapshots`, pixel for pixel. Text
  rendering depends on the JDK and the installed fonts, so the baselines are recorded and checked
  only inside the image in `docker/gate` (linux/amd64, because Android's `aapt2` ships only for
  x86-64). `task test` and CI both use it through `scripts/gate.sh`. After an intended design
  change, run `task test:record` and commit only the PNGs that changed on purpose.
- On an Apple Silicon Mac the image runs emulated, which is slow. Point `DOCKER_HOST` at any
  x86-64 Docker host you can reach (for example `ssh://user@host`) and the same task runs there:
  the source is streamed in and the results copied back, so nothing needs to be mounted. When
  Docker is not running, `task` starts colima if it is installed. On failure, the screenshot
  comparisons and test reports are left in `build/gate-out`.
- `app/src/androidTest/` drives the launcher on a device or emulator with UiAutomator
  (`task test-device`, or `./gradlew connectedDebugAndroidTest`). These tests make the app under test
  the home app and are guarded to run on an emulator only, so don't point them at a phone.
- `benchmark/` holds macrobenchmarks (`task bench`); the numbers from an emulator show direction, not feel.

Pull requests run the unit tests, the screenshot check, lint and a debug build
(`.github/workflows/build.yml`).

## License

By contributing you agree your work is licensed under GPL-3.0-or-later, the project's
[LICENSE](../LICENSE). Source files carry no per-file header.
