# InkFrame Studio

InkFrame Studio is a native Android app for drawing and frame-by-frame animation. The Glass Horizon workspace is the artist-facing screen. Projects are stored as `.inkframe` archives.

The shipping stack is Kotlin, Jetpack Compose, and OpenGL ES. Agent notes, including the device profile and the pre-push checks, are in [`AGENTS.md`](AGENTS.md).

## Target device

The current device target is the Samsung Galaxy Tab S12 Ultra:

- Android 17
- arm64-v8a
- 120 Hz display (8.33 ms frame budget)
- S Pen

The checked-in Android SDK level is API 36 (`compileSdk` and `targetSdk`). API 37 is not used yet: Android Gradle Plugin 8.5.2 looks for `platforms;android-37`, and the SDK repository publishes API 37 as `platforms;android-37.0`.

Release builds are limited to `arm64-v8a`. Debug builds are not ABI-filtered, so they can still install on an x86_64 emulator.

## Download the debug APK

Each push to `main` runs [Main CI](https://github.com/artistso/inkframesv5/actions/workflows/main-ci.yml). A successful run uploads the debug APK as the Actions artifact `Inkframe-Tab-S12-Ultra-APK`.

1. Open [Main CI](https://github.com/artistso/inkframesv5/actions/workflows/main-ci.yml) and select a successful run on `main`.
2. Download the `Inkframe-Tab-S12-Ultra-APK` artifact and unzip it.
3. Install the APK on the tablet. With USB debugging enabled:

```bash
adb install -r app-debug.apk
```

The debug APK is a development build, not a production release. Physical S Pen acceptance on the tablet is still required.

## Build and test

Use JDK 17. Point Gradle at the Android SDK with `ANDROID_HOME` or a gitignored `local.properties` `sdk.dir`. The current CI SDK packages are platform API 36 and Build Tools 35.0.0.

Run these before every push:

```bash
./gradlew test
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
./gradlew :core-model:legacyWebTest
python3 tools/check_native_boundary.py
```

The debug APK is written to `app/build/outputs/apk/debug/`.

## What the app does

- Stylus and finger drawing on an OpenGL ES canvas, including physical S Pen eraser routing
- An S Pen stroke stays active if a palm touches the glass; a finger stroke yields when a second finger starts pan or zoom
- A cancelled stroke removes a blank cel that was reserved for that stroke and had no committed pixels
- Layers, onion skin, frame holds from 1 through 8, and playback
- Live drawing, onion skin, and export share one frame compositor
- Local save and open of `.inkframe` archives, plus read-only import of historical JSON `.inkframe` web archives
- Archive open quarantines a file that is oversized, truncated, malformed, missing a referenced cel, or fails a SHA-256 seal check
- GIF, MP4, and PNG-sequence export

## Repository layout

```text
app/                    Android application and packaging
core-common/            Platform-free math and utilities
core-model/             Document model, archives, and export planning
engine-gl/              OpenGL ES paint and compositor
feature-canvas/         Glass Horizon workspace, canvas, recovery, and export
feature-layers/         Layer module
web/                    Historical reference only; not packaged or run
docs/                   Architecture, visual contract, and status notes
.github/workflows/      CI, debug APK, and release workflows
AGENTS.md               Device profile, native boundary, and required checks
```

`web/` is historical reference only. The Android app does not ship a browser runtime, WebView, or JavaScript bridge.

## Status and known gaps

- The native Kotlin, Compose, and OpenGL ES studio is the application on `main`.
- Frame-local layer topology, the shared compositor, and archive quarantine are in place. Issues [#131](https://github.com/artistso/inkframesv5/issues/131) and [#132](https://github.com/artistso/inkframesv5/issues/132) are only partly done: atomic package publication, autosave recovery, and a full sparse-project migration are still open.
- `compileSdk` and `targetSdk` remain 36 until API 37 can be resolved by the Android Gradle Plugin used here.
- Vulkan is deferred.
- Automated tests do not replace S Pen and touch acceptance on the Galaxy Tab S12 Ultra.

## Privacy and license

InkFrame is offline-first. See [`PRIVACY.md`](PRIVACY.md). The source is MIT licensed; see [`LICENSE`](LICENSE).
