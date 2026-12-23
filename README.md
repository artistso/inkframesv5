# InkFrame Studio

**A free, open-source drawing and frame-by-frame animation studio for Android tablets. It works fully offline.**

InkFrame is built with Kotlin · Jetpack Compose · OpenGL ES 3.0. It has no ads, accounts, analytics or `INTERNET` permission, so your artwork stays on your device unless you export it.

> **Closed beta.** Drawing and saving work, but tablet acceptance testing is still in progress. Export anything you want to keep.

[Install](#install) · [Gestures](#gestures) · [Report a problem](#report-a-problem) · [Build](#build-and-test) · [Roadmap](ROADMAP.md) · [Changelog](CHANGELOG.md)

---

## What you can do

**Draw**
- Six brushes with pressure, tilt, speed taper, paper grain and wet edges, tuned live in Brush Lab
- S Pen eraser support, and palm rejection while the pen is drawing
- Flood fill, eyedropper, colour wheel, and move, scale, rotate or flip for a drawing
- Rectangular or circular canvas

**Animate**
- Layers with opacity, blend modes, visibility and locking
- Hold any frame for 1–8 ticks, reorder frames by dragging, reverse, ping-pong, or set everything on twos
- Onion skin with up to 8 frames before and after
- One Undo history for strokes, fills, transforms, layers and timeline edits

**Keep and share**
- Automatic crash recovery and a local project gallery
- `.inkframe` project files, including import of older InkFrame web projects
- GIF, MP4, and PNG-sequence export

The workspace is called **The Glass Horizon**: eight round controls along the left and right edges open into spirals, and nothing is pinned over the bottom of the canvas.

---

## Install

1. Download `InkFrame-v<version>-signed.apk` from [GitHub Releases](https://github.com/artistso/inkframesv5/releases).
2. Compare it with `SHA256SUMS.txt` from the same release.
3. Open it on the tablet, or install it with ADB:

```bash
adb install -r InkFrame-v0.5.14-signed.apk
```

| | |
|---|---|
| Android version | 8.0 (API 26) or later |
| Processor | 64-bit ARM (`arm64-v8a`) |
| Graphics | OpenGL ES 3.0 |
| Designed for | Galaxy Tab S12 Ultra and S10+ with S Pen |

For the newest unreleased build, open the latest [Main CI](https://github.com/artistso/inkframesv5/actions/workflows/main-ci.yml) run and download `Inkframe-Tab-S12-Ultra-APK`.

---

## Gestures

| Gesture | Action |
|---|---|
| Draw with S Pen or one finger | Paint with the current brush |
| S Pen eraser end | Erase without changing brush |
| Two-finger pinch, drag or twist | Zoom, pan and rotate the canvas |
| Two-finger tap | Undo |
| Three-finger tap | Redo |
| Drag a colour swatch onto the canvas | Fill that area |
| Drag a frame onto `+` | Duplicate it |
| Drag a control off its spiral | Pin it anywhere; drag it back to re-attach |
| Tap the background | Close the open spiral |

---

## Report a problem

Draw something, tap `REPORT` at the top left, and copy the text into a [GitHub issue](https://github.com/artistso/inkframesv5/issues) with your tablet model. The report is created on the device and is never sent automatically.

| Field | Healthy value |
|---|---|
| `committed`, `cancelled`, `noChange` | Add up to `attempted` once the pen is lifted |
| `pts`, `nonZeroPx` | Above 0 after a visible stroke |
| `p95FrameUs` | Below 8333, the budget for one frame at 120 Hz |
| `p95LatencyUs` | Pen event to finished frame. Lower is better; it excludes display time |
| `peakLatencyUs` | Worst case since launch. One high value is not a fault by itself |
| `undoKiB` | Memory held by Undo and Redo |
| `gl`, `engine` | `NONE` |

---

## How it saves battery

InkFrame does work only when something changed:

| Situation | What happens |
|---|---|
| Idle | Nothing is drawn. Frames are rendered on demand |
| Pen is moving | Only the rectangle touched by new brush marks is redrawn and recomposited |
| Pan, zoom or rotate | The finished layer composite is reused |
| Autosave | Unchanged drawings reuse their saved PNG. Only edited ones are read back and encoded |
| Leaving the app | Only drawings changed since the last backup are copied from the GPU |
| Battery saver or reduced motion | Decorative ripples stop |

Undo stores each edit as a compressed rectangle plus its differences, within a fixed memory budget.

---

## Build and test

You need **JDK 17** and the Android SDK (`platforms;android-36`, `build-tools;35.0.0`). Set `ANDROID_HOME`, or `sdk.dir` in `local.properties`.

```bash
./gradlew :app:assembleDebug          # build the debug APK
```

Run these before every push:

```bash
./gradlew test
./gradlew :app:lintDebug
./gradlew :core-model:legacyWebTest
python3 tools/check_native_boundary.py
node tools/check-doc-links.mjs
node --test tools/tests/*.test.mjs
node tools/validate-play-release.mjs
```

### Code map

| Module | Contents |
|---|---|
| `app/` | Android entry point, signing and store metadata |
| `core-common/` | Platform-free helpers: geometry, Undo, fill, timing, GIF and video colour conversion |
| `core-model/` | Projects, brushes, timeline operations, archives and export planning |
| `engine-gl/` | OpenGL ES paint engine, layer compositor, shaders and drawing report |
| `feature-canvas/` | Compose workspace, canvas view, input, recovery and export |
| `web/` | Historical design reference |

> InkFrame for Android is a native Kotlin / Jetpack Compose / OpenGL ES application. The historical web app is retained only as a Glass Horizon reference and is not packaged or executed by Android.

Read [`AGENTS.md`](AGENTS.md) for contribution rules, [`docs/NATIVE_STATUS.md`](docs/NATIVE_STATUS.md) for what the current runtime supports, and [`docs/GLASS_HORIZON_VISUAL_CONTRACT.md`](docs/GLASS_HORIZON_VISUAL_CONTRACT.md) for the visual rules.

---

## Credits

- **[ProCraft](https://github.com/bearcraft-studios/procraft)** (MIT or Apache-2.0): ideas behind compressed Undo regions, percentile latency reporting and mobile GPU safety. InkFrame's versions are written independently in Kotlin.
- **Krita** and **MyPaint**: brush-engine design.
- **OpenToonz** and **Pencil2D**: exposure and onion-skin workflows.

[MIT license](LICENSE) · [Privacy](PRIVACY.md)
