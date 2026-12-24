#pragma once

#include <cstddef>
#include <cstdint>
#include <span>

namespace inkframe {

struct Vec2f {
    float x = 0.0f;
    float y = 0.0f;
};

// One stylus sample, mirroring the Kotlin InputSample (engine-gl StrokeProcessor):
// position, pressure, timestamp and tilt/orientation radians from the S-Pen.
struct StrokeSample {
    Vec2f pos;
    float pressure = 0.0f;
    float timeMs = 0.0f;
    float tiltRad = 0.0f;
    float orientationRad = 0.0f;
};

// Uniform Catmull-Rom segment evaluation (same polynomial as MathUtil.catmullRom).
Vec2f catmullRom(Vec2f p0, Vec2f p1, Vec2f p2, Vec2f p3, float t);

// Cubic Hermite segment evaluation with endpoint tangents m0/m1 (per unit t).
Vec2f hermite(Vec2f p0, Vec2f p1, Vec2f m0, Vec2f m1, float t);

/**
 * Arc-length resampling of a stroke: walks Catmull-Rom segments through [points]
 * emitting samples every [spacingPx] pixels (plus the final point), linearly
 * interpolating pressure/time/tilt/orientation between segment endpoints.
 * Writes at most out.size() samples and returns the count written — no allocation,
 * safe to call on the render thread with preallocated spans.
 */
std::size_t resampleStroke(std::span<const StrokeSample> points, float spacingPx,
                           std::span<StrokeSample> out);

// Cubic Bézier response curve with fixed endpoints (0,0) and (1,1) — the pressure/
// size/opacity LUT shape used across the brush studio (mirrors AdjustmentMath).
float cubicBezierEvaluate(float x1, float y1, float x2, float y2, float x);

// Fills `out` (expected 256 entries) with a 0..255 response LUT for the curve.
void buildResponseLut(float x1, float y1, float x2, float y2, std::span<uint8_t> out);

} // namespace inkframe
