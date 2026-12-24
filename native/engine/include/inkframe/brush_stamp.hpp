#pragma once

namespace inkframe {

// Dual-texture brush stamping math shared by the Vulkan compute shader
// (brush_stamp.comp) and the CPU reference path. Coverage is independent of hue:
// the stamp engine accumulates coverage first (shape modulated by grain), and
// colour is applied once when the stroke composites — the same two-stage model
// the shipping GL engine uses (scratch coverage, then one opacity application),
// so overlapping dabs of a normal brush never darken.

enum class GrainMode {
    Static,  // grain fixed to the dab frame (texture stamps in place)
    Rolling, // grain rotates with travel direction (implemented via rotationRad)
};

// Combines tip shape and grain texture at one pixel into a coverage value.
// shape/grain are texture samples in 0..1; grainAmount 0..1 blends between
// "shape only" and "fully grained". Result is clamped 0..1.
float stampCoverage(float shape, float grain, float grainAmount);

// Accumulates one dab's coverage into a destination coverage buffer.
// buildUp = false: max (uniform stroke body, airbrush off).
// buildUp = true: source-over scaled by flow (airbrush build-up).
// Returns the new coverage; inputs are assumed 0..1.
float accumulateCoverage(float destination, float stamp, float flow, bool buildUp);

} // namespace inkframe
