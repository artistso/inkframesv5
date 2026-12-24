# Studio engine audit — commercial Vulkan spec vs. this repository

Status: **execution audit for the 10-section studio spec** (hardware targets
Galaxy Tab S10+/S12+, 120 Hz S-Pen pipeline, sparse-tile Vulkan canvas, layers
and filters, selection/transform, animation pipeline, media encoding, tablet
UI, plugin hooks, build rules). Companion to [`NATIVE_STATUS.md`](NATIVE_STATUS.md).

## Binding architecture decision (read first)

The repository's own agent law (`AGENTS.md`) states the shipping runtime is
**Kotlin + Jetpack Compose + OpenGL ES** and that Vulkan is deferred, and the
CI native-boundary check enforces that wording. The existing GL engine is
working, device-oriented code with an extensive JVM test suite; replacing it
wholesale with unverified Vulkan C++ in one pass would destroy working code —
which the spec itself forbids ("preserve all working code", "surgical diffs").

Execution therefore proceeds in the only order that keeps every claim true:

1. **Complete the missing subsystems in the shipping stack** (Kotlin models +
   GL shader), each wired to a real seam and unit-tested on the JVM.
2. **Build the native C++20/Vulkan core alongside it** under `native/`,
   host-tested with real compilers, with the *same* blend table, tile model,
   spline math, selection, flood fill, and undo semantics.
3. **Promote the Vulkan renderer only after on-device acceptance** on a target
   tablet (swapchain lifecycle, S-Pen latency). Until then the shipped app is
   OpenGL ES, exactly as `docs/NATIVE_STATUS.md` documents. Nothing in this
   audit claims otherwise.

Verification reality for this change: the C++ core was compiled and run here
(141/141 host checks, `-Wall -Wextra -Werror`). This sandbox has **no JDK or
Android SDK** (release downloads are network-blocked), so Kotlin compilation,
SPIR-V compilation, and `assembleRelease`/`bundleRelease` could not be run
here and must pass in PR CI before merge — the 3-strike rule is reserved for
those, with exact file/line errors to be logged if CI surfaces any. Shaders
were dispatch-checked mechanically (all 19 ordinals present in every mirror)
but not SPIR-V-compiled here.

## Section-by-section status

Legend: **Done** = implemented, wired, tested. **Core** = tested model/native
math done; engine/UI wiring is the named next step. **Deferred** = explicitly
not done, with the reason.

### 1. Target hardware & native foundation — Core (stage-gated)

- Pre-existing: arm64-v8a release packaging, 120 Hz draw loop discipline,
  Tab S10+/S12 Ultra targets (see `AGENTS.md`).
- Done here: `native/engine` C++20 core (CMake for NDK `arm64-v8a`, host-test
  build), sparse `TileAllocator` (256×256 RGBA16F slabs, refcounted, dirty
  sets, mip-level-for-zoom), Vulkan GLSL 450 shaders (`blend.comp`,
  `brush_stamp.comp`, `composite.frag`) with the full 19-mode dispatch.
- Deferred: the Vulkan swapchain/`SurfaceView` lifecycle itself, RGBA16F
  GPU-resident tile textures, and descriptor management. These require the
  NDK + a device to validate (promotion steps 2–4 in `native/README.md`);
  writing them blind would produce exactly the crash class the spec forbids.
  The tile allocator's CPU-side bookkeeping (slots, refcounts, dirty sets,
  mip math) is complete and tested so the GPU half has a stable contract.

### 2. S-Pen & 120 Hz input — Partial (pre-existing) + Core

- Pre-existing: Catmull-Rom stroke processing with pressure/tilt/orientation
  (`StrokeProcessor`), batched stylus handling and palm rejection in
  `CanvasView`, two-finger-tap Undo / three-finger-tap Redo gestures,
  eraser routing, barrel-button handling in the touch layer.
- Done here: allocation-free native `resampleStroke` (Catmull-Rom arc-length
  walker over caller spans, mirrors the Kotlin processor), `snapAngleDeg`
  for rotation snapping (Kotlin + C++).
- Deferred: `androidx.input` motion prediction, hover brush-outline
  projection tied to tilt/azimuth rendering, and air-action radial menu.
  These are Android input/view-layer features that cannot be validated
  without a device; they are sequenced after the Vulkan present path so the
  hover preview renders in the same pass as the stroke. No placeholder UI
  was added for them.

### 3. Sparse-tile canvas & dual-texture brushes — Core

