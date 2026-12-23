# InkFrame Studio 0.5.14 Release Notes

**InkFrame Studio · The Glass Horizon** — Advancing `v0.6`, `v0.7`, and `v0.8` milestones with Brush Engine V2 velocity tapering, canvas-anchored procedural paper grain, watercolor/marker wet-edge pooling, a frosted-glass Onion Skin Studio, and adaptive battery-saver ripple throttling.

## What's New & Improved in 0.5.14

- **v0.7 — Brush Engine V2: Velocity Dynamics, Procedural Paper Grain & Wet-Edge Pooling**:
  - Added `velocityToSize` (`-1..1`), `grainAmount` (`0..1`), and `wetEdge` (`0..1`) to `Brush`, `BrushAdjustments`, and `.inkbrush` `BrushPresetCodec` (backward-compatible `0f` defaults for legacy presets).
  - `StrokeProcessor` tracks smoothed stroke speed (px/ms) so fast strokes naturally taper (`ink`: `-30%`, `pencil`: `-15%`) or broaden with positive values.
  - Added matching canvas-locked procedural paper tooth and subtle wet-edge pigment pooling in both `brush.vert` / `brush.frag` (`BrushRenderer`) and deterministic `CpuStrokeRasterizer` commits (`pencil`: 42% grain, `marker`: 12% grain + 22% wet edge).
  - Exposed live `Velocity taper`, `Paper grain`, and `Wet edge` sliders under `NATURAL MEDIA & DYNAMICS` in Brush Lab.
- **v0.8 — Customizable Onion Skin Studio**:
  - New frosted-glass `GlassOnionSkinDialog` (long-press the `ONION` puck, which now shows your active `before/after` frame count badge).
  - Configure enable toggle, `Frames before` / `Frames after` (`0..8`), `Near opacity`, `Far opacity`, `Tint strength`, and 4 tint presets (Classic, Studio, Warm, Neutral).
- **v0.6 — Adaptive Ripple Throttling & Zero-Alloc Ripple Mesh**:
  - `PrismaticRippleController` automatically pauses chromatic fluid-mesh tap ripples when Android Power Saver or Reduced Motion (`ANIMATOR_DURATION_SCALE == 0`) is enabled.
  - Hoisted reusable `Path` and constant channel arrays inside `PrismaticFluidMeshOverlay` to eliminate per-frame allocations at 120 Hz.

## Package Artifacts

- `InkFrame-v0.5.14-signed.aab` — Google Play Store App Bundle (`com.inkframe.studio`, `minSdk 26`, `targetSdk 36`)
- `InkFrame-v0.5.14-signed.apk` — Direct-install signed Android APK
- `SHA256SUMS.txt` — SHA-256 verification checksums
