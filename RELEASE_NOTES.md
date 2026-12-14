# InkFrame Studio 0.5.1 Release Notes

**InkFrame Studio · The Glass Horizon** — Critical canvas input & v0.4.0 Glass Horizon design parity update for native Android (Kotlin, Jetpack Compose, OpenGL ES). 100% offline-first with no ads, no accounts, and no `INTERNET` permission.

## What's Fixed & New in 0.5.1

- **Fixed Drawing & Pinch-Zoom on Real Devices**: Replaced `GLSurfaceView` with a `TextureView` + dedicated `EGL14` OpenGL ES 3.0 render thread and Compose `pointerInteropFilter` input routing. Single-finger/stylus drawing, two-finger pan + pinch-zoom, and two/three-finger tap Undo/Redo now work smoothly without interfering with glass controls.
- **Clean Multi-Touch Stroke Cancellation**: Landing a second finger to pinch-zoom or undo now discards any accidental wet stroke dot before committing.
- **Stage Matte & Paper Rim**: Added a dark plum stage matte, crisp rose paper-edge rim, and GPU circular canvas clipping so zoom and pan are clearly visible even on a blank frame.
- **Draggable Glass Orbs & Vector Icons**: Rebuilt the 6 Glass Horizon nodes as draggable 58dp circular glass orbs with crisp thin white vector icons, golden-ratio spring fan-outs, luminous dashed connector wires, persistent saved positions, Reset UI, and long-press Brush Lab access.
- **Interactive Stage Resize Handles**: Added 4 corner scale handles and 4 side reshape handles directly on the floating stage.
- **v0.4.0 Film-Rail Scrubber**: Rebuilt the bottom scrubber with prev/play/next controls, proportional held-frame segments, a draggable glowing playhead knob, quick add-frame (`+`), and frame counter.
- **Clean Launch**: Starts with all orbs collapsed for an unobstructed canvas, plus a circular Collapse-All orb in the bottom-right corner.

## Package Artifacts

- `InkFrame-v0.5.1-signed.aab` — Google Play Store App Bundle (`com.inkframe.studio`, `minSdk 26`, `targetSdk 36`)
- `InkFrame-v0.5.1-signed.apk` — Direct-install signed Android APK
- `SHA256SUMS.txt` — SHA-256 verification checksums
