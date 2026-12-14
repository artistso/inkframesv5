# InkFrame Studio 0.5.3 Release Notes

**InkFrame Studio · The Glass Horizon** — Critical OpenGL framebuffer fix restoring real-time drawing, stroke commit, and flood fill on Android devices. 100% offline-first with no ads, no accounts, and no `INTERNET` permission.

## What's Fixed in 0.5.3

- **Fixed Invisible Drawing Strokes & Flood Fill**: Fixed an OpenGL ES framebuffer bug in `CanvasRenderer.onDrawFrame` where `glClear` ran right after stroke stamping/commit while the offscreen cel or scratch FBO was still bound, wiping just-drawn ink back to solid paper white on every frame.
- **Hardened Offscreen FBO Lifecycle**: Every offscreen FBO pass (`GlSurface.clear`, `GlSurface.readPixels`, `BrushRenderer`, and `Compositor.flatten`) now cleanly unbinds back to framebuffer `0`.
- **Includes All v0.5.1–v0.5.2 Improvements**: `TextureView` + `EGL14` OpenGL ES 3.0 rendering, auto-fitted canvas on launch & stage resize, two-finger pan/pinch-zoom, 2/3-finger tap Undo/Redo, draggable circular glass orbs with crisp vector icons & dashed connector wires, 4 corner + 4 side stage resize handles, and the proportional film-rail scrubber.

## Package Artifacts

- `InkFrame-v0.5.3-signed.aab` — Google Play Store App Bundle (`com.inkframe.studio`, `minSdk 26`, `targetSdk 36`)
- `InkFrame-v0.5.3-signed.apk` — Direct-install signed Android APK
- `SHA256SUMS.txt` — SHA-256 verification checksums
