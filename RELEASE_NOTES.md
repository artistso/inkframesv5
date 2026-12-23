# InkFrame Studio 0.5.12 Release Notes

**InkFrame Studio · The Glass Horizon** — Energy efficiency, zero-allocation 120 Hz GL hot-path optimizations, ProCraft-inspired GPU hygiene, bug guards, rewritten README, structured milestone ROADMAP, and Play release validator compliance.

## What's New & Fixed in 0.5.12

- **Energy Efficiency & Zero-Allocation 120 Hz Draw Loop**:
  - Hoisted reusable `coalescedSamples` in `CanvasRenderer.drainEvents`, `batchDabs` in `PaintEngine.extendStrokeBatch`, and `frameDraws` in `PaintEngine.composeAndPresent` to eliminate per-frame heap allocations.
  - Added `strokeDirtyVersion` / `previewDirtyVersion` caching so wet-stroke preview surfaces are re-composited only when new dabs arrive, not on pan/zoom/UI redraws.
  - Added `Compositor.flatten` fast-paths: skips invisible layers (`alpha <= 0.001`) and returns a single opaque normal untinted layer directly without an extra FBO clear or full-screen composite pass.
  - Switched `BrushRenderer.stampToScratch` to `GL_STREAM_DRAW` buffer orphaning to avoid implicit pipeline stalls on tile-based mobile GPUs.
  - Removed redundant temporary `FloatArray` copy during `Compositor` initialization.
- **GPU Stalls, Hygiene & Defensive Guards**:
  - Restored `StudioState.prepareActiveCel()` / `PreparedActiveCel.rollback()` (fixing the `v0.5.11` `StudioStatePlaybackTest` CI failure so cancelled strokes cleanly roll back newly reserved blank cels).
  - Eliminated the redundant second full-canvas `glReadPixels` in `PaintEngine.transformSurface` by rewinding and reusing the already-transformed buffer for undo history.
  - Explicitly cleared newly allocated `accumA`, `accumB`, `strokeScratch`, and `strokePreview` surfaces (inspired by `bearcraft-studios/procraft` Adreno GLES stale-texture hygiene).
  - Added defense-in-depth `surfaceId < 0L` guards in `PaintEngine` (`beginStroke`, `floodFill`, `transformSurface`, `mergeSurfaceOnto`, `composeAndPresent`).
- **Documentation & Release Validator**:
  - Rewrote `README.md` with features, one-tap `REPORT` verification path, gestures table, architecture map, energy-efficiency design, build/verify commands, and open-source attribution (`bearcraft-studios/procraft`, Krita, MyPaint, OpenToonz, Pencil2D).
  - Restructured `ROADMAP.md` into clear milestones (`v0.5.x` through `v1.0` plus beta campaign track) with status and acceptance criteria.
  - Updated `PRIVACY.md` (`fully offline`), `docs/NATIVE_STATUS.md`, and `web/metadata.json` (`0.5.12` / `targetSdk 36`) so `tools/validate-play-release.mjs` passes cleanly.

## Package Artifacts

- `InkFrame-v0.5.12-signed.aab` — Google Play Store App Bundle (`com.inkframe.studio`, `minSdk 26`, `targetSdk 36`)
- `InkFrame-v0.5.12-signed.apk` — Direct-install signed Android APK
- `SHA256SUMS.txt` — SHA-256 verification checksums
