# InkFrame native Android status

Status: **binding current repository status**  
Last reviewed: 2026-12-23

InkFrame Android development is now a **native Kotlin / Jetpack Compose / OpenGL ES** application.

The Android application must not be described as a WebView wrapper, a browser runtime, or a packaged copy of `web/index.html`.

## Current runtime truth

- Production package: `com.inkframe.studio`
- QA package: `com.inkframe.studio.qa`
- Native metadata source: `gradle/inkframe-app.properties`
- Current native version line: `0.5.14`
- Current Android target SDK: API 36
- Minimum Android version: API 26
- Application shell: Kotlin + Jetpack Compose
- Artwork engine: native OpenGL ES through `feature-canvas` and `engine-gl`
- Launch path: `SplashActivity -> MainActivity -> HoldAwareGlassHorizonScreen -> ClosedBetaGlassHorizonScreen`

## Current native parity slices

The active Kotlin runtime currently includes these bounded parity slices:

- pressure-responsive native stroke processing with spacing, smoothing, pressure response, and S Pen eraser routing;
- explicit per-frame hold values from 1 through 8, including hold-aware playback and export timing;
- the first native Brush Lab surface with Direct, Balanced, and Smooth stroke-feel presets;
- live Brush Lab controls for size, minimum pressure size, opacity, hardness, spacing, smoothing, pressure response, and build-up;
- independent per-brush tuning retained while switching tools during the current studio session;
- six native project starters: Classic sketch, HD animation, Square social, Phone vertical, Pixel art, and Neon loop;
- a native custom-canvas creator with validated dimensions, FPS, starter frames, paper selection, preview, and explicit replacement action;
- blank-project CanvasView recreation isolated from archive open/recovery so loaded GPU cel surfaces are retained;
- a five-layer native Glass Horizon theme world: horizon, rays, fine grain, vignette, and transient glint;
- the exact binding rose/plum horizon progression plus a complete blue counterpart with persistent native theme selection;
- landscape corner-derived gradient geometry and draw-time ray feathering that remain consistent across API 26 through API 36;
- crash-safe local project recovery and native archive save/open;
- offline multi-project gallery (`LocalProjectGallery` + `GlassProjectGalleryDialog`) with save, open, duplicate, and delete;
- frosted About and Quick Help modal overlays, Collapse-All control, and Zen canvas-expanded mode;
- 120-frame perimeter capacity badge and multi-frame timing operations (Twos, Reverse, Ping-Pong);
- two-finger tap Undo and three-finger tap Redo canvas gestures;
- one Undo/Redo history for strokes, fills, transforms, layer structure and timeline edits (layer opacity, visibility, blend mode, name and frame rate are not undoable yet);
- GIF, MP4 and PNG-sequence export with paper colour and circular-canvas masking;
- stylus tilt and orientation dynamics in `StrokeProcessor` and `CanvasView`;
- persistent named Brush Lab presets (`BrushPresetCodec`) and persisted Circular Canvas mode with elliptical perimeter frame orbit.
- full 19-mode W3C blend set end-to-end (layer panel, `composite.frag`, CPU `BlendMath`, native Vulkan mirrors), with a shader/kernel parity test;
- flood-fill gap closing (1–16px morphological barrier closing) and reference-layer targeting in `FloodFill` / `PaintEngine.floodFill`;
- selection-mask, symmetry/guide geometry, adjustment (curves/levels/HSB/blur), and QuickShape fitting subsystems in the pure Kotlin core models, unit-tested on the JVM;
- persisted reference/alpha-lock/clipping-mask layer flags plus layered PSD export and spritesheet+JSON export writers;
- loop-around onion skinning and a 256-step undo capacity;
- a stage-gated C++20 native engine core under `native/` (host-tested, Vulkan GLSL + JNI included) that does not yet replace the shipping OpenGL ES renderer — see `docs/STUDIO_ENGINE_AUDIT.md` for the section-by-section audit and promotion criteria.
- Phase-2 wiring of those subsystems into the live engine/UI: symmetry copies and QuickShape stamping in `PaintEngine` strokes, selection-clipped strokes/fills/adjustments, alpha-lock enforcement at commit, clip-to-below layers in the GL compositor (`uClip`), a selection tool (rect/ellipse/lasso/wand) with marching-ants overlay, guide overlays (square/isometric/perspective/fisheye), fill tolerance/gap-closing controls, reference/alpha-lock/clipping toggles in the Layer Studio, loop-around onion toggle, and S-curve/blur adjustments on the active cel;
- the `:engine-native` Gradle module (NDK/CMake, arm64-v8a) packaging `libinkframe_engine.so` into the app with the `com.inkframe.vulkan.NativeEngine` JNI facade; the Vulkan swapchain itself still waits on CI SPIR-V compilation and on-device acceptance (see `native/README.md`).

`.inkbrush` file import/export, Ghost Trail, canvas edge resize handles, nested radial branches, eight-node drag persistence, and final physical-tablet acceptance remain pending before public Google Play publication.

## Web reference boundary

The historical web implementation remains in the repository only as a **visual and interaction reference** for the Glass Horizon design.

Allowed uses of `web/`:

- inspect the original Glass Horizon layout, colors, rhythm, and interaction language;
- compare Kotlin visual parity against the original browser prototype;
- preserve historical release context and migration evidence.

Rejected uses of `web/`:

- packaging web assets into the Android APK;
- launching Android through WebView;
- adding a JavaScript bridge;
- restoring browser storage as the Android persistence layer;
- describing the current Android product as HTML-first.

## Release boundary

QA APKs may be produced for physical-device testing when they are explicitly labeled as QA/prototype artifacts and tied to an exact commit and checksum.

A public production release still requires:

1. native Kotlin compilation and tests;
2. APK package inspection proving no WebView, no packaged web runtime, and no `INTERNET` permission;
3. Galaxy Tab S10+ physical acceptance;
4. owner approval of the Glass Horizon visual result;
5. permanent production signing credentials for `com.inkframe.studio`.

The stable QA signing identity is intentionally separate from production signing and has no authority over Google Play production artifacts.

## Documentation rule

Any document that mentions Android must use this wording:

> InkFrame for Android is a native Kotlin / Jetpack Compose / OpenGL ES application. The historical web app is retained only as a Glass Horizon reference and is not packaged or executed by Android.

Do not reintroduce WebView-first, browser-first, or single-file HTML shipping claims for the Android product.