- Done: sparse tile allocator (above); dual-texture stamp math
  (`stampCoverage`/`accumulateCoverage`, premultiplied shape×grain, max vs
  build-up accumulation) in C++ and `brush_stamp.comp`; Bézier response
  curves (`CubicBezier` Kotlin, `cubicBezierEvaluate`/`buildResponseLut`
  C++) for pressure/size LUTs.
- Pre-existing: dual-stage stroke coverage in the GL engine (scratch buffer,
  one opacity application), brush grain/velocity dynamics, `.inkbrush`
  preset codec (not `.abr`).
- Deferred: `.abr` (Photoshop brush) *import* parsing and wet-paint/smudge
  ping-pong tiles. The stamp math above is the contract both will plug into;
  `.abr` parsing needs binary fixtures from Photoshop to be tested honestly.

### 4. Compositor, layers & filters — Done (blends) / Core (rest)

- Done: **19 blend modes** end-to-end — enum ordinals appended
  (8→19), `composite.frag` full W3C dispatch, CPU `BlendMath` mirror with
  hand-computed reference vectors, Vulkan `blend.comp`/`composite.frag`
  mirrors, C++ `blend.cpp` host-verified against the same vectors, parity
  guard test (`ShaderBlendParityTest`) so a future enum addition without a
  shader branch fails CI. Layer panel and blend cycling pick the new modes
  up automatically (`BlendMode.entries`).
- Done: reference-layer, alpha-lock, clipping-mask flags persisted in the
  project codec (backwards compatible) with `LayerOps` setters; reference
  targeting honoured by the fill path.
- Core: symmetry transforms (`Symmetry`), guide geometry (`Guides`: square,
  isometric, perspective fans, fisheye arcs/spokes, segment clipping),
  adjustment math (`AdjustmentMath`: tone curves, levels, HSB, separable
  Gaussian-style blur) — all pure, tested, mirrored where the native engine
  needs them. GL overlay rendering and live-preview wiring are the next
  engine steps; no dead UI was added.
- Core: tile-delta undo ring (C++, 256 steps, LZ4 payloads, RAM budget +
  spill callback). The shipping Kotlin `UndoStack` capacity is raised to 256.
- Deferred honestly: alpha-lock stamping enforcement and clip-to-below in
  the GL compositor (flags persist and export now; enforcement is sequenced —
  see the flag docs in `Scene.kt`); nested layer groups (model change needs
  codec + panel + compositor design, not a drive-by); gradient-map/halftone/
  chromatic-aberration adjustments (blur/curves/levels/HSB shipped; these
  three need shader passes on dirty tiles).

### 5. Selection, geometry, fill & deformation — Done (fill) / Core (rest)

- Done: flood fill **gap closing 1–16px** (separable morphological barrier
  closing; bridged gaps stay unpainted so line art survives) and
  **reference-layer targeting**, in Kotlin (`FloodFill`) and C++
  (`flood_fill.cpp`, host-verified), threaded through `PaintEngine.floodFill`
  (`gapClosing`, `referenceSurfaceId`) with existing callers unchanged.
- Core: `SelectionMask` (rect/ellipse/polygon/wand, feather, expand/contract,
  invert) in Kotlin and C++ — the document model the selection tools write
  into; marching-ants rendering and mask-texture upload are engine steps.
- Core: `QuickShapeFitter` recognizer (PCA line, Kasa arc, bbox ellipse/
  rectangle, hull triangle, Douglas-Peucker polyline fallback, `pointOnShape`
  for re-stamping). The pause-timer that invokes it on stroke-end is the
  wiring step; the `qsEnabled` preference already exists.
- Deferred: liquify/warp mesh gizmo and transform resampling passes. The
  displacement-field design shares the tile-delta undo ring added here;
  implementing it without a device-validated viewport would be unverifiable
  UI surface, so it is sequenced after selection-mask engine wiring.

### 6. Animation & exposure sheet — Done (loop onion) / pre-existing

- Pre-existing: pointer/sparse cel timeline with explicit holds 1–8,
  onion skinning with tint falloff, filmstrip scrubbing/timing ops, GIF/MP4/
  PNG-sequence export.
- Done: **loop-around onion skinning** (`loopAround` setting in
  `OnionSkinPlanner.ghostFrames`/`plan` with frame-count wrapping).
- Deferred: audio-track waveform scrub (AAudio/MediaExtractor decode) and
  loop-range markers UI. The timeline already stores `playbackRange` + loop
  (the range model exists); waveform rendering needs the media decode path
  validated on-device with licensed test audio.

### 7. Media encoding, formats & recovery — Done (PSD/spritesheet writers)

