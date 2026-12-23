# InkFrame Studio

**A free, open-source, fully offline native Android drawing and frame-by-frame animation studio.**

InkFrame Studio (`com.inkframe.studio`) is built around **The Glass Horizon** workspace — flattened concave frosted-glass pucks, golden-ratio seashell spirals, chromatic fluid-mesh tap ripples, and an unobstructed canvas with nothing pinned to the bottom edge.

The shipping runtime is **native Kotlin · Jetpack Compose · OpenGL ES 3.0**. Vulkan is deferred. No `INTERNET` permission, no ads, no analytics, no accounts, no WebView, and no browser runtime.

---

## Features

- **Low-latency OpenGL ES drawing engine**
  - Dedicated `EGL14` render thread on `TextureView` with `RENDERMODE_WHEN_DIRTY` (draws only when input or document state changes)
  - 2-triangle quad dab rendering (`GL_TRIANGLES`, 6 verts/dab) for consistent stroke rendering across Adreno, Mali, and Xclipse GPUs at all sizes (1–512 px)
  - Stroke-buffer compositing (`scratch` + `preview` surfaces) using `GL_MAX` blending (uniform coverage, no overlap darkening) and additive accumulation for build-up brushes
  - Deterministic `CpuStrokeRasterizer` commit path with dirty-rect undo/redo snapshots
  - Coalesced 240–480 Hz historical S Pen sample batching (`extendStrokeBatch`) with zero per-frame heap allocations in the draw drain path
  - Single-layer opaque normal fast-path and invisible-layer skipping in `Compositor.flatten`
- **S Pen & touch ergonomics**
  - Physical S Pen eraser routing (`TOOL_TYPE_ERASER`) without switching your active brush
  - Palm rejection: an active S Pen stroke stays locked even if a resting hand touches the glass
  - Simultaneous two-finger pan, pinch-zoom, and 360° canvas rotation
  - Two-finger tap **Undo**, three-finger tap **Redo**
  - ColorDrop fill and long-press/tool eyedropper sampling
- **Glass Horizon workspace**
  - 8 canonical concave frosted-glass pucks (`TOOLS`, `LINE`, `FRAMES`, `LAYERS`, `COLOR`, `ACTIONS`, `GALLERY`, `STUDIO`) arranged along left and right edges — zero title banners or bottom-pinned bars blocking the canvas
  - Golden-ratio logarithmic seashell spiral unfurls with drag-to-detach / drag-back-to-attach persistence, plus spiral scale & rotate tip jewels
  - Zero-latency prismatic chromatic dispersion tap ripples
  - Collapsible, freely draggable floating timeline with loop in/out handles, frame holds (1–8), drag-to-reorder, and duplicate-on-drop
  - HSV Color Studio (hue ring + SV pad + alpha + swatches) and drag-reorder Layer Studio (visibility, lock, opacity, blend, duplicate, merge down, delete)
  - Undoable 2D cel transform gizmo (translate, scale, 360° rotate, flip H/V)
  - Circular canvas mode with GPU mask and inscribed-ellipse stroke clipping
- **Archives & export**
  - Local offline multi-project gallery (save, open, duplicate, delete)
  - `.inkframe` ZIP archive format with quarantine checks (size limits, central-directory check, SHA-256 seal verification, missing-cel rejection)
  - Read-only import of historical JSON `.inkframe` web archives
  - GIF, MP4, and PNG-sequence export through the shared compositor
- **Built-in device proof (`REPORT` pill)**
  - One-tap top-left `REPORT` pill shows live stroke count, last stroke points/dabs/dirty rect, GPU non-zero pixel count, undo/redo depth, touch action counts, frame render time (`frameUs`), engine canvas dimensions, GL renderer/version/errors, and one-tap clipboard copy.

---

## Install (Closed Beta)

InkFrame Studio is currently in **closed beta**. Physical S Pen verification on tablet hardware is ongoing; automated tests do not replace device acceptance.

