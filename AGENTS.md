# InkFrame agent notes

InkFrame Studio is a native Android drawing and frame-by-frame animation app. The shipping runtime is Kotlin, Jetpack Compose, and OpenGL ES. Vulkan is deferred.

## Target device

- Samsung Galaxy Tab S12 Ultra
- Android 17
- arm64-v8a
- 120 Hz display, 8.33 ms frame budget
- S Pen

The current checked-in `compileSdk` and `targetSdk` are API 36. API 37 is the device target, but this repository's Android Gradle Plugin 8.5.2 looks up `platforms;android-37`, and the SDK repository publishes API 37 as `platforms;android-37.0`. Do not raise the SDK level until that platform resolves and the required checks pass.

Release builds package `arm64-v8a` only. Debug builds stay multi-ABI so an x86_64 emulator can install them.

## Native boundary

- Ship Kotlin, Compose, and OpenGL ES only.
- `web/` is historical reference. Do not package it, launch it, or add a WebView, JavaScript bridge, or browser runtime.
- Do not add placeholder stubs or mock artwork data in the shipping app.

## Draw loop

The 120 Hz path has an 8.33 ms budget. Do not allocate on the heap inside the draw loop. Reuse buffers and surfaces that already exist for the frame.

## Required checks before every push

Run these on JDK 17:

```bash
./gradlew test
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
./gradlew :core-model:legacyWebTest
python3 tools/check_native_boundary.py
```

## Debug APK

Pull requests run these commands in `.github/workflows/pr-checks.yml`. Pushes to `main` run them in `.github/workflows/main-ci.yml`, then upload `app/build/outputs/apk/debug/*.apk` as the Actions artifact `Inkframe-Tab-S12-Ultra-APK` and assemble one `com.inkframe.studio` release APK. `legacyWebTest` fails the job.
