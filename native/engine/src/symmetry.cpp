#include "inkframe/symmetry.hpp"

#include <algorithm>
#include <cmath>

namespace inkframe {

Vec2f rotatePoint(Vec2f p, Vec2f center, float angleRad) {
    const float dx = p.x - center.x;
    const float dy = p.y - center.y;
    const float c = std::cos(angleRad);
    const float s = std::sin(angleRad);
    return Vec2f{center.x + dx * c - dy * s, center.y + dx * s + dy * c};
}

std::size_t symmetryCopyCount(SymmetryMode mode, int radialCopies) {
    switch (mode) {
        case SymmetryMode::None: return 1;
        case SymmetryMode::Vertical:
        case SymmetryMode::Horizontal: return 2;
        case SymmetryMode::Quad: return 4;
        case SymmetryMode::Radial:
            return static_cast<std::size_t>(std::clamp(radialCopies, 2, kMaxRadialCopies));
    }
    return 1;
}

std::size_t transformPoints(std::span<const Vec2f> points, SymmetryMode mode, Vec2f center,
                            int radialCopies, std::span<Vec2f> out) {
    const std::size_t copies = symmetryCopyCount(mode, radialCopies);
    if (out.size() < points.size() * copies) return 0;
    std::size_t written = 0;
    auto emit = [&](Vec2f p) { out[written++] = p; };
    for (std::size_t copy = 0; copy < copies; ++copy) {
        // Per-copy transform, matching the Kotlin Symmetry implementation order:
        // Quad = original, vertical, horizontal, both; Radial = k * 360°/copies.
        auto apply = [&](Vec2f p) -> Vec2f {
            switch (mode) {
                case SymmetryMode::None:
                    return p;
                case SymmetryMode::Vertical:
                    return copy == 0 ? p : Vec2f{2.0f * center.x - p.x, p.y};
                case SymmetryMode::Horizontal:
                    return copy == 0 ? p : Vec2f{p.x, 2.0f * center.y - p.y};
                case SymmetryMode::Quad: {
                    float x = p.x;
                    float y = p.y;
                    if (copy == 1 || copy == 3) x = 2.0f * center.x - x;
                    if (copy == 2 || copy == 3) y = 2.0f * center.y - y;
                    return Vec2f{x, y};
                }
                case SymmetryMode::Radial: {
                    if (copy == 0) return p;
                    const float angle = static_cast<float>(
                        2.0 * 3.141592653589793 * static_cast<double>(copy) /
                        static_cast<double>(copies));
                    return rotatePoint(p, center, angle);
                }
            }
            return p;
        };
        for (Vec2f p : points) emit(apply(p));
    }
    return copies;
}

float snapAngleDeg(float angleDeg, float snapDeg, float toleranceDeg) {
    if (snapDeg <= 0.0f) return angleDeg;
    const float snapped = std::round(angleDeg / snapDeg) * snapDeg;
    float diff = std::fmod(std::fabs(angleDeg - snapped), 360.0f);
    if (diff > 180.0f) diff = 360.0f - diff;
    return diff <= toleranceDeg ? snapped : angleDeg;
}

} // namespace inkframe
