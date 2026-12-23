# InkFrame Studio Roadmap

Updated 2026-12-23. Current line: `0.5.x`, closed beta.

> InkFrame for Android is a native Kotlin / Jetpack Compose / OpenGL ES application. The historical web app is retained only as a Glass Horizon reference and is not packaged or executed by Android.

This file lists what is still to do, in order. Finished work is in [`CHANGELOG.md`](CHANGELOG.md), and current runtime behaviour is in [`docs/NATIVE_STATUS.md`](docs/NATIVE_STATUS.md).

## How this roadmap works

- **One milestone is active at a time.** A feature may land early, but its milestone stays open until every exit check passes.
- **Exit checks are measurable.** "Merged" and "CI is green" do not count as proof on a tablet.
- **Order of priority:** never lose artwork, then draw correctly, then draw fast on little battery, then add features.

| Status | Meaning |
|---|---|
| 🔎 Prove | In the code. Needs evidence from a real tablet |
| ▶ Next | Ready to start |
| ○ Later | Agreed, not started |
| ? Study | Needs a decision or prototype first |

## Overview

| Milestone | Outcome for the artist | State |
|---|---|---|
| [**0.5.x** Trustworthy drawing](#05x-trustworthy-drawing) | I can draw for hours and never lose work | **Active** |
| [**0.6** Fast and cool](#06-fast-and-cool) | Ink stays under the pen, and the battery lasts | Next |
| [**0.7** Big projects, richer brushes](#07-big-projects-richer-brushes) | Long animations and textured tips just work | Planned |
| [**0.8** Animation studio](#08-animation-studio) | I can time a scene without leaving the app | Planned |
| [**0.9** Interop and access](#09-interop-and-access) | My files move to other tools, and anyone can use the app | Planned |
| [**1.0** Public release](#10-public-release) | I can install it from Google Play | Planned |

---

## 0.5.x Trustworthy drawing

**Goal:** prove on a physical tablet that input, saving, recovery and export are dependable.

### Exit checks

- [x] A tablet `REPORT` shows real strokes with no GL or engine error ([evidence](#device-evidence))
- [ ] In a new `REPORT`, `committed + cancelled + noChange` equals `attempted`
- [ ] Palm rejection, S Pen eraser, two-finger navigation, and tap Undo/Redo each pass 20 tries
- [ ] Background, rotate, resume and force-stop during a drawing session lose no committed stroke
- [ ] Save, reopen and compare a layered project; export it as GIF, MP4 and PNG and play each file elsewhere
- [ ] A soft brush and a half-opacity eraser look the same before and after lifting the pen

### Work

| Status | Item | Tracking |
|---|---|---|
| 🔎 Prove | Autosave during nonstop drawing, and restore after force-stop | [#118](https://github.com/artistso/inkframesv5/issues/118) |
| 🔎 Prove | Drawing and playback on the target tablets | [#144](https://github.com/artistso/inkframesv5/issues/144) |
| 🔎 Prove | Undo and Redo across strokes, layers and timeline edits in one mixed session | |
| ▶ Next | Rebuild the drawing surface after the GPU context is lost while the app is open | |
| ▶ Next | Undo for opacity, visibility, blend mode, rename and frame rate, with each slider drag as one step | [#184](https://github.com/artistso/inkframesv5/pull/184) |
| ▶ Next | Review the open stacked drafts and close what this line already covers | [#179](https://github.com/artistso/inkframesv5/pull/179)–[#184](https://github.com/artistso/inkframesv5/pull/184), [#186](https://github.com/artistso/inkframesv5/pull/186) |
| ▶ Next | Agree which visual parity gaps block a release | [#155](https://github.com/artistso/inkframesv5/issues/155), [#157](https://github.com/artistso/inkframesv5/issues/157) |

### Device evidence

`REPORT` supplied 2026-12-23, 1024×768 at 12 fps, Mali-G720-Immortalis MC12, OpenGL ES 3.2. The tablet model was not recorded.

| Measure | Value | Reading |
|---|---|---|
| Strokes | 30 attempted, 20 committed, 4 cancelled | 6 had no recorded outcome. The report now counts these |
| Last stroke | 203 points, 1935 dabs, 3927 pixels | Input reached the canvas |
| Frame time | 471 µs | Well inside 8333 µs, but a single sample |
| Pen-to-frame latency | 5.0 ms last, 227 ms peak | The peak's cause was not measured. Brush setup now happens before the first stroke, and the report adds P95 |
| Errors | `gl=NONE`, `engine=NONE` | Clean |

---

## 0.6 Fast and cool

**Goal:** stay inside the 120 Hz frame budget at real canvas sizes while using as little power as possible.

### Exit checks

Measure on a Galaxy Tab S10+ or S12 Ultra, 2048×1536, 10 visible layers, 10 minutes of drawing:

- [ ] `p95FrameUs` below 6000
- [ ] `p95LatencyUs` below 12000
- [ ] No frame rendered while idle for 60 seconds
- [ ] Battery use and temperature recorded, then compared for each later release

### Work

| Status | Item | Why |
|---|---|---|
| 🔎 Prove | Redraw only the touched rectangle, and reuse the layer composite while panning | Less GPU bandwidth |
| 🔎 Prove | Reuse PNGs of unchanged drawings during autosave | Less CPU work after each stroke |
| ▶ Next | Record a profiler trace of stroke commit and first launch | Find the 227 ms peak before changing more |
| ▶ Next | Encode autosave PNGs away from the render thread | A save can still delay a frame |
| ▶ Next | Remove the remaining allocations per frame and per pen sample | Fewer garbage-collection pauses |
| ? Study | Pen prediction with `androidx.input` motion prediction | Less visible lag. Must never leave wrong ink |
| ? Study | Front-buffered ink with `androidx.graphics` | Lowest latency. Check tearing and API 26 support |
| ○ Later | API 37 once the Android Gradle Plugin resolves `platforms;android-37.0` | Platform support |

---

## 0.7 Big projects, richer brushes

**Goal:** memory use depends on what is being edited, not on project length.

### Exit checks

- [ ] A 120-frame, 1920×1080, 3-layer project opens, plays and saves on an 8 GB tablet without an out-of-memory error
- [ ] 50 full-canvas edits at 2048×1536 stay inside the Undo memory budget
- [ ] A textured brush keeps `p95FrameUs` below 8333

### Work

| Status | Item |
|---|---|
| ▶ Next | Free the GPU memory of drawings that no frame, Undo step or clipboard uses |
| ▶ Next | Keep only nearby frames on the GPU, with the rest compressed in memory |
| ○ Later | Store Undo in tiles, skipping tiles that did not change (ProCraft `canvas_history.rs`) |
| ○ Later | Image-based brush tips |
| ○ Later | `.inkbrush` import and export |

---

## 0.8 Animation studio

**Goal:** time, check and revise a scene without leaving InkFrame.

### Exit checks

- [ ] 24 fps playback stays within one frame of a stopwatch over 60 seconds
- [ ] Onion skin with 3 frames each side keeps `p95FrameUs` below 8333
- [ ] An animator completes a 5-second pencil test from a written brief without help

### Work

| Status | Item | Tracking |
|---|---|---|
| 🔎 Prove | Playback that skips late frames instead of slowing down | |
| ▶ Next | Independent layers per frame | [#132](https://github.com/artistso/inkframesv5/issues/132) |
| ○ Later | Exposure sheet with drag timing | |
| ○ Later | Offline audio track with scrubbing | |
| ○ Later | Motion-arc guides (Ghost Trail) | |
| ○ Later | Snap a held stroke to a line or ellipse (QuickShape) | |

---

## 0.9 Interop and access

**Goal:** artwork moves in and out safely, and the workspace is usable by more people.

### Exit checks

- [ ] Every past `.inkframe` version in the test fixtures still opens
- [ ] All controls have a spoken label and a 48 dp touch target
- [ ] Automated screenshots match the [visual contract](docs/GLASS_HORIZON_VISUAL_CONTRACT.md)

### Work

| Status | Item | Tracking |
|---|---|---|
| ▶ Next | One documented project format, including the import rules | [#131](https://github.com/artistso/inkframesv5/issues/131) |
| ○ Later | Split `ClosedBetaGlassHorizonScreen` into small, testable parts | |
| ○ Later | High-contrast theme | |
| ○ Later | Export size, range and background options, with progress and cancel | |
| ? Study | Layered PSD export | |

---

## 1.0 Public release

- [ ] Every earlier exit check passes on the release build
- [ ] Accepted on Galaxy Tab S10+, S12 Ultra and one mid-range tablet
- [ ] Permanent production signing key for `com.inkframe.studio`, with a tested backup
- [ ] Store listing, data-safety form and contributor guide complete
- [ ] Owner approves the visual result

**Beta programme (starts after 0.5.x exits):** a signup form linked from `artistso.com`, and a tester checklist built around `REPORT`.

---

## Rules every change must keep

- Native Kotlin, Compose and OpenGL ES only: no WebView, no JavaScript bridge, no packaged web assets.
- No `INTERNET` permission, analytics, ads or accounts.
- No new heap allocation in the draw loop.
- Every older `.inkframe` file still opens.
- QA and production signing stay separate.
- A performance claim needs a measurement, with the device and settings stated.
