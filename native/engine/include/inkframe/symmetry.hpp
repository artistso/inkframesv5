#pragma once

#include <cstddef>
#include <span>

#include "inkframe/spline.hpp"

namespace inkframe {

// Assisted-drawing symmetry modes enforced by the native stroke emitter.
// Mirrors com.inkframe.core.common.Symmetry exactly (rotation direction, clamps).
enum class SymmetryMode { None, Vertical, Horizontal, Quad, Radial };

inline constexpr int kMaxRadialCopies = 36;

Vec2f rotatePoint(Vec2f p, Vec2f center, float angleRad);

// Number of point copies [transformPoints] will write for these parameters
// (original included). Radial copies clamp to 2..kMaxRadialCopies.
std::size_t symmetryCopyCount(SymmetryMode mode, int radialCopies);

// Writes every symmetry image of `points` consecutively into `out`
// (copy 0 is the original). Returns copies written; requires
// out.size() >= points.size() * symmetryCopyCount(mode, radialCopies).
std::size_t transformPoints(std::span<const Vec2f> points, SymmetryMode mode, Vec2f center,
                            int radialCopies, std::span<Vec2f> out);

// Snaps an angle in degrees to the nearest multiple of snapDeg when within
// toleranceDeg (wrap-aware), else returns the angle unchanged.
float snapAngleDeg(float angleDeg, float snapDeg = 15.0f, float toleranceDeg = 7.5f);

} // namespace inkframe
