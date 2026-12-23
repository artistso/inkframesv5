# InkFrame Studio Roadmap

Status date: 2026-12-22  
Current development line: `0.5.x` (Closed Beta — native Kotlin / Jetpack Compose / OpenGL ES)  
Canonical runtime status: [`docs/NATIVE_STATUS.md`](docs/NATIVE_STATUS.md)  
Binding visual contract: [`docs/GLASS_HORIZON_VISUAL_CONTRACT.md`](docs/GLASS_HORIZON_VISUAL_CONTRACT.md)

> InkFrame for Android is a native Kotlin / Jetpack Compose / OpenGL ES application. The historical web app is retained only as a Glass Horizon reference and is not packaged or executed by Android.

---

## Milestones overview

| Milestone | Theme | Status |
|---|---|---|
| **v0.5.x** | Drawing proof, Glass Horizon UX, stability & tablet test | **In progress** (awaiting physical tablet `REPORT` verification) |
| **v0.6** | Ultra-low latency & energy efficiency (front-buffer, prediction, dirty-rect GL) | **In progress** (scissor GL, latency telemetry & adaptive ripple throttling shipped) |
| **v0.7** | Brush engine v2 (textured tips, grain, compressed delta undo, ProCraft-inspired residency) | **In progress** (deflate undo, velocity curves, procedural grain & wet-edge shipped) |
| **v0.8** | Animation studio (exposure sheet, customizable onion skins, audio scrub, Ghost Trail) | **In progress** (atomic 1-step layer undo & Onion Skin Studio shipped) |
| **v0.9** | Export, interop & polish (`.inkbrush`, PSD/layered export, accessibility, high-contrast glass) | Planned |
| **v1.0** | Public Google Play & open-source release | Planned |
| **Beta track** | Unified Google Form beta signup & campaign assets (artistso.com) | Queued after v0.5.x tablet test |

---

## v0.5.x — Drawing proof & Glass Horizon stability (Current)

**Goal:** Prove rock-solid, zero-lag drawing on physical tablet hardware with one-tap `REPORT` evidence and zero UI obstructions.

**Delivered in v0.5.10–v0.5.14:**
- `TextureView` + `EGL14` OpenGL ES 3.0 render thread (`RENDERMODE_WHEN_DIRTY`)
- 2-triangle quad dab rendering across Adreno, Mali, and Xclipse GPUs
- Coalesced 240–480 Hz S Pen sample batching & zero-alloc draw drain path
- Pointer-ID S Pen / eraser ownership across palm touch & lift (`StrokeContact`), `0.0` feather-light pen pressure, and post-lift palm suppression
- Held-cel preservation & lift-time save staging (`StudioState.prepareStroke` / `prepareSave`) so cancelled/no-op strokes and fills never overwrite held frames
- Incremental `GL_SCISSOR_TEST` wet-stroke preview updates, `Compositor.flatten` fast-paths, VBO orphaning, and zero post-write `glReadPixels` stalls
- Defense-in-depth locked-layer / invalid-surface guards in `PaintEngine` and coincident-pinch `NaN` guard in `ViewportTransform`
- 8 canonical concave frosted-glass pucks, golden-ratio spiral unfurl, detachable/re-attachable pucks, prismatic fluid-mesh tap ripples (adaptive power-saver throttling)
- Collapsible floating timeline (nothing pinned to bottom), HSV Color Studio, drag-reorder Layer Studio, Onion Skin Studio, 2D cel transform gizmo, ColorDrop
- One-tap `REPORT` readout (`committed`, `pts`, `dabs`, `nonZeroPx`, `canUndo`, `undoKiB`, `frameUs`, `inputLatencyUs`, `peakLatencyUs`, `engineCanvas`, `gl`, `engine`)
- Frame-local compositor and quarantine-checked `.inkframe` archive import
- Passing native boundary, doc-link, node, and Play release metadata validators

**Acceptance criteria to exit v0.5.x:**
- [ ] Physical Galaxy Tab S10+ / S12 Ultra `REPORT` shows `committed >= 1`, `pts > 0`, `nonZeroPx > 0`, `canUndo = true`, `gl = NONE`, `engine = NONE`
- [ ] Confirm S Pen palm rejection, eraser tail routing, 2-finger pan/zoom/rotate, 2/3-finger tap undo/redo
- [ ] Verify save/open `.inkframe` archive and GIF/MP4/PNG-sequence exports on device
- [ ] Verify background/resume and process-restart recovery without losing artwork
- [x] Integrate mainline QA branch fixes (`qa/inkframe-arena-pen-main-20261220`, `qa/inkframe-held-cels-main-20261221`)

---

## v0.6 — Ultra-low latency & energy efficiency

**Goal:** Consistently hit sub-8.33 ms (120 Hz) glass-to-ink feel with minimal battery draw.