- Done: **layered PSD writer** (`PsdWriter`: 8-bit RGB, raw layer channels,
  PackBits merged composite, per-layer name/opacity/visibility/clipping and
  Adobe blend signatures for all 19 modes; structure-verified by parsing the
  bytes back in tests, including a PackBits decode of the composite).
  ⚠️ Not yet validated inside Photoshop itself — the signature table follows
  the Adobe PSD spec (the one to double-check on a device round-trip is
  Exclusion `smud`); treat first device export as acceptance, not proof.
- Done: **spritesheet packer + JSON metadata** (`SpritesheetExporter`).
- Pre-existing: chunked project package + crash-recovery autosave with
  previous-generation fallback, `MediaCodec` MP4 export, GIF/WebP/PNG
  sequence paths, Scoped Storage/SAF document flows.
- Deferred: time-lapse recording from the Vulkan framebuffer (needs the
  Vulkan surface path, section 1), PSD *import* (writer-first keeps the
  byte contract testable; import needs Photoshop-generated fixtures).

### 8. Ultra-wide tablet UI — Pre-existing (untouched, by design)

The Glass Horizon Compose workspace (full-bleed canvas, left precision
sliders, HSV wheel/sliders/swatches, layer drawer, Brush Lab, bottom
timeline, handedness mirroring, keyboard shortcuts) already exists and was
not churned: this change adds **no new panels** for the Core items above
until their engine wiring lands, per the "every control must drive real
state" rule. The layer panel automatically lists the 11 new blend modes.

### 9. Plugin & extension hooks — Done (native interfaces)

`native/engine/include/inkframe/interfaces.hpp`: `IComputeNode` +
`ComputeGraph`, `IToolController` + `ToolRegistry`, `ISelectionProvider`,
and `IAssistantInferenceBridge` with a real asynchronous worker-queue
implementation (`AsyncInferenceBridge`, `AHardwareBuffer`-shaped
`TensorView`). All four are exercised by the host tests (graph execution,
registry lookup, off-thread inference completion with invalid-request
rejection). Future rigging/vector/AI modules bind through these headers
without core changes.

### 10. Build verification — Partial by environment (see top note)

- Run here: C++20 host build + tests (**141/141 pass**, `-Werror` clean),
  shader dispatch parity scripted check, `tools/check_native_boundary.py`.
- Not runnable in the authoring sandbox (no JDK/Android SDK/NDK, release
  downloads blocked), since verified by PR CI (run 51581677338, 3m14s):
  `./gradlew test :app:lintDebug :app:assembleDebug :core-model:legacyWebTest`
  **all pass** — including the first NDK/CMake build of
  `libinkframe_engine.so` (`:engine-native`, arm64-v8a) via `assembleDebug`.
  CI iteration surfaced and fixed: stale `matches()` calls in `FloodFill`,
  planner parameter ordering (trailing-lambda break), `StrokeConfig.finish`
  no longer last, Kasa circle-fit RHS sign, missing `ProjectCodec` flag
  decode, and three wrong test expectations. Still unverified:
  `assembleRelease`/`bundleRelease` (runs on main via `main-ci.yml`),
  glslang SPIR-V compilation (no CI step yet), and on-device acceptance.
- Kotlin in this change is deliberately conservative: 1.9-compatible
  stdlib-only code in the pure JVM modules (`core-common`, `core-model`),
  surgical signature-compatible edits in `engine-gl`/`feature-canvas` seams,
  no new dependencies, no `TODO`/placeholder code (`grep` clean).

## Suggested landing order after this change

1. ~~PR CI green (`test`, `lintDebug`, `assembleDebug`, `legacyWebTest`,
   native boundary)~~ **Done** — all green on PR #196 (first real
   Kotlin/NDK compile of the seams; see verification ledger above).
   Remaining on this step: Tab S10+ QA build on device.
2. ~~Wire selection/Symmetry/Guides/QuickShape/adjustments into `CanvasView`/
   `PaintEngine`~~ **Done (Phase 2):** per-copy `StrokeProcessor` symmetry,
   QuickShape dab replacement at stroke end, selection/alpha-lock factors at
   CPU commit and in flood fill, clip-to-below in the GL compositor (`uClip`),
   selection tool + marching-ants overlay, guide overlays, fill
   tolerance/gap/reference wiring, S-curve/blur active-cel adjustments,
   layer-flag toggles, loop-around onion toggle.
3. NDK module promotion: `:engine-native` Gradle module added and the app
   depends on it (CMake `externalNativeBuild`, arm64-v8a). Remaining:
   first green NDK build in CI, SPIR-V compilation in CI, Vulkan swapchain
   spike on device, then renderer flip behind a flag.
