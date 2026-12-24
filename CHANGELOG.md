# Changelog

All notable changes to InkFrame Studio are documented here. The format is based on
[Keep a Changelog](https://keepachangelog.com/), and the project aims to follow
semantic versioning once it reaches a public release.

## [Unreleased]

### Added — Studio engine subsystems
- Full 19-mode blend set (adds Linear Burn, Color Dodge, Soft Light, Hard Light, Vivid Light, Exclusion, Hue, Saturation, Color, Luminosity) across the layer panel, the GL compositor shader, the CPU `BlendMath` mirror, and the new native Vulkan compute shader. `Add` is now labelled "Linear Dodge" (same equation, same archive compatibility).
- Flood fill gains gap closing (1–16px) for leaky line art and reference-layer targeting, threaded through `PaintEngine.floodFill` (`gapClosing`, `referenceSurfaceId`).
- Selection mask model (rectangle/ellipse/polygon/wand, feather, expand/contract, invert), symmetry + drawing-guide geometry (mirror/radial, square/isometric/perspective/fisheye), adjustment math (Bézier response curves, tone curves, levels, HSB, Gaussian-style blur), and a QuickShape recognizer (line, arc, ellipse, rectangle, triangle, simplified polyline).
- Layer flags for reference ink layers, alpha lock, and clipping masks — persisted in the project format (older archives decode with defaults) and exported to PSD; reference targeting, alpha-lock, and clip-to-below are all enforced by the live engine (see Phase-2 wiring below).
- Layered PSD export writer (8-bit RGB, raw layer channels, PackBits merged composite, Adobe blend signatures) and a spritesheet packer with JSON metadata.
- Loop-around onion skinning (`loopAround` setting): ghosts wrap around timeline ends.
- Undo history capacity raised from 200 to 256 steps.
- Native C++20 engine core under `native/` (sparse tiles, spline resampling, blend, selection, flood fill, LZ4 block codec, tile-delta undo ring with disk spill hook, Vulkan GLSL shaders, JNI bridge, section-9 extension interfaces) with a 141-check host test suite. Stage-gated: not yet linked into the APK; the shipping renderer remains OpenGL ES until on-device Vulkan acceptance (see `docs/STUDIO_ENGINE_AUDIT.md`).
- Phase-2 live wiring of the studio subsystems: assisted-drawing symmetry (mirror/quad/radial) and QuickShape shape-snapping in the stroke pipeline; a selection tool (rectangle, ellipse, lasso, colour wand) with feather/expand/shrink/invert/clear operations and a marching-ants overlay that constrains strokes, fills, and adjustments; drawing-guide overlays (square, isometric, perspective fan, fisheye); fill tolerance + gap-closing + reference-ink targeting from the Layer Studio; enforced alpha-lock (destination-alpha at stroke/fill commit) and clip-to-below compositing in the GL shader; S-curve and Gaussian-blur adjustments on the active cel; loop-around onion-skin toggle.
- `:engine-native` Gradle module promoting the C++20 core: NDK/CMake `arm64-v8a` build of `libinkframe_engine.so` packaged into the app, with the guarded `com.inkframe.vulkan.NativeEngine` JNI facade (blend count/composite, LZ4 codec, stroke resampling). The OpenGL ES renderer remains the shipping path until on-device Vulkan acceptance.

### Fixed — Canvas and timeline
- Resizing a zoomed or rotated view keeps the same artwork point centred.
- Frame drops cancel outside the destination radius.
- The frame board pages past 120 frames and shows absolute frame numbers.
- Scrubbing the timeline pauses playback.

### Fixed — Playback and onion skin

- Manual seek, drawing, document edits, and backgrounding pause playback.
- Onion ghosts hide during playback and return on pause. The current drawing is never ghosted.

### Fixed — Document history

- Undo and Redo now cover FPS, playback range, loop, canvas shape, and layer rename, lock, visibility, opacity, and blend.
- An opacity slider drag records one undo step.

### Fixed — Artwork safety

- Clear, cut, delete frame, delete layer, and merge now ask before changing artwork.
- Paste and duplicate ask before replacing an authored cel.
- A locked layer keeps its authored cels when a frame is deleted.
- Drawing on a hidden active layer still unhides that layer, matching the current studio.

### Fixed — Saving and recovery

- Autosave keeps the previous recovery archive. If the newest file is unreadable, restore falls back to that prior generation instead of discarding the session.

### Fixed — Drawing
- Circular canvas mode again ignores strokes, fills, colour drops, and eyedropper samples outside the inscribed ellipse.
- The eraser now honours brush opacity when the stroke is committed. Before, a half-opacity eraser removed everything.
- Soft and translucent strokes no longer look too dark until the pen lifts. The live preview (`stroke_preview.frag`) uses the same straight-alpha formula as the committed pixels and includes colour alpha.
- Undoing the first stroke on a held frame also removes the drawing it created, so the held artwork shows again. Undo still wins if it arrives before the UI finish callback installs that cel.
- Undoing and redoing "add layer, then draw" brings the drawing back. The redone layer used to come back empty.
- One failed edit no longer stops all rendering. The render thread recovers, and stops only after three failed frames in a row.

### Fixed — Timeline and layers
- Undo and Redo cover frame insert, remove, duplicate, move, reverse, ping-pong and holds, plus drawing cut, paste, clear and move.
- Copy and cut keep their own pixels. Drawing after a copy used to change what was pasted.
- Locked layers refuse cut, paste, clear, move, duplicate, merge and delete, and say why.
- The canvas no longer shows the previous frame's layers after some edits moved the playhead or selection.
- Playback follows a fixed schedule. 24 fps used 41 ms frames plus render time; now late frames are skipped instead of slowing the animation.

### Fixed — Saving and export
- Autosave runs at least every 20 seconds of nonstop drawing. Each stroke used to restart its 3-second wait without limit. An Undo or Redo with nothing to apply no longer triggers it.
- Failed saves, opens, exports and recoveries show a short notice. These messages were recorded but never displayed.
- Replacing an existing file truncates it first, so a shorter project or video leaves no old bytes at the end.
- Translucent pixels keep their exact colour through save, load and PNG export.
- Images smaller than the canvas load at the top left, not the bottom left. An unreadable drawing is named in `REPORT` instead of vanishing silently.
- MP4 uses the project's paper colour instead of white, labels its colour format, cannot drop frames when the encoder is busy, and gives the last frame its full hold.
- GIF timing no longer drifts. 12 fps used to play about 4% fast.
- GIF soft edges blend with the paper colour instead of turning solid. Flat areas no longer use up the palette, so varied colours are closer to the original.
- Circular projects export as circles. Corners are transparent in GIF and PNG, and black in MP4.

### Changed — Speed, memory and battery
- Layers are recomposited only where a wet stroke changed, and not at all while panning, zooming or rotating.
- Autosave reuses the PNG of every unchanged drawing and no longer compresses PNG data twice.
- Backups on leaving the app copy only changed drawings, stored compressed.
- Undo stores the difference between before and after, and has a 96 MiB budget as well as its 200-step limit.
- Brush shaders and stroke buffers are prepared at startup instead of on the first pen contact.
- GIF colour reduction, GIF compression, video colour conversion and textured-brush commits are faster. Held frames in a PNG sequence are encoded once.
- Long strokes use constant memory for smoothing.

### Changed — Report and documentation
- `REPORT` adds `noChange`, `p95FrameUs` and `p95LatencyUs`, so every attempted stroke has an outcome and one slow frame does not hide typical performance. `undoKiB` now falls when history is dropped.
- `README.md` and `ROADMAP.md` keep the 0.5.14 closed-beta wording, feature list, and milestone direction.

## [0.5.14] — 2026-12-23

### Added & Optimized — Brush Engine V2, Onion Skin Studio & Adaptive Ripples
- **Brush Engine V2 natural media & velocity dynamics**:
  - Added backward-compatible `velocityToSize` (`-1..1`), `grainAmount` (`0..1`), and `wetEdge` (`0..1`) parameters on `Brush`, `BrushAdjustments`, and `BrushPresetCodec` (legacy presets without these fields default to `0f`).
  - Added smoothed stroke-speed tracking in `StrokeProcessor` via `Brush.diameterForDynamics(pressure, speedPxPerMs)` (dip-pen tapering on fast strokes when negative; broadening when positive).
  - Tuned factory defaults: `pencil` (`grainAmount = 0.42f`, `velocityToSize = -0.15f`), `ink` (`velocityToSize = -0.30f`), and `marker` (`grainAmount = 0.12f`, `wetEdge = 0.22f`).
  - Implemented matching canvas-anchored procedural paper grain and watercolor/marker wet-edge rim pooling in both the GPU shader (`brush.vert` / `brush.frag` / `BrushRenderer`) and deterministic CPU commit (`CpuStrokeRasterizer`).
  - Added a `NATURAL MEDIA & DYNAMICS` section with live sliders (`Velocity taper`, `Paper grain`, `Wet edge`) to `GlassBrushLabDialog`.
- **Customizable Onion Skin Studio (`GlassOnionSkinDialog`)**:
  - Added frosted-glass dialog for toggling onion skinning, setting `Frames before` / `Frames after` (0..8), `Near opacity`, `Far opacity`, `Tint strength`, and switching between 4 tint presets (Classic, Studio, Warm, Neutral).
  - Added live `before/after` badge and long-press Studio trigger on the `ONION` puck in `ClosedBetaGlassHorizonScreen`.
- **Adaptive ripple throttling & zero-alloc ripple rendering (`PrismaticGlassEffects`)**:
  - `rememberPrismaticRippleController()` checks `PowerManager.isPowerSaveMode` and `ANIMATOR_DURATION_SCALE == 0f` to automatically pause prismatic ripple ticks under battery saver or reduced-motion settings.
  - Hoisted a reusable `Path` and constant channel arrays inside `PrismaticFluidMeshOverlay` / `drawPrismaticFluidWave` to eliminate per-frame allocations during 120 Hz ripples.

## [0.5.13] — 2026-12-23

### Added & Optimized — Roadmap Advancement (v0.5.x + v0.6 + v0.7 + v0.8 slices)
- **Pointer-ID S Pen ownership across palm touch & lift (`StrokeContact`)**: S Pen tip and physical eraser contacts own their pointer ID (never array index `0`), surviving palm lift-first array shifts and consuming post-lift palm motion so lifting the pen never triggers accidental 2-finger Undo or viewport pan. Preserves `0.0` feather-light pen pressure and captures lift-event endpoints.
- **Held-cel preservation & lift-time save staging (`StudioState.prepareStroke` / `prepareSave`)**: Wet strokes and fills stage into live render previews and publish to the document only when pixels actually change. Cancelled strokes, erasers on blank paper, and unchanged fills preserve held frame exposures without leaking blank cels or consuming Redo.
- **Incremental `GL_SCISSOR_TEST` wet-stroke preview compositing**: Once a stroke seeds `preview`, subsequent 120 Hz frames update only the newly dirtied dab box (`incrementalPreviewDirty`) via `glScissor` in `BrushRenderer.blit` and `compositeScratchToCel`, cutting mobile tile-GPU fillrate during fast drawing.
- **Zero post-write `glReadPixels` stalls on stroke/fill commit**: `PaintEngine.endStroke` and `PaintEngine.floodFill` skip no-effect commits and reuse the already-computed pixel buffers for undo history instead of stalling the GPU with a second readback.
- **Input-to-photon latency & compressed undo telemetry**: `CanvasRenderer` and `DrawingTelemetry` track `inputLatencyUs`, `peakLatencyUs`, and `undoKiB` directly inside the one-tap `REPORT` readout.
- **Deflate-compressed undo snapshots (`StrokeSnapshot`)**: Compresses dirty-rect RGBA8 undo snapshots with `Deflater.BEST_SPEED` (inspired by `bearcraft-studios/procraft` `canvas_history.rs`), reducing typical stroke undo RAM usage by ~10x–40x with bit-exact round-trip inflation.
- **Atomic single-step structural layer Undo/Redo (`CompositeCommand`)**: `addLayer`, `deleteLayer`, `duplicateLayer`, `moveLayerUp/Down/To`, and multi-frame `mergeLayerDown` (pixels + layer list together) share the unified Undo/Redo timeline.
- **Navigation guards**: Guarded coincident current pinch fingers in `ViewportTransform.applyGesture` against zero-scale `NaN`s and gated two-finger pan on `MultiFingerTapDetector.canContinuePan` beyond touch slop.

## [0.5.12] — 2026-12-22

### Performance, Energy Efficiency & GPU Hygiene
- Hoisted reusable `coalescedSamples` (`CanvasRenderer`), `batchDabs`, and `frameDraws` (`PaintEngine`) lists to eliminate per-frame heap allocations in the 120 Hz draw loop.
- Added wet-stroke `strokeDirtyVersion` / `previewDirtyVersion` caching so unchanged pan/zoom/UI redraws skip redundant full-canvas preview blits.
- Added `Compositor.flatten` fast-paths skipping invisible layers (`alpha <= 0.001`) and returning a single opaque normal untinted layer directly without an extra FBO clear/shader pass.
- Switched `BrushRenderer.stampToScratch` to `GL_STREAM_DRAW` buffer orphaning to reduce mobile TBDR pipeline stalls and removed a redundant `FloatArray` copy in `Compositor.init`.
- Eliminated the redundant second full-canvas `glReadPixels` in `PaintEngine.transformSurface` by rewinding and reusing the transformed buffer for undo history.
- Explicitly cleared freshly allocated `accumA`, `accumB`, `strokeScratch`, and `strokePreview` surfaces (Adreno GLES stale-texture hygiene inspired by `bearcraft-studios/procraft`).

### Fixed & Guarded
- Restored `StudioState.prepareActiveCel()` / `PreparedActiveCel.rollback()` (accidentally dropped in `v0.5.11`, which broke `StudioStatePlaybackTest` in Main CI and Signed Android Release). Cancelled strokes cleanly roll back newly reserved blank cels while never removing existing artwork.
- Added defense-in-depth `surfaceId < 0L` guards in `PaintEngine` (`beginStroke`, `floodFill`, `transformSurface`, `mergeSurfaceOnto`, `composeAndPresent`).
- Fixed `tools/validate-play-release.mjs` failures by adding explicit `fully offline` wording to `PRIVACY.md` and syncing `web/metadata.json` (`0.5.12`, `targetSdk 36`).

### Documentation
- Rewrote `README.md` with features, one-tap `REPORT` verification path, gestures table, module architecture, energy-efficiency design, build commands, and open-source attribution (`bearcraft-studios/procraft`, Krita, MyPaint, OpenToonz, Pencil2D).
- Restructured `ROADMAP.md` into milestones `v0.5.x` through `v1.0` plus the beta campaign track with explicit acceptance criteria.
- Updated `docs/NATIVE_STATUS.md` review date and version line.

### Native Android — Glass Horizon studio polish
- The closed-beta workspace uses measured Tab S12 Ultra landscape geometry: 20sp `INKFRAME` title, 48dp command pills, 58dp primary nodes, and a status HUD for the active tool, layer, opacity, blend mode, hold, and canvas shape.
- Command nodes follow the closed-beta left/right/bottom layout so they stay off the OpenGL stage. The scrub rail sits below the frame by default.
- Circular canvas mode keeps the GPU present mask, rejects strokes outside the inscribed ellipse, clips export readback, and round-trips through native archives and web-archive import.

### Native Android — Tab S12 Ultra debug APK and stylus ownership
- Pushes to main publish the debug APK as the Actions artifact `Inkframe-Tab-S12-Ultra-APK`.
- An S Pen or eraser stroke stays active when a palm touches the glass. A cancelled stroke rolls back a blank cel that was reserved for that stroke.
- Release builds package arm64-v8a only. Debug builds remain installable on an x86_64 emulator.
- compileSdk and targetSdk stay at API 36 because Android Gradle Plugin 8.5.2 looks for `platforms;android-37`, while the SDK publishes API 37 as `platforms;android-37.0`.

### Native Android — frame-local compositor and archive quarantine
- Live drawing, onion skin, and export all composite each frame from that frame's own layer stack. Visibility, opacity, and supported blend modes come from the stack; an unsupported blend fails closed.
- Imported archives are checked for size, structure, ZIP damage, and SHA-256 checksums before they can replace the open project. A bad archive is quarantined and the current project stays put.
- Native ZIP import also requires a complete central directory, bounds decompressed entry size, decodes the project document, and rejects an archive whose referenced cel images are missing.

## [0.5.10] — 2026-12-15

### Fixed — Drawing Pipeline, Touch Architecture & Verification
- Moved canvas touch capture onto a dedicated sibling Compose `pointerInteropFilter` overlay scoped strictly to the paper surface (`GlassHorizonStage`), with `CanvasView` configured as an opaque pure render host (`onTouchEvent = false`, `EGL_WINDOW_BIT`), eliminating `AndroidViewHolder` touch contention and spurious `ACTION_CANCEL` drops.
- Replaced `GL_POINTS` (`gl_PointSize` / `gl_PointCoord`) dab rendering in `BrushRenderer`, `brush.vert`, and `brush.frag` with 2-triangle quad geometry (`GL_TRIANGLES`, 6 vertices per dab) for identical rendering across Adreno, Mali, and Xclipse GPUs at all brush sizes (`1..512 px`).
- Added thread-safe `@Volatile` render snapshots (`drawSpecsSnapshot`, `backgroundColorSnapshot`) on `StudioState` so `GlRenderThread` never reads Compose `SnapshotState` off-thread.
- Unbound `GL_TEXTURE1` and `GL_TEXTURE0` after `Compositor.flatten` and captured any `Throwable` / `glGetError()` into `DrawingTelemetry`.
- Added `DrawingTelemetry` + one-tap `REPORT` pill in the top bar opening `GlassReportDialog` with live stroke count, last stroke points/dabs/dirtyRect/GPU non-zero pixel count, undo/redo depth, touch action counts, view→canvas coordinates, GL renderer/version/errors, and one-tap clipboard copy.

### Added — Scale, Rotation, Drag-and-Drop, Concave Pucks, Golden Spirals & Prismatic Fluid Mesh
- Enabled simultaneous two-finger pan, pinch-zoom, and free 360° canvas rotation (`ViewportTransform.applyGesture`), plus a top-bezel `↻ ROTATE` drag handle, `ROT 0°` snap pill, and ±15° / 0° actions.
- Redesigned primary and child controls as flattened, concave, see-through frosted-glass pucks (`concaveFrostedPuck`) with persistent uppercase labels on every control.
- Replaced radial arcs with true golden-ratio logarithmic seashell spirals (`GoldenSpiralMath`) and continuous chromatic spiral spline connectors; every child feature puck can be dragged off its spiral to pin independently on screen or dragged back near its parent puck to re-attach (persisted in `SharedPreferences`).
- Added zero-latency prismatic fluid-mesh chromatic dispersion tap ripples (`PrismaticGlassEffects`) across pills, concave pucks, handles, and timeline controls.
- Added perimeter frame board drag-to-reorder (`TimelineOps.moveFrame`).
- Removed bottom-pinned timeline rail, bottom-pinned puck row, right-edge pinned overlay, and interrupting pop-up status banners (`ClosedBetaHint`); replaced the bottom rail with a collapsible, freely draggable `FloatingGlassTimeline` strip.

## [0.5.3] — 2026-12-14

### Fixed — Critical OpenGL FBO Clear Bug Wiping Drawn Strokes
- Fixed `CanvasRenderer.onDrawFrame` calling `glClear(GL_COLOR_BUFFER_BIT)` immediately after `drainEvents(e)` without re-binding default framebuffer `0`, which wiped the still-bound offscreen stroke `scratch` or committed `cel` FBO to opaque paper color on every draw frame (making live strokes, committed strokes, and flood fills invisible).
- Explicitly unbound `GL_FRAMEBUFFER` back to `0` at the end of `GlSurface.clear`, `GlSurface.readPixels`, `BrushRenderer.stampToScratch`, `BrushRenderer.compositeScratchToCel`, `BrushRenderer.blit`, and `Compositor.flatten` so offscreen FBOs are never left dangling bound.

## [0.5.2] — 2026-12-14

### Fixed — Single-Finger & Stylus Drawing + Auto-Fit Viewport
- Removed the redundant outer `pointerInteropFilter` on `AndroidView` in `GlassHorizonStage` that caused Compose to dispatch `ACTION_CANCEL` into `CanvasView.onTouchEvent` immediately after `ACTION_DOWN`, canceling single-finger/stylus strokes before the first dab could commit.
- Auto-fitted the canvas viewport in `CanvasView.onSurfaceTextureAvailable` and `onSurfaceTextureSizeChanged` and re-fitted on stage resize handle drags so the paper starts centered and fills the stage cleanly without needing to tap `FIT`.
- Unbound `GL_FRAMEBUFFER` and selected `GL_TEXTURE0` before `glTexSubImage2D` in `GlSurface.writePixels` for driver safety across Android GPUs.

## [0.5.1] — 2026-12-14

### Fixed — Canvas Drawing, Pinch-Zoom & Multi-Touch
- Replaced `GLSurfaceView` (`SurfaceView` + `setZOrderOnTop(true)`) with a `TextureView` + dedicated `EGL14` OpenGL ES 3.0 render thread in `CanvasView`, fixing broken touch/stylus drawing, Z-order clipping, and circular mask rendering on Android tablets and phones.
- Wired Compose `pointerInteropFilter` directly to `CanvasView.handleCanvasMotionEvent` with deduplication so single-finger/stylus strokes, two-finger pan + pinch-zoom, and two/three-finger Undo/Redo work reliably without breaking overlapping Compose controls.
- Added `PaintEngine.cancelStroke()` so landing a second finger for pinch-zoom or Undo cleanly cancels any accidental wet dot before committing.
- Updated `present.frag` with a dark plum stage matte, crisp rose paper-edge rim, and GPU `uIsCircular` circular canvas clipping so pan and zoom are unmistakably visible even on blank paper.

### Changed — v0.4.0 Glass Horizon UI Parity
- Upgraded the 6 primary Glass Horizon nodes into draggable 58dp circular glass orbs with custom thin white vector glyphs (`GlassHorizonIcons`), persistent saved positions (`SharedPreferences`), Reset UI, edge-aware golden-ratio fan-outs, luminous dashed connector wires, and long-press Brush Lab access on brush orbs.
- Added 4 corner scale handles and 4 side reshape handles (`StageResizeHandles`) around the floating stage.
- Rebuilt the bottom scrubber (`ClosedBetaScrubRail`) as the v0.4.0 proportional film-rail scrubber with previous/play/next buttons, held-frame segments, draggable glowing playhead knob, add-frame button, and frame counter.
- Added a circular `CollapseAllOrb` at bottom-right and defaulted startup to all orbs collapsed for an unobstructed canvas.

## [0.5.0] — 2026-12-14

### Native Android — Glass Horizon consolidation & Play Store feature parity
- Cleaned ~27 MB of stray repository root artifacts, retired one-off migration workflows and legacy web injection scripts, and deleted 2,711 lines of unreferenced Compose screens (`GlassHorizonScreen`, `StudioScreen`).
- Modularized `ClosedBetaGlassHorizonScreen` into `GlassHorizonPalette`, `GlassHorizonChrome`, and `GlassHorizonStage`, and wired the top `Brush Lab` pill and gallery `NEW` action to their native dialogs.
- Added offline multi-project gallery (`LocalProjectGallery` + `GlassProjectGalleryDialog`) with save, open, duplicate, and delete, plus frosted `GlassAboutDialog` and `GlassQuickHelpDialog` overlays.
- Added Zen canvas-expanded mode, Collapse-All control, and 120-frame capacity badge on the perimeter frame board.
- Added multi-frame timing operations (`Twos`, `Reverse`, `Ping-Pong`) in `TimelineOps` and the top `TIMING` drawer.
- Added two-finger tap Undo and three-finger tap Redo canvas gestures via `MultiFingerTapDetector`.
- Added stylus tilt and orientation dynamics in `StrokeProcessor` and `CanvasView`.
- Added persistent named Brush Lab presets (`BrushPresetCodec`) and persisted Circular Canvas mode (`CanvasSpec.isCircular`) with elliptical perimeter frame orbit.
- Updated Google Play Store listing metadata (`app/src/main/play/listings/en-US/full-description.txt`) to reflect the native Kotlin/Compose/OpenGL ES runtime.

### Native Android — frame-local web archive import
- Opening a historical JSON `.inkframe` archive keeps each frame's own layer stack. A layer continues only when the same slot still has the same name, visibility, opacity, and blend; otherwise it becomes its own track and does not hold another frame's pixels.
- Blends with no native compositor equivalent fail closed instead of being flattened. Circle canvases are reported and stay rectangular.
- The closed-beta workspace shows the title `INKFRAME` / `THE GLASS HORIZON`, and the Layers node can cycle blend mode.

### Native Android — timeline redraws and studio commands
- Frame seek and frame insert on the Glass Horizon boards now request one OpenGL redraw per action, including the perimeter board and the scrub rail.
- The closed-beta command cluster uses TIMING holds (1–8), ALL RINGS / THIS RING, and drag scrubbing. Scrub hits follow the slots on screen, including the blank tail, so a marker selects the frame it shows.
- Layer opacity steps through 100/75/50/25, the size control restores the current brush preset, and REPORT copies an offline studio summary to the clipboard.
- Restored the historical `.inkframe` archive and session fixtures so the compatibility tests decode real PNG pixels again, and fixed the archive test helper that was emitting stray JSON quotes.
- JVM modules pin Java bytecode to 17 so the project compiles on JDK 21 as well as the CI JDK 17.

### Native Android — physical S Pen eraser
- Routed Android `TOOL_TYPE_ERASER` contacts through the native eraser brush without changing the artist's selected brush.
- Added explicit eraser contact/commit QA status and unit tests for stylus-tip, eraser, and finger tool selection.

### Native Android — bounded radial docking
- Preserved movable Glass Horizon primary nodes while constraining each to its left, right, or lower command zone.
- Prevented node bodies from covering the drawing stage or leaving the visible workspace.
- Added a Studio `Reset UI` action and unit-tested docking geometry across command zones.

### Native Android — crash-safe project recovery
- Added a debounced local `.inkframe` autosave that captures the complete structural document and cel pixels after native artwork or timeline changes.
- Recovery writes use Android `AtomicFile`, coalesce edits while a large archive is being encoded, and flush when the studio pauses.
- The first native canvas restores a valid recovery archive automatically; malformed archives are quarantined instead of repeatedly breaking startup.

## [0.1.2] - 2026-07-07

### Brush engine — stabilizer overhaul
- **Replaced the simple EMA StreamLine with a velocity-adaptive rope + directional-bias stabilizer.** Fast strokes reduce smoothing so the line stays 1:1; slow strokes use the full per-brush Stabilize amount. Perpendicular jitter is suppressed more than forward progress, and sub-pixel noise is gated so the stroke no longer "breathes" while holding still.
- **Pressure smoothing is now stabilizer-aware.** Higher Stabilize values also damp pressure jitter, but never enough to feel late.
- **Predicted-stroke overlay is now tunable per brush.** A new **Predict** slider in Brush Lab controls overlay opacity; the overlay fades along the predicted segment so it reads as "future ink" rather than a full stroke.
- **Retuned default brush profiles** for ink (0.05 stabilize), pencil (0.22), marker (0.28), watercolor (0.45), frost (0.32), smudge (0.16), glow/neon (0.18–0.22), star (0.10), and eraser (0.12).
- Added `docs/BRUSH_ENGINE_ROADMAP.md` documenting research from Procreate, Photoshop, Clip Studio Paint, Krita, Fresco, Infinite Painter, and Rebelle.

## [0.1.1] - 2026-07-07

### Release pipeline — debug APK is the canonical release
- **Promoted the debug APK to the primary release artifact.** `.github/workflows/release.yml` now builds `./gradlew :app:assembleDebug` and publishes `InkFrame-vX.Y.Z-debug.apk` to GitHub Releases. The release body is pulled from `RELEASE_NOTES.md`.
- **Removed the `.debug` application ID suffix** from the debug build type in `app/build.gradle.kts` so the released APK uses the canonical package name `com.inkframe.studio`.
- **Added the missing `.github/workflows/agent-build.yml`** workflow referenced by the Agent Mode docs (`./inkframe-cli gh-ci`). It supports `apk`, `web`, `test`, and `all` tasks via `workflow_dispatch`.
- **Retired the default Play/AAB path** from the main release workflow. The `release` build type and signing config remain in `app/build.gradle.kts` for optional future Play Store use, but the standard GitHub Release is now the debug APK only.

### Web build — tablet, stylus, brush texture, and gallery perf
- **Tablet-first coarse-pointer polish.** Touch devices get larger orbs, kid buttons, rail controls, slider thumbs, project buttons, and a wider Brush Lab without changing desktop density.
- **Readable text mode + typography pass.** Actions ▸ Text toggles high-contrast label capsules, stronger shadows, heavier weights, and brighter secondary text for glare/low-vision tablet use; the base UI font stack, label weights, letter spacing, button padding, touch targets, and input heights were tuned for better tablet readability.
- **Frost glass brush.** A new frosted-glass brush paints a milky translucent body, icy rim highlights, tint wash, and crystalline scratch texture; Brush Lab texture controls how heavy the ice grain feels.
- **Smudge / blur brush.** A new Smudge brush pulls active-layer pixels along the stroke direction with a soft circular nib; opacity controls strength and Texture adds blur/grain for a glassy smear.
- **Pen brush overhaul.** Ink/pen defaults now target low-latency 1:1 tablet feel: no entry/exit pooling, a true pressure hairline, tighter dab spacing, longer clean tapers, lower stabilization, and a pressure curve tuned to avoid start/end blobs. Brush Lab adds **Min size** and **Stabilize** sliders, and existing installs migrate old ink pooling settings once.
- **Timeline power pass.** The frame List branch now shows live thumbnails, supports long-press multi-select, highlights selected ranges on the physical rail/perimeter board, and adds batch actions for duplicate sequence, delete, clear, reverse, ping-pong loop generation, insert +4 blanks, hold +/−, on-twos, selected/loop GIF + video export, select all, and clear selection.
- **Monopoly-board perimeter timeline.** A new frame board wraps around the canvas outside edge, scales with canvas zoom, shows existing frames plus placeholder slots, supports drag-to-select ranges around the board, displays a live frame-cap badge, lets users tap placeholders to add frames, and enforces a hard 120-frame cap to protect tablet memory.
- **Layer merge/flatten tools.** Layers now includes **Merge** (active layer composited down into the layer below using opacity/blend mode) and **Flat** (flatten all visible layers into one transparent layer), both undoable with structural snapshots.
- **Onion skin control upgrade.** Actions now exposes onion depth, ghost opacity, tint strength, past/future tint colour pickers, and an active-layer-only onion mode, with settings persisted across launches.
- **Quick Help overlay.** Actions ▸ Help opens an in-app tablet manual covering backup/archive safety, Brush Lab, stylus/barrel modes, timeline multi-select/export, layers, and gestures, with direct Backup archive and Projects shortcuts.
- **Brush texture control.** Brush Lab now has a **Texture** slider that gates pigment through the paper-grain field. Pencil/marker/watercolor/frost ship with toothy defaults; neon/star/glow stay smooth.
- **Portable brush profiles.** Brush Lab can export/import `.inkbrush` profile JSON for the current brush, making custom brush settings easy to back up and share.
- **Custom brush library.** Brush Lab now has a per-brush saved preset list: save named presets, tap **Use** to apply them, export a saved preset, or delete old experiments. Imported `.inkbrush` files are added to the library automatically.
- **Named project templates.** Gallery ▸ Manage now offers one-tap starters: Classic sketch, HD animation, Square social, Phone vertical, Pixel art, and Neon loop, with sensible canvas sizes, frame counts, FPS, and paper colours.
- **Template previews + custom starter.** Template cards now show aspect/paper/frame-count preview chips, and the same panel includes a custom width/height/frame-count/FPS/paper creator for tablet-first setup.
- **Project duplication quality.** Gallery rows now support normal Duplicate, **Scale copy** (prompts for a new width×height and scales every layer/frame), and **Clear** (wipes artwork while keeping the project slot/settings). Gallery-full messages now point users toward exporting/deleting instead of silently failing.
- **First-launch Start overlay.** If no local recovery snapshot is restored, InkFrame now opens with a tablet-friendly template picker directly over the canvas, plus Blank canvas, Import archive, Project manager, Skip, and Don’t show again actions.
- **Start-screen archive import.** Returning users on a new browser/device can now restore a `.inkframe` archive directly from the Start overlay before creating anything.
- **Studio release/about panel.** The Studio overlay now shows version/runtime/license/privacy/release-smoke notes plus direct Backup archive, Projects, and Start screen actions.
- **Release helper docs.** Added `RELEASE_CHECKLIST.md` for tablet/APK smoke testing and generated `RELEASE_NOTES.md` for tester-facing release summaries.
- **Release-notes generator.** `tools/update-release-notes.mjs` rebuilds `RELEASE_NOTES.md` from `CHANGELOG.md` `[Unreleased]` + `web/metadata.json`, and CI checks the file is current.
- **Release tag helper.** `tools/prepare-release.mjs` verifies clean/synced git state, metadata/release notes alignment, tag availability, then prints the exact `git tag -a vX.Y.Z` and `git push origin main vX.Y.Z` commands.
- **Version bump helper.** `tools/bump-version.mjs` updates `web/metadata.json` + `web/package.json`, refreshes generated release notes, and runs the cheap metadata/release checks in one command.
- **Single-source version metadata.** `web/metadata.json` now drives the in-app Studio version/package/SDK display and the Android Gradle `versionName`/SDK values; CI runs a no-dependency version smoke check to prevent drift.
- **Stylus diagnostics panel.** Actions ▸ Pen opens a live readout for pointer type, pressure, barrel buttons, tilt, altitude/azimuth, contact patch, canvas coordinates, and stylus-only mode.
- **Barrel-button mode control.** Actions now has a barrel/side-button cycle: **Pick** samples colour, **Erase** temporarily borrows the eraser brush for that stroke, and **Off** swallows accidental side-button input.
- **Cached gallery thumbnails.** Gallery/project-browser thumbnails now reuse a signature cache keyed by project/frame/layer versions, avoiding needless recompositing while browsing projects.
- **Export memory polish.** GIF export now streams one flattened frame at a time to the worker/inline encoder, reuses one flattening canvas, and warns before very large tablet exports; video export now stops capture tracks on recorder setup failure.
- **Archive performance polish.** `.inkframe` archive import/export encodes and restores layers asynchronously with progress text, yielding between layers so the project browser stays responsive on tablets.

### Release readiness — Play target SDK, exports, and legal docs
- **Target SDK bump to Android 15 / API 35.** `compileSdk` and `targetSdk` now target API 35, and CI installs the matching platform/build-tools before assembling APK/AAB artifacts.
- **Android WebView export bridge.** Blob-based GIF/video exports now pass through a small `InkFrameAndroidBridge` instead of handing `blob:` URLs to `DownloadManager` (which cannot fetch renderer-local blobs). Browser exports still use the normal `<a download>` path.
- **MIME-aware MediaStore saving.** PNG/GIF/WebP/JPEG exports save to `Pictures/InkFrame`; MP4/WebM exports save to `Movies/InkFrame`; future non-media exports route to Downloads.
- **Added `LICENSE` and `PRIVACY.md`.** README now points to the MIT License and offline/privacy notes for Play Store data-safety preparation.

### Web build — project browser, archives, and local recovery UI
- **Gallery ▸ Manage** opens a frosted project browser with thumbnails, editable project names, frame/size/fps stats, switch, duplicate, delete, and new-canvas actions.
- **InkFrame archive export/import** from the project browser saves the whole gallery as a portable `.inkframe` JSON package with PNG-encoded layers, then restores it on another browser/device without needing an account or cloud service.
- **Autosave health controls** show the last local recovery-save time, expose a manual **Save now**, and let the user clear the recovery copy without deleting the projects currently open on screen.
- `web/autosave.js` `flushNow()` now returns the underlying save promise so UI can update after a manual save completes.

### Web build — brush engine part 2 (stroke feel)
Three long-planned improvements plus two safety nets.

* **Velocity-adaptive spacing.** Dab step distance now shrinks up to 40 %
  as stroke speed rises so fast curves at large brush sizes stay
  continuous instead of beading. Applied to both `seg` and `segCR`.
* **Per-brush pressure Response curve.** New Brush Lab slider (-100 to
  +100): -1 = exponential (light presses stay hairline, deep presses
  flare -- charcoal / wet nib), 0 = linear, +1 = smoothstep S-curve
  (accentuates the mid-pressure band). Shipped defaults: pencil -0.3,
  ink +0.15, watercolour -0.5, everything else 0.
* **Predicted stroke overlay.** A second transparent `<canvas>` above
  the drawing canvas gets a fast light-ink trail from the last confirmed
  StreamLine sample to the raw pen tip on every pointermove (plus any
  `getPredictedEvents()` samples the platform offers). Wiped on pen-up.
  Reads as "ink lives at my tip" even with heavy smoothing.

### Web build — resilient boot (workspace preview never pink-screens)
* Both sibling-module bindings (`InkFrameBrushMath`, `InkFrameAutosave`)
  now have inline fallbacks. If either script fails to load (workspace
  iframe with `sandbox=allow-scripts` but no network, offline serving,
  file protocol quirks), the app still boots into a fully-usable
  session. Persistence just becomes a no-op in that environment.
* New `web/tests/boot-smoke.mjs` -- jsdom-based CI check that catches
  the "syntax-clean but throws at runtime" bug class that hid the
  const-reassignment landmine for weeks. Wired into Android CI as a
  new `web-smoke` job that gates the APK build.

### Web build — stroke terminals (no more blob-at-start / blob-at-end)
Real diagnosis of five separate causes shipping a "digital-feeling" stroke,
each fixed at the smallest possible layer:

* **Pressure seat-in** (4-sample window). Cheap styli and capacitive touch
  report a default pressure of 0.5 on the very first sample, which stamped
  the entry dab at half nib width no matter your actual touch. Now the
  smoothed pressure starts at a hairline (0.15 blended 60/40 with the
  raw reading) and ramps to real pressure over PSEAT_N samples via a
  variable-strength ease.
* **Removed the double-dab on pen-down.** The old code stamped fctx AND
  ctx at the same (x, y) with the same pressure -- literally two dabs of
  ink at one point. Now the entry dab is single-stamped.
* **Entry dab honours the taper-in envelope** (reveal = 0 when taperIn > 0)
  so the stroke actually starts from nothing instead of stamping a
  full-width dab and then fading in the *next* few dabs on top of it.
* **`inkPool()` is gated on the new `entryPool` pref**, off by default
  for every brush except ink (which ships at 0.35). Ink-brush users
  keep their calligraphic entry pool; sketch brushes stop pooling.
* **Fixed the flick-taper spacing.** The old exit taper laid dabs at
  `size * 0.35 * t * 3` which left them 3x too far apart -- a visible
  hook at the end. New spacing matches the brush's own dab spacing
  (`_bpS`) so it reads as a continuous taper.

### Web build — full user control over terminals (Brush Lab expansion)
Four new per-brush prefs, each with a slider in the Brush Lab and each
persisted through the existing prefs layer:

* **Taper in** (px, 0..60) -- length of the entry taper. 0 = start at
  full width. Replaces the old hardcoded 22 px REVEAL_LEN constant.
* **Taper out** (px, 0..60) -- length of the exit taper on a fast lift.
* **Entry pool** (0..100 %) -- how much ink to pool on pen-down. Only
  meaningful for the ink brush; the row greys out on other brushes so
  the UI doesn't lie about what will happen.
* **Exit pool** (0..100 %) -- how much ink to pool on a slow lift.

Shipped-defaults per brush live in a new `DEFAULT_PROFILE` table so a
fresh install picks values that make sense per brush (ink calligraphic,
pencil light-tapered, watercolour long-entry, glow/eraser flat).
Reset restores from that same table (was previously restoring only
size/op/hard/spacing/jitter and losing the taper knobs).

Live preview strip in the Brush Lab now paints the terminal envelopes
too -- so you see the entry pool / taper-in / taper-out / exit pool
without leaving the panel.

### Repo / marketing
- **New README** — hero image, animated demo GIF, honest feature list, layout
  guide, contribution instructions. Replaces the tiny stub that described
  InkFrame as "a lightweight companion for quick testing" from before the
  WebView shell became the primary shipping surface.
- **`media/hero.png`** — 16:9 cinematic shot of the Glass Horizon interface.
- **`media/demo.gif`** — 6-frame leaping-cat loop encoded by our own
  `web/gif-encoder.js` (from the four `demo_f*.png` keyframes). Doubles as
  proof that the exporter shipped in the app works end-to-end.
- **`media/README.md`** — regeneration recipe for the demo GIF.

### Web build — module extraction (TS-migration prep)
- **`web/autosave.js`** (250 lines) — full IndexedDB persistence layer,
  extracted from index.html. Zero globals; env-injected. Payload v1/v2
  behaviour bit-identical to before.
- **`web/brush-math.js`** (123 lines) — pure math for the paint engine:
  `buildGrain` / `sampleGrain` / `easeAngle` / `hexWithAlpha` / `catmullRom`.
  Unit-testable in Node; also the natural first candidate for a Rust→WASM lift.
- **`index.html`** drops from 2736 to 2571 lines. Two new `<script>` tags
  before the app IIFE; the AUTOSAVE block collapses from ~180 lines to a
  20-line factory call.

### Web build — reference image import
- **Import action on the Layers orb** — opens a file picker (PNG / JPEG /
  GIF / WebP), fits the image inside the canvas preserving aspect ratio,
  and drops it as a fresh layer at the BOTTOM of the stack at 40 % opacity
  under the name `Ref · <filename>`. Everything else about it is a normal
  layer (move up/down, opacity, visibility, delete, undo, autosave, PNG /
  GIF / video export all Just Work).
- **Drag-and-drop** an image file anywhere on the canvas triggers the same
  import path.

### Web build — Brush Lab (custom brush editor)
- **Long-press any brush kid** to open a floating panel with sliders for
  size, opacity, hardness, spacing, and jitter. Values persist per brush
  via the existing prefs layer; a live preview strip inside the panel
  re-paints on every input change through the real `dab()` engine so the
  stroke you see is exactly what will paint.
- Hardness became a real user control (previously fixed per brush). New
  Spacing pref replaces the hardcoded `0.14` dab step. New Jitter pref
  perturbs each dab's position by up to `size * jitter * 0.5`, so any
  brush can be turned into charcoal / spatter / gouache instantly.
- Reset button restores the brush's shipped defaults.

### Web build — MP4 / WebM video export
- **New Video action** next to GIF. Records the timeline through
  `MediaRecorder` off an offscreen `<canvas>`, feature-detecting codecs
  in order: MP4 (H.264 baseline), WebM (VP9), WebM (VP8). Filename
  extension matches the actual codec chosen.
- Uses `canvas.captureStream(0)` + `track.requestFrame()` for manual
  frame pacing so per-frame Holds are honoured exactly (not real-time
  captured — the video is frame-accurate).
- Same overlay + Cancel button as GIF; a running video export is torn
  down cleanly if cancelled.

### Web build — buttery-smooth perf pass
- **Canvas resize (corner + side handles) is rAF-coalesced**: every pointermove
  used to run `applyCanvas()` + `startWires()` synchronously, meaning a 120 Hz
  stylus re-flowed the DOM and rebuilt the entire SVG wire graph 240 times
  a second. Now the handlers just update the pending scale/dims and let a
  single requestAnimationFrame loop paint at most once per frame. Corner
  scaling and side reshaping now stay glassy at any zoom.
- **Pen-up no longer calls `refreshFrames()`**: a normal stroke doesn't
  change the frame count / holds / rail segments, so the O(n) list branch
  rebuild + rail rebuild is skipped. The current-frame `.on` bead stays
  correctly lit because `cur` didn't move.

### Web build — layers per frame
- **Layers orb** joins the bottom rail alongside Frames. Add / duplicate /
  delete / move up / move down, per-layer visibility, opacity dial, and a
  cycling blend-mode picker (Normal, Multiply, Screen, Overlay, Darken,
  Lighten, Dodge, Burn, Hard, Soft, Difference).
- **Layer Stack branch** — the "Stack" list inside the Layers orb shows every
  layer of the current frame as a tappable circle (top layer first), with
  hidden layers dimmed. Tap to make active.
- **Frame model upgrade** — each frame becomes
  `{layers:[{id,name,visible,opacity,blend,canvas}], active, _comp, _v}`.
  Onion skin, playback, PNG, GIF, Dup-Frame, resize, gallery thumbnails, and
  the autosave restore path all consume the layers via a cached
  `frameComposite(fr)` helper. Consumers still see "one image per frame"; the
  cache rebuilds only when the frame's version counter advances.
- **Snapshots split** into a fast pixel snap (per stroke — active layer only)
  and a structural snap (layer add/dup/del/reorder/prop toggle) so pen-down
  never has to clone every layer.
- **Autosave v2** — layer-aware payload; v1 sessions still restore (upgraded
  to a single-layer frame on load).

### Web build — animated GIF export
- **New GIF action in the Actions node** (`@gif` glyph) — exports the current
  project as a looping animated GIF, honouring per-frame Hold ticks and the
  active FPS. Timing is snapped to centiseconds (the format's resolution) and
  hold multipliers stretch the delay proportionally.
- **`web/gif-encoder.js`** — a pure-JS, zero-dependency GIF89a encoder built
  as a 1:1 port of the existing Kotlin implementation in
  `core-common/gif/*.kt` (LzwEncoder, MedianCutQuantizer, GifEncoder). The
  same variable names and control flow are preserved so bug fixes port back
  and forth trivially. Verified against `file(1)` and `identify(1)`.
- **Web Worker offload** — encoding runs in a background worker (with an
  automatic main-thread fallback for the file:// WebView, which blocks
  Worker() from that origin). Progress messages update a translucent
  overlay in real time; a Cancel button terminates the worker mid-encode.
- Frames are transferred to the worker as ArrayBuffer via the `transfer`
  list so there's zero copy overhead between compositing and encoding.

### Web build — persistence & PWA
- **IndexedDB autosave** — the entire session (every project's frames, holds,
  fps, name, canvas size, and the active project index) is persisted 800 ms
  after every accepted edit and flushed synchronously on `visibilitychange` /
  `pagehide` / `beforeunload`. Frames are stored as PNG blobs (about 4x smaller
  than raw ImageData). On launch the previous session is silently restored;
  a phone lock, an app switch, or an accidental refresh no longer wipes work.
- **PWA manifest** (`manifest.webmanifest`) — `display: standalone`,
  landscape, violet theme colour, embedded SVG icons (regular + maskable).
  Makes "Install to Home Screen" work when the HTML is served over http(s);
  ignored (harmlessly) inside the file:// WebView shell.
- Autosave surface exposed as `window.INKFRAME_AUTOSAVE` (`status()` / `clear()`)
  so a future Recover UI can plug in without touching the IDB layer.
- APK asset pipeline: `stageWebAssets` also copies `*.webmanifest` and `sw.js`
  so any future service-worker file bundles automatically.

### Web build — brush engine polish
- **Catmull-Rom spline strokes** — the drawing engine now paints a smoothed
  curve through the last four stabilized samples (tension 0.5) instead of a
  straight line between p1 and p2. Removes the subtle "polygon" facets you can
  see on fast curves at large brush sizes; no measurable extra latency.
- **Time-based velocity (px/ms)** — replaces the old per-sample step measure
  so the brush behaves the same on a 60 Hz phone and a 240 Hz active stylus.
- **New Watercolor brush** — soft radial wash with a wet-edge rim, subtle
  granulation from the paper-grain field, pigment build-up on overlapping
  strokes, and rare pooling blooms on slow-heavy passes.
- **Fast-flick taper** — pen-up with high velocity now extends the ink stroke
  a few px along the last heading with a shrinking nib, giving proper
  calligraphic exit tapers alongside the existing slow-lift pooling.
- **Per-brush preferences** — every brush remembers its own size/opacity, and
  the colour, StreamLine amount, palm-reject / stylus-only / onion / QuickShape
  toggles all survive an app restart (LocalStorage, tiny payload).

### Added (playback range & frame rate)
- **Loop in/out points, loop toggle, and an FPS stepper** on the timeline. The frame strip
  dims out-of-range cells and highlights the in/out edges; pause icon while playing.
- `PlaybackOps` (`core-model`, pure) — in/out setters that keep the range valid, fps
  clamping, frame duration, and a `nextFrame` looping helper; `StudioState` playback wiring
  now uses it (replacing inline logic). Changing FPS restarts the playback cadence live.
- 12 new tests (`PlaybackOpsTest`), 271 total.

### Added (per-layer blend-mode picker)
- **Blend-mode dropdown** in the layer panel — pick any of the 8 modes (Normal, Multiply,
  Screen, Overlay, Add, Darken, Lighten, Difference) per layer; the compositor already
  supported them, this surfaces them in the UI.
- `BlendMode.displayName` (title-case label) for the picker; `StudioState.setLayerBlendMode`.
- 1 new test (blend-mode labels), 259 total.

### Added (layer management)
- **Layer reorder, rename, delete, and visibility toggle** in the side panel, plus a
  per-layer opacity slider. Each row has an eye toggle, name, up/down, rename, and delete;
  deletion safely re-selects an active layer and keeps ≥1 layer.
- `LayerOps` (`core-model`, pure) — z-order moves, rename (trim/fallback), delete guards,
  `activeAfterDelete`, flag/opacity/blend setters; wired via `StudioState`.
- 19 new tests (`LayerOpsTest`), 258 total.

### Added (drag-to-move cels)
- **Drag a frame cell** on the timeline to move that drawing to another frame (tap still
  seeks). The cel keeps its surfaceId — no GPU work, just a model edit.
- `TimelineDrag` (`core-model`, pure) — pointer-x → frame hit-testing + drag resolution;
  `StudioState.moveCel`/`hasCelAt` wire it to `TimelineOps.moveCel`; the frame strip uses
  `detectDragGestures`.
- 10 new tests (`TimelineDragTest`), 239 total.

### Added (flood-fill bucket)
- **Bucket fill** — arm it and tap an enclosed area to flood-fill with the current colour
  (one-shot, mutually exclusive with the eyedropper). Undoes/redoes like a stroke.
- `FloodFill` (`core-common`, pure) — scanline span fill with per-channel tolerance and a
  dirty-rect result; `PaintEngine.floodFill` reads the cel, fills, and uploads only the
  changed rows back (reusing the existing snapshot/undo path).
- 10 new tests (`FloodFillTest`), 229 total.

### Added (eyedropper tool)
- **Eyedropper** — arm it in the toolbar and tap the canvas to sample a colour into the
  picker + recents (one-shot, auto-disarms). Single-finger tap samples; two-finger
  pan/zoom still works.
- `ColorSampler` (`core-model`, pure) — exact + neighbourhood-averaged sampling with
  bounds/transparency handling; `PaintEngine.sampleColorAt` reads back only a small
  region around the tap (reuses the compositor + `glReadPixels` path).
- 9 new tests (`ColorSamplerTest`), 219 total.

### Added (HSV colour picker)
- **Full HSV colour picker** (hue/saturation/brightness/alpha sliders, live preview, hex
  readout) replacing the fixed-palette-only workflow, plus a **recent colours** row.
- `Hsv` (`core-model`, pure) — HSV↔RGB conversion with hue wrapping; `RecentColors` — an
  immutable, ARGB-deduplicated, capped MRU list; `StudioState.commitColor`.
- 19 new tests (`HsvTest`, `RecentColorsTest`), 210 total.

### Added (multi-frame onion skinning)
- **Multi-frame onion skinning with tint colours** — ghost several drawings before/after
  the current frame, tinted red (past) / blue (future) with linear opacity falloff and a
  settings panel (range 0–8 per side, near/far opacity, tint strength).
- `OnionSkinSettings` + `OnionSkinPlanner` (`core-model`, pure) — frame selection &
  falloff; tint plumbed through `LayerDrawSpec`/`Compositor.LayerDraw` and a new
  `uTint`/`uTintStrength` path in `composite.frag` (normal layers use strength 0).
- 11 new tests (`OnionSkinPlannerTest`), 191 total.

### Added (brush settings panel)
- **Live brush settings panel** exposing size, min-size, opacity, flow, hardness, spacing
  and smoothing sliders plus pressure→size, pressure→opacity and build-up toggles, with a
  per-brush **Reset to default**. Open via the tune button or by tapping the selected brush.
- `BrushAdjustments` (`core-model`, pure) — clamped, invariant-preserving mutators whose
  range constants double as the slider bounds; `StudioState.updateBrush` + a settings flag.
- 12 new tests (`BrushAdjustmentsTest`), 180 total.

### Added (Storage Access Framework)
- **Save / Open / Export now use the system file picker** (SAF), so projects and exports
  go to Downloads / Drive / Photos — anywhere the user chooses — and are visible to other
  apps, instead of a private app folder.
- `MediaTypes` (`core-model`, pure) — MIME/extension routing per `DocumentKind`, safe
  suggested file names, extension parsing.
- `CanvasView` stream/fd variants (`saveProjectTo`, `loadProjectFrom`, `exportAnimationTo`)
  and an `Mp4Encoder` `FileDescriptor` constructor (MediaMuxer needs a seekable fd).
- 10 new tests (`MediaTypesTest`), 168 total.

### Added (MP4 video export)
- **Export to H.264 .mp4** via `MediaCodec` + `MediaMuxer`, alongside GIF and PNG-sequence.
  Per-frame presentation timestamps honour holds / fps overrides / "on twos".
- `YuvConverter` (`core-common`, pure) — ARGB → YUV 4:2:0 (I420 & NV12), BT.601 limited
  range with 2×2 chroma averaging and background compositing for transparent pixels.
- `Mp4Encoder` (`feature-canvas`) — encoder colour-format detection (planar/semi-planar),
  auto bitrate (~0.18 bpp clamped), even-dimension enforcement, EOS/drain handling.
- 11 new tests (`YuvConverterTest`, verified against BT.601 reference values), 158 total.

### Added (robustness: GL context-loss recovery)
- **Survives GL-context loss** (app backgrounding / display reset): artwork is no longer
  lost when the EGL context is destroyed. `setPreserveEGLContextOnPause(true)` plus a
  CPU-side `SurfaceBackupStore` that re-uploads surfaces into a fresh engine on context
  re-creation.
- `PaintEngine.backupSurfaces` / `restoreSurfaces`; `PixelConvert.argbTopDownToRgbaBottomUp`
  (exact inverse of the existing readback); `CanvasView.onPause/onResume` wired to the
  Activity lifecycle; `CanvasRenderer` detects re-creation and restores.
- 11 new tests (`SurfaceBackupStoreTest`, `PixelConvertTest` round-trip + orientation),
  147 total.

### Added (timeline editing)
- **Exposure-sheet editing** from the timeline: insert/remove frame, duplicate cel to
  next frame, copy/cut/paste/clear cel, and extend-exposure (holds) — with buttons
  auto-enabled by cel/clipboard availability.
- `TimelineOps` (`core-model`, pure) — clear/set/move/duplicate/paste cel, shift cels,
  insert/remove frames, extend exposure; explicit GPU-surface semantics (move keeps the
  id, duplicate/paste mint a new one).
- `PaintEngine.cloneSurface` — copies a cel's pixels into a fresh surface so duplicated
  drawings are independently editable; `StudioState` cel clipboard + timeline actions.
- 16 new tests (`TimelineOpsTest`), 136 total.

### Added (export)
- **Export animations** to **animated GIF** and **PNG sequence (.zip)** from the toolbar,
  using the scene's playback range at the project frame rate (with progress in the title).
- `GifEncoder` — a from-scratch, dependency-free **GIF89a** encoder (`core-common`):
  NETSCAPE2.0 looping, per-frame Graphic Control Extension (delay/transparency/disposal),
  streaming frames.
- `MedianCutQuantizer` — ARGB → ≤256-color palette + indices with a reserved transparent
  slot; `LzwEncoder` — GIF variable-width LZW with sub-block framing.
- `ExportPlanner` (`core-model`) — drift-free frame/timing plan (range, fps override,
  frame-step "on twos", GIF centisecond delays, zero-padded file names).
- `PaintEngine.renderFrameToArgb` (off-screen frame flatten + readback) and the shared
  `PixelConvert` helper; `ExportManager` + `CanvasView.exportAnimation`;
  `StudioState.buildExportDrawList`.
- 30 new tests (LZW round-trip via an independent decoder, GIF structure, quantizer,
  planner), 120 total. Demo: `docs/samples/gif_encoder_demo.gif`.

### Added (canvas navigation)
- **Pan / zoom / rotate** the canvas with two-finger gestures, driven by a single
  `ViewportTransform` (uniform scale + rotation + translation) shared by display and
  input — the brush always lands under the finger at any zoom/rotation.
- `present.frag` rewritten to inverse-map each screen pixel into canvas space (exact
  rotation, checkerboard outside the canvas); `Compositor.present` /
  `PaintEngine.composeAndPresent` now take the inverse-affine coeffs.
- `CanvasView` input arbitration: 1 pointer draws, 2 pointers navigate (abandoning a
  wet stroke); zoom clamped about the gesture midpoint. Fit-to-screen, 100%, and a live
  zoom % in the toolbar.
- 12 new tests (`ViewportTransformTest`), 90 total.

### Added (save / load)
- **`.inkframe` project persistence** — save/load a project as a ZIP of `document.json`
  + one PNG per cel surface, with Open/Save buttons in the top toolbar.
- `Json` — a small dependency-free JSON parser/writer (`core-common`).
- `ProjectCodec` — `Project` ⇄ JSON with `FORMAT_VERSION`, tolerant decoding, and a
  fast-fail on newer-than-supported files (`core-model`).
- `ProjectPackage` — ZIP read/write with a `CelImageIO` seam (`referencedSurfaceIds`,
  `readDocumentOnly` for previews) (`core-model`).
- `GlCelImageIO` — GPU surface ⇄ PNG bridge with GL↔Bitmap row-flip (`engine-gl`).
- `PaintEngine.celImageIO()` / `resetForLoad()`, `CanvasView.saveProject/loadProject`,
  `StudioState.replaceProject` (surface-id counter advanced past loaded ids).
- 24 new tests (`JsonTest`, `ProjectCodecTest`, `ProjectPackageTest`,
  `SaveLoadIntegrationTest`), 78 total.

### Added (undo/redo)
- **Undo/redo for strokes** — each stroke snapshots before/after RGBA8 pixels of just its
  dirty rectangle and registers a `StrokeCommand` on the engine's `UndoStack`. Toolbar
  Undo/Redo buttons (auto-enabled/disabled) plus onion-skin and transparency-checker
  toggles in a new top toolbar.
- `DirtyRegion` + `IntRect` (pure, tested) accumulate a stroke's touched bounds so undo
  snapshots stay small. `GlSurface.readPixels`/`writePixels` for snapshot capture/restore.
- `UndoStack.pushAlreadyApplied` registers an already-performed action without re-applying.
- 11 new tests (`DirtyRegionTest`, `StrokeCommandTest`), 54 total.

### Changed
- **Stroke-buffer compositing** — strokes now accumulate in a scratch surface and are
  baked onto the cel once at the brush opacity, eliminating dab-overlap darkening for
  normal brushes. `GL_MAX` blend gives uniform coverage; build-up brushes (airbrush) use
  additive accumulation. A live preview surface shows the wet stroke without modifying
  the cel until the stroke ends. New shader `stroke_overlay.frag`.
- `Brush` now separates per-dab `flow` (+ `flowForPressure`) from whole-stroke `opacity`,
  and adds a `buildUp` flag. `Dab.opacity` renamed to `Dab.flow`.
- 9 new unit tests (`StrokeBlendMathTest` + brush flow/build-up), 43 total.

### Added
- Multi-module Gradle project (`:app`, `:core-common`, `:core-model`, `:engine-gl`,
  `:feature-canvas`, `:feature-timeline`, `:feature-layers`) with version catalog.
- OpenGL ES 3.0 paint engine: FBO-backed `GlSurface`s, point-sprite `BrushRenderer`,
  layer `Compositor` with 8 blend modes, and an off-UI-thread event queue.
- `StrokeProcessor`: Catmull-Rom smoothing + arc-length resampling into even dabs.
- Document model: `Project`/`Scene`/`Layer`/`Cel`/`Brush`/`RgbaColor` with frame-hold
  (exposure) cel resolution.
- `UndoStack` (bounded, redo-branch clearing) — implemented, not yet UI-wired.
- Jetpack Compose studio shell: brush rail, GL canvas host, timeline bar, layer/color
  side panel; frame-rate playback loop and onion skinning.
- GLSL shaders for brush dabs, layer compositing, and checkerboard presentation.
- **Foundation pass:** 34 JVM unit tests (math, undo, model, color, brush, stroke),
  README, architecture doc, `.gitignore`, GitHub Actions CI, launcher icons.

### Known gaps / next up
- Persistence (save/load), undo wiring to strokes, stroke-buffer compositing,
  canvas pan/zoom/rotate, export (GIF/MP4), GL context-loss recovery.
  See `docs/ARCHITECTURE.md` §6.
