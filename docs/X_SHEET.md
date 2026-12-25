# X-sheet and reference audio

Open **Frames → X-Sheet**. Playback pauses. The list starts at the current frame. Scroll vertically for more frames or swipe the control row horizontally for range tools.

- Tap a frame label to seek. F numbers count authored frames and T numbers count exposure ticks. Both begin at 1. At 12 fps, a hold of 3 lasts a quarter second.
- Tap a layer cell to select that frame and layer. A dot marks a cel key, an up arrow names the earlier source frame, and a dash means empty. These marks describe cel placement even on hidden layers. Use the Layers page control for additional columns.
- Drag or tap the hold slider to change the duration of the entire composed frame from 1 to 8 ticks. Release to commit one edit. Close the sheet to use the studio Undo and Redo controls.
- **Set in** and **Set out** use the selected frame. **Full range** restores the whole scene. The range changes playback and range export without moving the audio origin.
- **Add audio** opens the Android picker. Choose a local, seekable audio file. Tap a frame label or layer cell for a short preview. The preview starts at the sum of preceding holds divided by project fps. Actual seek precision depends on the codec. A frame beyond the clip stays silent. Remove the track to retry the same file.

The reference track is temporary. Closing the sheet or recreating the screen releases it. It is not copied into the project, mixed into playback or included in exports.

## Tablet verification

1. At 10 fps create three frames with holds 1, 4, 1. Check T1, T2 and T6. A reference click at 0.5 s should sound on frame 3.
2. Change frame 2 to 8 with the pen. Check T10 on frame 3, undo once and redo. Play and export the full sequence. Expect ten images in PNG sequence output after redo.
3. Select frames 2–3 as the playback range. Check nine ticks and that frame 3 still starts at 0.9 s. Restore the full range.
4. Test a sparse layer and a frame-local import. Confirm the arrow only appears for artwork that carries forward. Check a project beyond 120 frames and multiple layer pages.
5. Try a canceled picker, an unreadable file and a short clip. Tap quickly, background the app and close the sheet during a seek. Check for silence and no crash.
