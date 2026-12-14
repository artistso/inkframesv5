# InkFrame Studio 0.5.2 Release Notes

**InkFrame Studio · The Glass Horizon** — Critical drawing-stroke & initial canvas auto-fit fix for native Android (Kotlin, Jetpack Compose, OpenGL ES). 100% offline-first with no ads, no accounts, and no `INTERNET` permission.

## What's Fixed in 0.5.2

- **Fixed Single-Finger & Stylus Drawing**: Removed the redundant outer `pointerInteropFilter` on `AndroidView` that was triggering an immediate `ACTION_CANCEL` on every `ACTION_DOWN` and canceling strokes before they could paint. Touch and S Pen strokes now draw smoothly alongside two-finger pan/pinch-zoom and 2/3-finger Undo/Redo.
- **Auto-Fit Canvas on Startup & Stage Resize**: The paper now automatically fits and centers cleanly inside the Glass Horizon stage on launch and stays centered while dragging the corner/side resize handles.
- **GPU Texture Upload Hardening**: Unbinds the active FBO and selects `GL_TEXTURE0` before `glTexSubImage2D` in `GlSurface.writePixels` for consistent stroke commits across all Android GPU drivers.

## Package Artifacts

- `InkFrame-v0.5.2-signed.aab` — Google Play Store App Bundle (`com.inkframe.studio`, `minSdk 26`, `targetSdk 36`)
- `InkFrame-v0.5.2-signed.apk` — Direct-install signed Android APK
- `SHA256SUMS.txt` — SHA-256 verification checksums
