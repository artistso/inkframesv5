# Motion Studio

Open **Frames → Motion**. Use **Flip side** or **Hide** to inspect the artwork behind the panel. Swipe control rows sideways to reach additional layers and keys.

## First camera move

1. Use three or more frames. On the first frame choose Camera and tap **+ Key**.
2. Scrub to the last frame. Increase Scale and change X or Y. Each slider release sets a key and makes a single undoable edit.
3. Select the first key and open **Curve**. Choose a preset or adjust Start and End to edit the two vertical cubic handles. The horizontal positions stay at one third and two thirds. The outgoing curve controls all channels until the next key.
4. Press Play. The shot uses the existing range and exposure timing. Each hold repeats the same pose. Before the first key and after the last, the nearest pose holds.
5. For parallax, assign layers to BG, MG and FG, then raise camera Depth on a pan. At 100% the translation factors are 0.65, 1 and 1.45 respectively. X moves the artwork right and Y moves it down.

## Cutout characters

Put each part on a separate layer. Choose the forearm, set Pivot X and Pivot Y to its elbow in the original canvas, then choose the upper arm as its parent. Key the upper arm to carry the forearm with it. Animate the forearm independently with Roll. Parent, pivot and rail settings apply throughout the scene. The parent list excludes cycles. Use the same depth rail for connected parts to keep their joints together during camera pans.

Delete key removes the current key. Neutral key adds an identity pose. Reset joint restores the center pivot and detaches the parent. Locked layers cannot be posed. Clear rig links and motion keys before merging animated layers.

## Preview and storage

Motion Studio, motion playback and animation exports use the same per-layer transforms. Done returns to untransformed drawing coordinates. Pixel data remains unchanged. Native project archives store motion data as optional scene and layer fields. Older builds may discard these fields if they resave the project. Keep a separate copy before going back to an older build.

## Device checks

- Draw an asymmetric shape. Check positive roll, off-center pivots, pan, cropped edges and zoom on a non-square canvas.
- Compare a held frame in Motion, playback, a PNG sequence, GIF and MP4. Check that the loop restarts at the selected in point.
- Undo and redo a slider drag. Save, reopen and verify key positions, parent links and roll.
- Play a nested rig, close Motion, and draw. The pen must land on the untransformed canvas.
