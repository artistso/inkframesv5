# InkFrame Studio 0.5.11 Release Notes

**InkFrame Studio · The Glass Horizon** — Comprehensive studio build eliminating workspace obstructions and generic nameplating while hardening low-latency S Pen/touch drawing, dynamic document resizing, interactive Cel Pixel Transforms, ColorDrop, HSV Color Studio, drag-and-drop Layer Studio, custom vector glyphs, and spiral-following golden-ratio seashell animations.

## What's New & Fixed in 0.5.11

- **Hardened Low-Latency Drawing, Dynamic Document Resize & 1-Tap `REPORT` Telemetry**:
  - Wired Compose `RequestDisallowInterceptTouchEvent` into `pointerInteropFilter` so touch/S Pen strokes lock immediately on `PointerEventPass.Initial` with zero movement suppression and zero gesture-steal cancellations; removed `MainActivity` clickable/focusable overrides on `CanvasView`.
  - Eliminated 3-sample Catmull-Rom startup lag in `StrokeProcessor` so segment `0→1` stamps without initial delay and 2-point flicks flush cleanly.
  - Coalesced historical + queued S Pen/touch samples into single per-frame GPU VBO uploads (`ExtendBatch`) and removed mid-sample `glGetError()` pipeline stalls.
  - Dynamic document resizing & backup purge (`ProjectPackage.read` pre-decode hook + `PaintEngine.resetForLoad(w, h)` + `Compositor.resize` + `SurfaceBackupStore.clear()`) so opening archives of any resolution never crops cels or restores stale snapshots on EGL context recreation.
  - Auto-reveals accidentally hidden active layers on stroke start so ink is never invisible, protects locked layers cleanly, and adds `engineCanvas`, GPU `frameUs`, and `transforms` counters to the corner one-tap `REPORT` readout.
- **Eliminated Workspace UI Obstructions & Generic Nameplating**:
  - Removed the permanent top-center title billboard, the 14-pill rectangular top toolbar, the hanging bottom frame-capacity badge, the 8 permanent frame-slot-blocking resize boxes, and the `"Untitled"` 1280×720 startup placeholder.
  - Replaced all 2-letter placeholder puck initials with 46 custom thin-line vector glyphs while keeping crisp uppercase labels below every concave see-through frosted puck.
  - Auto-retracts open transient spirals as soon as pen or finger touches the canvas.
- **Scale & Rotation in Every Form + Drag-and-Drop Studio Suite**:
  - **Interactive Artwork / Cel Transform Gizmo** (`ACTIONS → TRANSFORM`): 1-finger move, 2-finger pinch-scale & 360° twist-rotate, Flip Horizontal, Flip Vertical, and +90° step — bilinearly resampled and 100% undoable via 2-finger tap.
  - **Spiral-Following Golden-Ratio Seashell Animations + Spiral Scale/Rotate**: Child pucks wind outward along the logarithmic nautilus curve and open spirals can themselves be scaled and rotated via their apex jewel.
  - **HSV Color Studio & ColorDrop**: Interactive Hue wheel + Saturation/Value pad + Alpha slider + recent swatches; drag any color swatch onto the canvas for instant ColorDrop flood-fill with a chromatic fluid-mesh splash.
  - **Drag-and-Drop Layer Studio**: Reorder layers by dragging, toggle visibility/lock, scrub opacity, switch blend modes, duplicate layers (cloning GPU cels), and merge layers down (undoable).
  - **Floating Glass Timeline**: Spawns clear of the canvas (never pinned to screen bottom) with draggable Loop-In / Loop-Out brackets and inline frame-hold controls, plus perimeter frame drag-to-reorder and drop-on-`+` to duplicate.

## Package Artifacts

- `InkFrame-v0.5.11-signed.aab` — Google Play Store App Bundle (`com.inkframe.studio`, `minSdk 26`, `targetSdk 36`)
- `InkFrame-v0.5.11-signed.apk` — Direct-install signed Android APK
- `SHA256SUMS.txt` — SHA-256 verification checksums
