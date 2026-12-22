# Workspace build-out

InkFrame for Android is a native Kotlin / Jetpack Compose / OpenGL ES application. The historical web app is retained only as a Glass Horizon reference and is not packaged or executed by Android.

Track `com.inkframe.studio.workspace` separately from production and ordinary QA. The unified pen and whole-sheet build is 80010 at `6db2e90`. Archive replacement is the next QA candidate. Keep this list current with each change, linking the relevant test or device evidence.

| Workflow | Present in source | Remaining check or gap |
| --- | --- | --- |
| Create | Six project templates and validated custom dimensions, FPS and paper. See `NativeProjectTemplatesTest` and `ProjectCanvasRecreationTest`. | Try portrait and landscape blank projects, then switch sizes after drawing and saving. Check the first mark against the chosen dimensions. |
| Edit | Brush tools, Layer and History Studio, separate pixel and document Undo. Pinch, rotate and pan the sheet without a handle. A late second finger cancels tentative finger ink. See `PaperProjectionTest`, `MultiFingerTapDetectorTest` and `StudioStateArtworkSafetyTest`. | Check real S Pen pressure, eraser, both palm lift orders and rapid lift endpoints. Confirm no stray drawing cel, Undo or drift after a pinch or cancellation. |
| Animate | Animation Studio, frame paging and reorder, floating scrub rail, onion skin, playback and holds. The perimeter stops independently at each edge. See `StudioStatePlaybackTest` and `PaperProjectionTest`. | At 512 × 512, 8 fps, frame 19 of 121, hold 2, zoom through the pinned perimeter. Select and reorder near a corner, reach frame 121, undo, then verify playback timing. |
| Save and recover | Local gallery, archive save/open and recovery with invalid-file quarantine. `ProjectRecoveryController` and `CanvasView` own these paths. | Verify same-size and cross-size reopen, process death and malformed imports with disposable artwork. Staged loading and rollback are covered by `ProjectPackageTest` and `ArchiveHandoffTest`. Legacy archives lack an image manifest, so intentionally blank and absent image entries can be indistinguishable. |
| Export | GIF, PNG sequence ZIP and MP4 use the full document and fixed layer choices. GIF has binary alpha and a 20 ms minimum delay. MP4 uses a white matte and pads right and bottom to codec alignment. Export finishes in private cache before copying. | Run `WorkspaceMp4Test` on Android for 513 × 511 border stripes and the final hold. Decode the 512 × 512 hold fixture at Fit and zoomed in Circle. Check encoder limits, picker cancellation, space and interrupted copies. A provider may leave an empty or partial document. |

## Verification gates

- [ ] Run `python3 tools/check_native_boundary.py` and `bash ./gradlew :app:compileReleaseKotlin test :app:assembleRelease` on the candidate. Include archive compatibility tests.
- [ ] For each installable build, record commit, CI run and APK SHA-256. Verify Workspace package, increasing version code, same Workspace test signer and offline runtime. Test an in-place upgrade using a saved project.
- [ ] Exercise Circle and Rectangle with plum and blue glass on a narrow phone and tablet. Pan from outside the fitted sheet, zoom through 4× to 6×, release, Fit, rotate, try Zen, radial tools and resize grips. Verify pinned markers and floating controls still accept input.
- [ ] Record simulated checks separately from physical observations. Retest affected hardware behavior on regressions or release milestones. Keep the [visual contract](GLASS_HORIZON_VISUAL_CONTRACT.md) and [release gates](NATIVE_STATUS.md#release-boundary) in force.