- **Signed releases:** Download `InkFrame-v<version>-signed.apk` from [GitHub Releases](https://github.com/artistso/inkframesv5/releases) (verify with `SHA256SUMS.txt`).
- **Debug CI builds:** Every push to `main` runs [Main CI](https://github.com/artistso/inkframesv5/actions/workflows/main-ci.yml) and uploads `Inkframe-Tab-S12-Ultra-APK`.

Install via ADB:

```bash
adb install -r InkFrame-v0.5.13-signed.apk
```

### One-tap drawing verification (`REPORT`)

After drawing a stroke on the tablet, tap the top-left `REPORT` pill and check:

- `committed >= 1`
- `pts > 0`
- `nonZeroPx > 0`
- `canUndo = true` (`undoKiB` reports compressed undo RAM)
- `gl = NONE` and `engine = NONE`
- `frameUs` within the 120 Hz budget (`8333 µs`), plus `inputLatencyUs` / `peakLatencyUs`

---

## Gestures

| Gesture | Action |
|---|---|
| S Pen / 1-finger drag | Draw (or erase with S Pen barrel/tail eraser) |
| 2-finger pinch / drag / twist | Simultaneous zoom, pan, and 360° canvas rotation |
| 2-finger tap | Undo (strokes, fills, transforms, and layer add/delete/duplicate/reorder/merge) |
| 3-finger tap | Redo |
| Drag child puck off spiral | Pin independently on screen (persisted) |
| Drag pinned puck near parent | Re-attach to golden spiral |
| Drag color swatch onto canvas | ColorDrop flood fill |
| Drag frame onto `+` slot | Duplicate frame |
| Tap canvas / background | Collapse open spiral |

---

## Target device & SDK

| Setting | Value |
|---|---|
| Primary target | Samsung Galaxy Tab S12 Ultra (Android 17, arm64-v8a, 120 Hz / 8.33 ms budget, S Pen) |
| Current test hardware | Samsung Galaxy Tab S10+ (S Pen) |
| `minSdk` | API 26 (Android 8.0) |
| `compileSdk` / `targetSdk` | API 36 (Android 16) — API 37 deferred until AGP resolves `platforms;android-37.0` |
| Release ABI | `arm64-v8a` only |
| Debug ABI | Multi-ABI (installable on `x86_64` emulators) |

---

## Architecture

```text
app/                Android app entry point (SplashActivity -> MainActivity), signing & Play metadata
core-common/        Platform-free math (ViewportTransform, DirtyRegion, FloodFill, UndoStack)
core-model/         Document model, brushes, timeline ops, .inkframe archives & export planner
engine-gl/          OpenGL ES 3.0 PaintEngine, BrushRenderer, Compositor, CelPixelTransform, telemetry
feature-canvas/     Glass Horizon Compose UI, CanvasView (TextureView+EGL14), studios, recovery & export
feature-layers/     Layer module
web/                Historical Glass Horizon design reference only — not packaged or executed on Android
docs/               Architecture, visual contract (GLASS_HORIZON_VISUAL_CONTRACT.md) & status notes
tools/              Native boundary check, doc-link check, Play release validator & unit tests
.github/workflows/  Main CI, PR checks, native boundary guard & signed tag releases
AGENTS.md           Device profile, native boundary rules & pre-push checks
```

> InkFrame for Android is a native Kotlin / Jetpack Compose / OpenGL ES application. The historical web app is retained only as a Glass Horizon reference and is not packaged or executed by Android.

---

## Performance & energy efficiency

Designed for sustained drawing on tablet batteries within an **8.33 ms (120 Hz)** frame budget:

- **Render-on-demand (`RENDERMODE_WHEN_DIRTY`)**: zero GPU draw frames while the artist is thinking or idle.
- **Zero-allocation draw drain**: `CanvasRenderer` and `PaintEngine` reuse sample batches, dab lists, and compositor `LayerDraw` lists across frames.
- **Incremental `GL_SCISSOR_TEST` wet-stroke preview**: once seeded for the active cel, 120 Hz preview updates blit and composite **only** the newly dirtied dab box rather than the full canvas.
- **Deflate-compressed undo snapshots**: `StrokeSnapshot` packs RGBA8 dirty rectangles with `Deflater.BEST_SPEED` (~10x–40x smaller RAM footprint, sub-ms inflate).
- **Fast-path compositing**: `Compositor.flatten` skips invisible layers (`alpha <= 0.001`) and returns a single opaque normal untinted layer directly without an extra FBO clear or fragment shader pass.
- **Zero post-write GPU→CPU stalls**: `endStroke`, `floodFill`, and `transformSurface` reuse their already-computed buffers for undo history instead of issuing a second `glReadPixels`.
- **VBO buffer orphaning**: `BrushRenderer.stampToScratch` uses `GL_STREAM_DRAW` orphaning to avoid implicit pipeline stalls on tile-based mobile GPUs.
- **Shader-based copies**: preserves shader blits over `glCopyTexSubImage2D` to avoid copy-after-draw bugs on PowerVR/Adreno GLES drivers.

---

## Build & verify

Requires **JDK 17** and Android SDK (`platforms;android-36`, `build-tools;35.0.0`). Set `ANDROID_HOME` or `local.properties` `sdk.dir`.

```bash
./gradlew test
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
./gradlew :core-model:legacyWebTest
python3 tools/check_native_boundary.py
node tools/check-doc-links.mjs
node --test tools/tests/*.test.mjs
node tools/validate-play-release.mjs
```

---

## Inspiration & attribution

InkFrame Studio builds its own clean-room Kotlin / Compose / OpenGL ES codebase while learning from strong open-source creative tools:

- **[ProCraft](https://github.com/bearcraft-studios/procraft)** (Apache-2.0 / MIT) — inspiration for Android tablet GPU hygiene: clearing newly allocated textures on Adreno GLES, preferring shader draws over copy-after-draw on mobile drivers, and planning compressed delta undo snapshots & tile-based layer residency.
- **Krita** & **MyPaint (`libmypaint`)** — long-term brush-engine architecture and dynamics inspiration.
- **OpenToonz** & **Pencil2D** — traditional animation timing, exposure sheets, and onion-skin workflows.
- **AndroidX (`androidx.input` / `androidx.graphics`)** — planned motion prediction and low-latency front-buffered rendering for v0.6.

---

## Status, privacy & license

- **Roadmap:** [`ROADMAP.md`](ROADMAP.md) · **Runtime status:** [`docs/NATIVE_STATUS.md`](docs/NATIVE_STATUS.md) · **Changelog:** [`CHANGELOG.md`](CHANGELOG.md)
- **Visual contract:** [`docs/GLASS_HORIZON_VISUAL_CONTRACT.md`](docs/GLASS_HORIZON_VISUAL_CONTRACT.md)
- **Privacy:** Fully offline. Zero telemetry, zero accounts, zero network permissions. See [`PRIVACY.md`](PRIVACY.md).
- **License:** MIT — see [`LICENSE`](LICENSE).
