# InkFrame native engine (`native/`)

C++20 engine core for the Vulkan studio renderer: sparse-tile allocation,
spline stroke evaluation, blend/composite math, selection mask, flood fill with
gap closing, LZ4 tile-delta undo, symmetry, brush-stamp math, and the section-9
extension interfaces (`IComputeNode`, `IToolController`, `ISelectionProvider`,
`IAssistantInferenceBridge`).

## Status: packaged via `:engine-native`, still not the shipping renderer

The shipping Android renderer is still the OpenGL ES engine in `engine-gl/`
(per `AGENTS.md`: "Vulkan is deferred"). This directory is the verified core the
Vulkan renderer will sit on. As of the Phase-2 promotion it **is** a Gradle
module — `:engine-native` (`engine-native/build.gradle.kts`) builds
`libinkframe_engine.so` for `arm64-v8a` through this CMakeLists
(`externalNativeBuild`, NDK + CMake 3.22.1) and the app depends on it, so the
`.so` ships in the AAB and `com.inkframe.vulkan.NativeEngine` is callable
(guarded by `NativeEngine.isAvailable`; on-device round-trips still require
the NDK build in CI to go green). Promotion criteria, in order:

1. Host tests green (`native/engine/tests/host_test.cpp`, 141 checks). ✓
2. NDK build of `libinkframe_engine.so` green on `arm64-v8a` — wired via
   `:engine-native`. ✓ Verified by PR CI (`assembleDebug`, run 51581677338).
3. Vulkan shaders (`native/engine/shaders/`) compiled with glslang/glslc to
   SPIR-V in CI and validated against the GL `composite.frag` dispatch table
   (the ordinal-dispatch parity test in `engine-gl` covers the GL side). ✗ pending CI
4. Surface/swapchain lifecycle (pause/resume, rotation, DeX resize,
   `VK_ERROR_DEVICE_LOST` recovery) proven on a Galaxy Tab S10+/S12 Ultra. ✗ pending device
5. Gradle module + `NativeEngine` wiring. ✓ (this promotion) — flipping the
   *renderer* behind a device-validated flag still waits on steps 2–4.

Until step 4, do not describe the shipped app as Vulkan-based.

## Layout

```
engine/
  include/inkframe/   public C++20 headers (blend, tiles, spline, selection,
                      flood fill, lz4, tile undo, symmetry, brush stamp,
                      interfaces)
  src/                implementations (no Android/JNI dependencies)
  shaders/            Vulkan GLSL 450: blend.comp, brush_stamp.comp,
                      composite.frag — ordinal dispatch mirrors BlendMath.kt
  jni/                JNI bridge (Android only, real core calls)
  tests/host_test.cpp assert-based host tests (runs under g++/ctest)
```

## Build & test (host)

```bash
g++ -std=c++20 -Wall -Wextra -Werror -I native/engine/include \
    native/engine/src/*.cpp native/engine/tests/host_test.cpp \
    -pthread -o /tmp/inkframe_host_test
/tmp/inkframe_host_test   # expect: 141/141 checks passed
```

## Parity contract

Blend ordinals and equations exist in exactly three places and must never drift:
`BlendMath.kt`, `engine-gl` `composite.frag`, and `native/engine` (`blend.cpp`,
`blend.comp`, `composite.frag`). HSL modes use the W3C equations with
0.3/0.59/0.11 luminance and the Pegtop soft-light curve in all three.
