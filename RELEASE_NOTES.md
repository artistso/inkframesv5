# InkFrame Studio 0.5.10 Release Notes

**InkFrame Studio · The Glass Horizon** — Major tablet milestone build combining the overhauled drawing pipeline + one-tap live `REPORT` verification with scale/rotation everywhere, drag-and-drop throughout, flattened concave frosted-glass pucks, golden-ratio seashell spirals, prismatic fluid-mesh tap ripples, and a clear bottom workspace with zero interrupting pop-ups.

## What's New & Fixed in 0.5.10

- **Overhauled Drawing Pipeline & One-Tap `REPORT` Proof**:
  - Dedicated sibling Compose touch-capture layer scoped strictly to the paper frame (eliminates `AndroidViewHolder` `ACTION_CANCEL` contention while keeping full S Pen pressure, tilt, orientation, hardware eraser, and historical sample fidelity).
  - Replaced `GL_POINTS` dab rendering with portable 2-triangle quad geometry (`GL_TRIANGLES`) for reliable rendering at any brush size (`1..512 px`) across Adreno, Mali, and Xclipse GPUs.
  - Thread-safe `@Volatile` render snapshots from `StudioState` so the GL render thread never reads Compose snapshot state off-thread.
  - One-tap `REPORT` pill in the top bar opens the live telemetry readout (committed stroke count, last stroke points/dabs/dirty rect/verified non-zero GPU pixel count, undo/redo depth, touch event counts, view→canvas point mapping, GL renderer/version, and GL/engine error status) with one-tap Copy.
- **Scale & Rotation in Every Form**: Simultaneous two-finger pan, pinch-zoom, and free 360° canvas rotation; top-bezel `↻ ROTATE` drag handle + `ROT 0°` snap pill; 4 corner proportional scale handles + 4 side reshape handles.
- **Flattened Concave Frosted-Glass Pucks & Labels**: See-through concave frosted-glass discs (no convex spheres) with crisp persistent labels on every primary puck and spiral feature puck.
- **Golden-Ratio Seashell Spirals & Attachable/Detachable Features**: Feature pucks unfurl along a true golden-ratio logarithmic seashell spiral with luminous prismatic splines; drag any feature puck off its spiral to pin it anywhere, or drag it back to its parent puck to re-attach.
- **Drag-and-Drop Throughout**: Freely draggable primary pucks, detachable spiral features, freely draggable floating timeline strip, and perimeter frame-slot drag-to-reorder.
- **Prismatic Fluid-Mesh Tap Effects**: Zero-delay chromatic dispersion fluid-mesh wave ripples radiating from every control tap.
- **Open Bottom Workspace & Zero Interrupting Pop-Ups**: Removed bottom-pinned timeline/pucks, right-edge pinned controls, and auto-pop-up status banners.

## Package Artifacts

- `InkFrame-v0.5.10-signed.aab` — Google Play Store App Bundle (`com.inkframe.studio`, `minSdk 26`, `targetSdk 36`)
- `InkFrame-v0.5.10-signed.apk` — Direct-install signed Android APK
- `SHA256SUMS.txt` — SHA-256 verification checksums
