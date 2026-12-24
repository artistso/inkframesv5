#include "inkframe/spline.hpp"

#include <algorithm>
#include <cmath>

namespace inkframe {

Vec2f catmullRom(Vec2f p0, Vec2f p1, Vec2f p2, Vec2f p3, float t) {
    const float t2 = t * t;
    const float t3 = t2 * t;
    auto component = [&](float v0, float v1, float v2, float v3) {
        return 0.5f * (2.0f * v1 + (-v0 + v2) * t + (2.0f * v0 - 5.0f * v1 + 4.0f * v2 - v3) * t2 +
                       (-v0 + 3.0f * v1 - 3.0f * v2 + v3) * t3);
    };
    return Vec2f{
        component(p0.x, p1.x, p2.x, p3.x),
        component(p0.y, p1.y, p2.y, p3.y),
    };
}

Vec2f hermite(Vec2f p0, Vec2f p1, Vec2f m0, Vec2f m1, float t) {
    const float t2 = t * t;
    const float t3 = t2 * t;
    const float h00 = 2.0f * t3 - 3.0f * t2 + 1.0f;
    const float h10 = t3 - 2.0f * t2 + t;
    const float h01 = -2.0f * t3 + 3.0f * t2;
    const float h11 = t3 - t2;
    return Vec2f{
        h00 * p0.x + h10 * m0.x + h01 * p1.x + h11 * m1.x,
        h00 * p0.y + h10 * m0.y + h01 * p1.y + h11 * m1.y,
    };
}

namespace {

float lerpF(float a, float b, float t) { return a + (b - a) * t; }

float distance(Vec2f a, Vec2f b) { return std::hypot(b.x - a.x, b.y - a.y); }

StrokeSample lerpSample(const StrokeSample& a, const StrokeSample& b, float t) {
    return StrokeSample{
        Vec2f{lerpF(a.pos.x, b.pos.x, t), lerpF(a.pos.y, b.pos.y, t)},
        lerpF(a.pressure, b.pressure, t),
        lerpF(a.timeMs, b.timeMs, t),
        lerpF(a.tiltRad, b.tiltRad, t),
        lerpF(a.orientationRad, b.orientationRad, t),
    };
}

} // namespace

std::size_t resampleStroke(std::span<const StrokeSample> points, float spacingPx,
                           std::span<StrokeSample> out) {
    if (points.empty() || out.empty()) return 0;
    const float spacing = std::max(spacingPx, 0.01f);
    std::size_t written = 0;
    out[written++] = points.front();
    if (points.size() == 1 || written >= out.size()) return written;

    float distanceSinceLast = 0.0f;
    Vec2f previous = points.front().pos;
    const int subdivisionsPerSegment = 16;

    for (std::size_t i = 0; i + 1 < points.size() && written < out.size(); ++i) {
        // Segment points[i] -> points[i+1] with end-clamped neighbours, which also
        // covers the two-point stroke (duplicated endpoints straighten the curve).
        const StrokeSample& p0 = points[i == 0 ? 0 : i - 1];
        const StrokeSample& p1 = points[i];
        const StrokeSample& p2 = points[i + 1];
        const StrokeSample& p3 = points[std::min(i + 2, points.size() - 1)];
        for (int s = 1; s <= subdivisionsPerSegment && written < out.size(); ++s) {
            const float t = static_cast<float>(s) / static_cast<float>(subdivisionsPerSegment);
            const Vec2f curvePoint = catmullRom(p0.pos, p1.pos, p2.pos, p3.pos, t);
            const float step = distance(previous, curvePoint);
            distanceSinceLast += step;
            while (distanceSinceLast >= spacing && step > 1e-6f && written < out.size()) {
                const float overshoot = distanceSinceLast - spacing;
                const float ratio = (step - overshoot) / step;
                StrokeSample sample = lerpSample(p1, p2, t);
                sample.pos = Vec2f{
                    lerpF(previous.x, curvePoint.x, ratio),
                    lerpF(previous.y, curvePoint.y, ratio),
                };
                out[written++] = sample;
                distanceSinceLast = overshoot;
            }
            previous = curvePoint;
        }
    }
    // Flush the tail so the stroke reaches the pen-up point (mirrors flushForcedEnd).
    if (written < out.size()) {
        const StrokeSample& last = points.back();
        if (written == 1 || distance(out[written - 1].pos, last.pos) > spacing * 0.45f) {
            out[written++] = last;
        }
    }
    return written;
}

namespace {

float bezierCoordinate(float c1, float c2, float t) {
    const float u = 1.0f - t;
    return 3.0f * u * u * t * c1 + 3.0f * u * t * t * c2 + t * t * t;
}

float bezierSlope(float c1, float c2, float t) {
    const float u = 1.0f - t;
    return 3.0f * u * u * c1 + 6.0f * u * t * (c2 - c1) + 3.0f * t * t * (1.0f - c2);
}

} // namespace

float cubicBezierEvaluate(float x1, float y1, float x2, float y2, float x) {
    const float target = std::clamp(x, 0.0f, 1.0f);
    if (target <= 0.0f) return 0.0f;
    if (target >= 1.0f) return 1.0f;
    float t = target;
    for (int i = 0; i < 24; ++i) {
        const float err = bezierCoordinate(x1, x2, t) - target;
        if (std::fabs(err) < 1e-6f) break;
        const float slope = bezierSlope(x1, x2, t);
        t = (std::fabs(slope) < 1e-6f)
                ? (err > 0.0f ? t * 0.5f : t + (1.0f - t) * 0.5f)
                : std::clamp(t - err / slope, 0.0f, 1.0f);
    }
    return std::clamp(bezierCoordinate(y1, y2, t), 0.0f, 1.0f);
}

void buildResponseLut(float x1, float y1, float x2, float y2, std::span<uint8_t> out) {
    for (std::size_t i = 0; i < out.size(); ++i) {
        const float x = out.size() <= 1 ? 0.0f : static_cast<float>(i) / static_cast<float>(out.size() - 1);
        const float y = cubicBezierEvaluate(x1, y1, x2, y2, x);
        out[i] = static_cast<uint8_t>(std::clamp(y * 255.0f + 0.5f, 0.0f, 255.0f));
    }
}

} // namespace inkframe
