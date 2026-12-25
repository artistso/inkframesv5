# Rigging and voice timing

Start in **Frames → Motion**. Select a layer to reveal the Pose, Curve, IK and Weights controls. Hide the controls or flip their position to check the artwork.

## Bend two linked parts

1. In Pose set the upper arm pivot to the shoulder. Set the forearm pivot to the elbow and assign the upper arm as its parent. Both parts must be unlocked.
2. Select the forearm and open IK. The grid represents the original canvas before ancestor and camera motion. Tap the wrist location, then its destination. The green marker is the requested destination.
3. Press **Key both joints**. Flip bend and key again for the opposite elbow direction. Distant targets stop at full extension. Both rotations share one undo step.

## Paint deformation

The Weights tab maps the original layer onto 288 triangles. Gold follows this layer’s motion and blue follows its parent or the unposed canvas. Erase influence along a seam or clear the grid and paint the areas that should move. Radius is measured against canvas height. Each completed stroke is undoable. Rigid removes the mask. Use gradual transitions to reduce triangle folding near sharp bends. This is a two-influence mesh per layer.

## Generate mouth keys

1. Draw an open mouth on a dedicated layer. Set its pivot at the mouth center or upper lip. Make sure that cel is visible across the intended range.
2. In **Frames → X-Sheet**, tap a cell on that layer and add local audio. A 16-bit PCM WAV is a good starting point. Other supported formats depend on the Android decoder.
3. Check the in and out frames. Tap **Lip sync** and then **Apply** on the named mouth layer. Analysis uses the start of the scene as time zero and averages audio energy across each hold.
4. Check the motion in Motion Studio. Adjust **Pose → Mouth** to correct individual frames. Undo reverses the generated track in one step.

This is loudness-based opening and closing. Background music and noise also affect the result. Analysis samples the existing pose on every frame of the range and adds boundary keys where needed. Back up any intricate timing curves before baking. The audio remains a temporary reference. Generated keys and mesh weights save with the project and affect visual exports. Audio is not mixed into exports.

## Device checks

Test short clips, silence, cancellation and out-of-range targets. Verify that a locked arm stays unchanged. After reopening a project compare playback with a PNG sequence, check transparent edges over a contrasting background and verify that painting in the regular canvas still uses the original coordinates.

## InkFrame Motion preview

This preview uses a separate Android package, `com.inkframe.studio.motion`. Find the robot icon labeled **InkFrame Motion**. It has its own recovery file and gallery. Export an .inkframe archive to move work between installations.

The first launch plays **Hello, Orbit**, an editable 24-frame space scene. The original drawings, arm pivots, camera and mouth keys are part of the project. Pause to draw on the Sketch layer, choose Rig for the waving hand or Lip sync for the mouth. Choose New for a blank drawing. Save a copy before replacing the current project.

The compact animation controls also work on ordinary projects. Use CMD to search for the tool names. Zen mode hides the controls. The regular package retains its original start document.