**Delivered & planned work:**
- **Dirty-rect / scissor wet-stroke compositing (Shipped in `0.5.13`):** update only the newly dirtied dab box on `preview` via `GL_SCISSOR_TEST` instead of blitting the full canvas
- **Input-to-photon telemetry (Shipped in `0.5.13`):** record `eventTime` → frame present latency (`inputLatencyUs` / `peakLatencyUs`) inside `REPORT`
- **Adaptive ripple throttling (Shipped in `0.5.14`):** pause chromatic ripple animations automatically on battery saver / reduced-motion settings, with zero-alloc wave path drawing
- **Motion prediction:** evaluate `androidx.input:input-motionprediction` (`MotionEventPredictor`) for predicted ink tails with rollback on next real sample
- **Front-buffered rendering:** evaluate `androidx.graphics:graphics-core` (`GLFrontBufferedRenderer`) compatibility on `minSdk 26` for single-digit millisecond S Pen ink
- **AGP / API 37 readiness:** upgrade once AGP resolves `platforms;android-37.0`

**Acceptance criteria:**
- [ ] P95 `frameUs < 6000 µs` on 2048×1536 canvas with 10 visible layers at 120 Hz
- [ ] Zero heap allocations inside `onDrawFrame` verified by profiler capture
- [x] Input-to-photon latency displayed in `REPORT`

---

## v0.7 — Brush engine v2 & memory architecture

**Goal:** Studio-grade natural media inspired by ProCraft (Apache-2.0), Krita, and MyPaint (`libmypaint`).

**Delivered & planned work:**
- **Compressed delta undo snapshots (Shipped in `0.5.13`, ProCraft `canvas_history.rs` pattern):** `Deflater.BEST_SPEED` dirty-rect RGBA8 compression (~10x–40x RAM reduction) with `undoKiB` telemetry
- **Procedural paper grain & wet-edge pooling (Shipped in `0.5.14`):** canvas-anchored paper tooth and watercolor/marker rim pooling in `brush.frag`, `CpuStrokeRasterizer`, and Brush Lab
- **Velocity-to-size curves (Shipped in `0.5.14`):** smoothed speed tapering/broadening in `StrokeProcessor` and Brush Lab (`velocityToSize` persisted in `BrushPresetCodec`)
- Image-based textured brush tip masks (optional bitmap stamp tips)
- **GPU surface residency / LRU compression:** compress offscreen inactive animation frames so 120+ frame projects open smoothly on tablet RAM
- `.inkbrush` file import/export picker UI

**Acceptance criteria:**
- [ ] 120-frame 1080p animation project stays within a bounded RAM budget with zero OOMs
- [x] Undo stack holds ≥ 50 strokes at 2048×1536 with deflate snapshot compression enabled
- [ ] Textured tip + grain brushes sustain 120 Hz wet preview

---

## v0.8 — Animation studio

**Goal:** Full frame-by-frame animation workflow matching Toon Boom / Clip Studio expectations.

**Delivered & planned work:**
- **Layer-structure undo (Shipped in `0.5.13`):** atomic 1-step Undo/Redo for `addLayer`, `deleteLayer`, `duplicateLayer`, `moveLayerUp/Down/To`, and multi-frame `mergeLayerDown` (pixels + layer list via `CompositeCommand`)
- **Customizable onion skinning (Shipped in `0.5.14`):** frosted-glass `GlassOnionSkinDialog` (long-press `ONION`) with 0–8 before/after frames, near/far opacity, tint strength, and 4 tint presets
- Full exposure sheet (X-sheet) overlay with hold editing and drag timing
- Ghost Trail motion arc guides
- Optional local audio track import & scrub sync (fully offline)
- QuickShape snap-to-line/circle/ellipse with editable constraints

**Acceptance criteria:**
- [x] Layer add / delete / duplicate / merge / reorder are cleanly undoable in a single step
- [ ] Onion skinning renders ≥ 3 before / 3 after frames inside the 8.33 ms budget

---

## v0.9 — Export, interop & polish

**Goal:** Production polish for professional creators.

**Planned work:**
- Atomic `.inkframe` package publication and hardened autosave recovery (completing issues #131 and #132)
- Layered PSD export (read/write feasibility) and transparent PNG sequence batch options
- Split `ClosedBetaGlassHorizonScreen` into smaller focused Compose surfaces and effect controllers
- High-contrast and reduced-motion Glass Horizon accessibility variants
- Screenshot-driven visual acceptance fixtures (clean, Tools-open, Frames-open, studios)

**Acceptance criteria:**
- [ ] Automated screenshot suite matches `docs/GLASS_HORIZON_VISUAL_CONTRACT.md`
- [ ] Zero lint warnings/errors on release variant and Play validator green

---

## v1.0 — Public release

- Final physical acceptance across Galaxy Tab S10+ / S12 Ultra and at least one Mali/Adreno mid-range tablet
- Permanent production upload key signing for `com.inkframe.studio`
- Complete store listing, privacy data-safety sheet, and open-source contributor guide

---

## Beta campaign track (queued after v0.5.x tablet test)

- Unified Google Form beta signup linked from `artistso.com`
- US testers primary focus; open to global testers and developers
- Campaign visual assets (Canva Business) and onboarding checklist referencing the `REPORT` pill

---

## Engineering constraints

Every change must preserve:
- 100% native Kotlin / Jetpack Compose / OpenGL ES runtime (no WebView, no JS bridge, no packaged web assets)
- Zero `INTERNET` permission, fully offline-first, no telemetry/ads/accounts
- Non-allocating 120 Hz draw loop discipline
- Backward compatibility for `.inkframe` archives
- Separation of debug/QA and permanent production signing identities
