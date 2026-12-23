# InkFrame Studio 0.5.13 Release Notes

**InkFrame Studio · The Glass Horizon** — Roadmap advancement delivering pointer-ID S Pen palm-lift ownership, held-cel preservation on cancelled/no-op edits, `GL_SCISSOR_TEST` incremental wet-stroke preview updates, input-to-photon latency telemetry, deflate-compressed undo snapshots (~10x–40x RAM savings), and atomic single-step structural layer Undo/Redo.

## What's New & Fixed in 0.5.13

- **Pointer-ID S Pen Ownership & Held-Cel Preservation**:
  - Added `StrokeContact` pointer-ID state machine in `CanvasView`: an S Pen or physical eraser stroke keeps ownership even when a resting palm touches down or lifts first (shifting Android pointer array indices), and consumes post-lift palm events so lifting the pen never triggers an accidental 2-finger Undo or pan.
  - Preserved feather-light `0.0` S Pen contact pressure (`0.5` fallback applies only to non-pen touch devices) and captured final lift motion samples without zero-pressure drops.
  - Added `StudioState.prepareStroke()` / `prepareSave()` staging so cancelled strokes, no-op erasers on blank paper, and unchanged flood fills never overwrite held frame exposures or consume Redo history, while immediate post-lift saves still capture newly committed cels.
  - Deferred single-tap flood fill until `ACTION_UP` so a second finger landing turns cleanly into pinch/pan or 2-finger Undo, and guarded coincident pinch fingers in `ViewportTransform.applyGesture` against zero-scale `NaN`s.
- **v0.6 Scissor Wet-Stroke Compositing & Input-to-Photon Telemetry**:
  - Added `GL_SCISSOR_TEST` dirty-rect bounds to `BrushRenderer.blit` and `BrushRenderer.compositeScratchToCel` plus `incrementalPreviewDirty` tracking in `PaintEngine`: once a stroke seeds `preview`, subsequent 120 Hz frames update **only** the newly dirtied dab box instead of blitting the entire canvas.
  - Eliminated the redundant full-canvas `compositeScratchToCel` draw and redundant post-write `glReadPixels` stall in `PaintEngine.endStroke` and `PaintEngine.floodFill`.
  - Added `inputLatencyUs`, `peakLatencyUs`, and `undoKiB` readouts to `DrawingTelemetry` and the one-tap `REPORT` dialog.
- **v0.7 / v0.8 Deflate-Compressed Undo Snapshots & Atomic Layer Undo/Redo**:
  - Upgraded `StrokeSnapshot` with `Deflater.BEST_SPEED` compression (inspired by `bearcraft-studios/procraft` `canvas_history.rs`), reducing typical stroke undo RAM usage by 10x–40x with bit-exact round-trip inflation.
  - Added `CompositeCommand` and unified structural layer history on `StudioState`: `addLayer`, `deleteLayer`, `duplicateLayer`, `moveLayerUp/Down/To`, and multi-frame `mergeLayerDown` (pixels + layer list together) are now undoable and redoable in a single step via 2-finger / 3-finger tap.

## Package Artifacts

- `InkFrame-v0.5.13-signed.aab` — Google Play Store App Bundle (`com.inkframe.studio`, `minSdk 26`, `targetSdk 36`)
- `InkFrame-v0.5.13-signed.apk` — Direct-install signed Android APK
- `SHA256SUMS.txt` — SHA-256 verification checksums
